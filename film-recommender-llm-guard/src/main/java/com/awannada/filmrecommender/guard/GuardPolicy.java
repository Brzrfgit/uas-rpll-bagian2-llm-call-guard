package com.awannada.filmrecommender.guard;

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable policy parameters governing the HTTP-boundary guard:
 * attempt limit K, response/first-event/idle timeouts, total budget B,
 * exponential back-off (b, c, j), and maximum honoured Retry-After (A_max).
 */
public record GuardPolicy(
		int maxAttempts,
		Duration responseTimeout,
		Duration firstEventTimeout,
		Duration idleTimeout,
		Duration totalBudget,
		Duration baseBackoff,
		Duration maxBackoff,
		Duration maxRetryAfter,
		double jitter,
		long randomSeed) {

	public GuardPolicy {
		if (maxAttempts < 1) {
			throw new IllegalArgumentException("maxAttempts must be >= 1");
		}
		Objects.requireNonNull(responseTimeout, "responseTimeout");
		Objects.requireNonNull(firstEventTimeout, "firstEventTimeout");
		Objects.requireNonNull(idleTimeout, "idleTimeout");
		Objects.requireNonNull(totalBudget, "totalBudget");
		Objects.requireNonNull(baseBackoff, "baseBackoff");
		Objects.requireNonNull(maxBackoff, "maxBackoff");
		Objects.requireNonNull(maxRetryAfter, "maxRetryAfter");
		if (jitter < 0.0 || jitter > 1.0) {
			throw new IllegalArgumentException("jitter must be in [0.0, 1.0]");
		}
	}

	/**
	 * Production defaults aligned with Paper A's Ollama real-server policy:
	 * K = 3, tau_r = 60 s, tau_1 = 30 s, tau_i = 30 s, B = 5 min.
	 */
	public static GuardPolicy defaults() {
		return new GuardPolicy(
				3,
				Duration.ofSeconds(60),
				Duration.ofSeconds(30),
				Duration.ofSeconds(30),
				Duration.ofMinutes(5),
				Duration.ofMillis(500),
				Duration.ofSeconds(8),
				Duration.ofSeconds(30),
				0.5,
				42L);
	}

	/**
	 * Tight fault-injection benchmark policy matching Paper A's strictness:
	 * K = 3, tau_r = 3 s, tau_1 = 3 s, tau_i = 4 s, B = 20 s, b = 0.5 s, c = 8 s, A_max = 30 s, j = 0.5.
	 */
	public static GuardPolicy benchmark() {
		return new GuardPolicy(
				3,
				Duration.ofSeconds(3),
				Duration.ofSeconds(3),
				Duration.ofSeconds(4),
				Duration.ofSeconds(20),
				Duration.ofMillis(500),
				Duration.ofSeconds(8),
				Duration.ofSeconds(30),
				0.5,
				42L);
	}

	public GuardPolicy withFirstEventTimeout(Duration newFirstEventTimeout) {
		return new GuardPolicy(
				maxAttempts,
				responseTimeout,
				newFirstEventTimeout,
				idleTimeout,
				totalBudget,
				baseBackoff,
				maxBackoff,
				maxRetryAfter,
				jitter,
				randomSeed);
	}

	public GuardPolicy withMaxAttempts(int newMaxAttempts) {
		return new GuardPolicy(
				newMaxAttempts,
				responseTimeout,
				firstEventTimeout,
				idleTimeout,
				totalBudget,
				baseBackoff,
				maxBackoff,
				maxRetryAfter,
				jitter,
				randomSeed);
	}
}
