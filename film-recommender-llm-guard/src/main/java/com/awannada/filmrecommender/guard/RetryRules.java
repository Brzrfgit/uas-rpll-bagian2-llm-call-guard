package com.awannada.filmrecommender.guard;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * Pure JDK implementation of Clauses C1 (retry exactly transient failures)
 * and C2 (honour Retry-After / jittered exponential back-off) from the reliability contract.
 */
public final class RetryRules {

	private RetryRules() {
	}

	public record RetryDecision(boolean retry, Duration waitDuration, Duration nextAttemptTimeout, String reason) {
	}

	/**
	 * Evaluates Clauses C1, C2, and C4 after attempt {@code attemptNumber} (1-based) fails.
	 */
	public static RetryDecision evaluate(
			GuardPolicy policy,
			int attemptNumber,
			FailureKind kind,
			boolean deliveredAnyToCaller,
			Duration serverRequestedDelay,
			Duration elapsedSinceCallStart,
			Duration baseAttemptTimeout,
			RandomGenerator rng) {

		if (!kind.isTransient()) {
			return new RetryDecision(false, Duration.ZERO, Duration.ZERO, "permanent_failure");
		}
		if (deliveredAnyToCaller) {
			return new RetryDecision(false, Duration.ZERO, Duration.ZERO, "partial_response_delivered");
		}
		if (attemptNumber >= policy.maxAttempts()) {
			return new RetryDecision(false, Duration.ZERO, Duration.ZERO, "attempt_limit_reached");
		}

		long waitMillis;
		if (serverRequestedDelay != null) {
			if (serverRequestedDelay.compareTo(policy.maxRetryAfter()) > 0) {
				return new RetryDecision(false, Duration.ZERO, Duration.ZERO, "retry_after_exceeds_max");
			}
			waitMillis = Math.max(0L, serverRequestedDelay.toMillis());
		}
		else {
			double exp = policy.baseBackoff().toMillis() * Math.pow(2.0, Math.max(0, attemptNumber - 1));
			double capped = Math.min((double) policy.maxBackoff().toMillis(), exp);
			double j = policy.jitter();
			double u = rng != null ? rng.nextDouble() : 0.5;
			waitMillis = Math.max(0L, Math.round(capped * (1.0 - j + j * u)));
		}

		long elapsedMs = Math.max(0L, elapsedSinceCallStart.toMillis());
		long budgetMs = policy.totalBudget().toMillis();
		long tauMs = baseAttemptTimeout.toMillis();

		if (elapsedMs + waitMillis + tauMs > budgetMs) {
			return new RetryDecision(false, Duration.ZERO, Duration.ZERO, "budget_exceeded");
		}

		long remainingAfterWait = Math.max(1L, budgetMs - elapsedMs - waitMillis);
		Duration nextTimeout = Duration.ofMillis(Math.min(tauMs, remainingAfterWait));
		return new RetryDecision(true, Duration.ofMillis(waitMillis), nextTimeout, "transient_retry");
	}

	/**
	 * Computes the bounded timeout for an initial or subsequent attempt: min(tau, B - elapsed).
	 */
	public static Duration boundedAttemptTimeout(GuardPolicy policy, Duration baseTimeout, Duration elapsed) {
		long remainingMs = policy.totalBudget().toMillis() - Math.max(0L, elapsed.toMillis());
		if (remainingMs <= 0L) {
			return Duration.ofMillis(1L);
		}
		return Duration.ofMillis(Math.min(baseTimeout.toMillis(), remainingMs));
	}

	/**
	 * Parses {@code retry-after-ms} or RFC 9110 {@code Retry-After} (seconds or HTTP-date),
	 * case-insensitively from HTTP response headers.
	 */
	public static Duration extractRetryAfter(Map<String, List<String>> headers, Clock clock) {
		if (headers == null || headers.isEmpty()) {
			return null;
		}
		String retryAfterMs = findHeaderIgnoreCase(headers, "retry-after-ms");
		String retryAfter = findHeaderIgnoreCase(headers, "retry-after");
		return parseRetryAfter(retryAfterMs, retryAfter, clock);
	}

	public static Duration parseRetryAfter(String retryAfterMsHeader, String retryAfterHeader, Clock clock) {
		if (retryAfterMsHeader != null && !retryAfterMsHeader.isBlank()) {
			try {
				long ms = Long.parseLong(retryAfterMsHeader.trim());
				return Duration.ofMillis(Math.max(0L, ms));
			}
			catch (NumberFormatException ignored) {
			}
		}
		if (retryAfterHeader != null && !retryAfterHeader.isBlank()) {
			String trimmed = retryAfterHeader.trim();
			try {
				long seconds = Long.parseLong(trimmed);
				return Duration.ofSeconds(Math.max(0L, seconds));
			}
			catch (NumberFormatException ignored) {
			}
			try {
				Instant target = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
				long diffMs = target.toEpochMilli() - clock.millis();
				return Duration.ofMillis(Math.max(0L, diffMs));
			}
			catch (DateTimeParseException ignored) {
			}
		}
		return null;
	}

	private static String findHeaderIgnoreCase(Map<String, List<String>> headers, String name) {
		for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
			if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
					&& entry.getValue() != null && !entry.getValue().isEmpty()) {
				return entry.getValue().get(0);
			}
		}
		return null;
	}
}
