package com.awannada.filmrecommender.guard;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/**
 * Shared synchronous HTTP-boundary guard engine executing Clauses C1–C6 over {@link HttpClient}.
 */
public final class GuardSyncExecutor {

	private static final Set<String> RESTRICTED_HEADERS = Set.of(
			"connection", "content-length", "expect", "host", "upgrade");

	public record SyncOutcome(int statusCode, Map<String, List<String>> headers, byte[] body, int attempts) {
	}

	private final HttpClient httpClient;
	private final GuardPolicy policy;
	private final ObservationRegistry registry;
	private final String transportName;
	private final Clock clock;

	public GuardSyncExecutor(
			HttpClient httpClient,
			GuardPolicy policy,
			ObservationRegistry registry,
			String transportName) {
		this(httpClient, policy, registry, transportName, Clock.systemUTC());
	}

	public GuardSyncExecutor(
			HttpClient httpClient,
			GuardPolicy policy,
			ObservationRegistry registry,
			String transportName,
			Clock clock) {
		this.httpClient = httpClient;
		this.policy = policy;
		this.registry = registry != null ? registry : ObservationRegistry.NOOP;
		this.transportName = transportName;
		this.clock = clock;
	}

	public SyncOutcome execute(
			String method,
			URI uri,
			Map<String, List<String>> requestHeaders,
			byte[] requestBody,
			boolean validateOllamaChatWire) {

		long callStartNanos = System.nanoTime();
		Observation callObs = GuardObservations.startCall(registry, transportName, "sync");
		RandomGenerator rng = new Random(policy.randomSeed());

		int attempts = 0;
		while (true) {
			attempts++;
			Duration elapsed = Duration.ofNanos(System.nanoTime() - callStartNanos);
			Duration attemptTimeout = RetryRules.boundedAttemptTimeout(policy, policy.responseTimeout(), elapsed);
			Observation attemptObs = GuardObservations.startAttempt(registry, callObs, attempts);

			FailureKind failureKind = null;
			int httpStatus = -1;
			Duration retryAfter = null;
			Throwable attemptError = null;
			SyncOutcome finalOutcome = null;

			try {
				HttpRequest request = buildHttpRequest(method, uri, requestHeaders, requestBody, attemptTimeout);
				HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
				httpStatus = response.statusCode();
				Map<String, List<String>> respHeaders = response.headers().map();
				byte[] respBody = response.body() != null ? response.body() : new byte[0];

				if (httpStatus >= 200 && httpStatus < 300) {
					if (validateOllamaChatWire) {
						OllamaWireCheck.validateSyncChatBody(respBody);
					}
					GuardObservations.finishAttemptSuccess(attemptObs, httpStatus);
					GuardObservations.finishCallSuccess(callObs, attempts);
					return new SyncOutcome(httpStatus, respHeaders, respBody, attempts);
				}

				failureKind = FailureKind.fromHttpStatus(httpStatus);
				retryAfter = RetryRules.extractRetryAfter(respHeaders, clock);
				attemptError = new GuardException(
						failureKind, httpStatus, attempts, "HTTP " + httpStatus + " from Ollama endpoint", null);
				finalOutcome = new SyncOutcome(httpStatus, respHeaders, respBody, attempts);
			}
			catch (GuardException ge) {
				failureKind = ge.getKind();
				attemptError = new GuardException(
						ge.getKind(), httpStatus, attempts, ge.getMessage(), ge.getCause());
			}
			catch (HttpTimeoutException te) {
				failureKind = FailureKind.NO_RESPONSE;
				attemptError = new GuardException(
						FailureKind.NO_RESPONSE, -1, attempts, "Ollama request timed out after " + attemptTimeout, te);
			}
			catch (IOException ioe) {
				failureKind = FailureKind.CONNECTION;
				attemptError = new GuardException(
						FailureKind.CONNECTION, -1, attempts, "Connection error calling Ollama: " + ioe.getMessage(), ioe);
			}
			catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
				failureKind = FailureKind.CANCELLED;
				GuardException cancelled = new GuardException(
						FailureKind.CANCELLED, -1, attempts, "Call interrupted", ie);
				GuardObservations.finishAttemptFailure(attemptObs, -1, failureKind, "stop", cancelled);
				GuardObservations.finishCallFailure(callObs, failureKind, attempts, cancelled);
				throw cancelled;
			}

			Duration elapsedAfterAttempt = Duration.ofNanos(System.nanoTime() - callStartNanos);
			RetryRules.RetryDecision decision = RetryRules.evaluate(
					policy,
					attempts,
					failureKind,
					false,
					retryAfter,
					elapsedAfterAttempt,
					policy.responseTimeout(),
					rng);

			GuardObservations.finishAttemptFailure(
					attemptObs,
					httpStatus,
					failureKind,
					decision.retry() ? "retry" : "stop",
					attemptError);

			if (!decision.retry()) {
				GuardObservations.finishCallFailure(callObs, failureKind, attempts, attemptError);
				if (finalOutcome != null) {
					return finalOutcome;
				}
				if (attemptError instanceof GuardException ge) {
					throw ge;
				}
				throw new GuardException(failureKind, httpStatus, attempts, "Guard stopped call", attemptError);
			}

			sleepQuietly(decision.waitDuration(), callObs, failureKind, attempts);
		}
	}

	private void sleepQuietly(Duration wait, Observation callObs, FailureKind kind, int attempts) {
		long ms = wait.toMillis();
		if (ms <= 0L) {
			return;
		}
		try {
			Thread.sleep(ms);
		}
		catch (InterruptedException ie) {
			Thread.currentThread().interrupt();
			GuardException cancelled = new GuardException(
					FailureKind.CANCELLED, -1, attempts, "Interrupted during retry backoff", ie);
			GuardObservations.finishCallFailure(callObs, FailureKind.CANCELLED, attempts, cancelled);
			throw cancelled;
		}
	}

	static HttpRequest buildHttpRequest(
			String method,
			URI uri,
			Map<String, List<String>> headers,
			byte[] body,
			Duration timeout) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(timeout);
		if (headers != null) {
			for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
				String name = entry.getKey();
				if (name == null || RESTRICTED_HEADERS.contains(name.toLowerCase())) {
					continue;
				}
				if (entry.getValue() != null) {
					for (String value : entry.getValue()) {
						if (value != null) {
							builder.header(name, value);
						}
					}
				}
			}
		}
		HttpRequest.BodyPublisher publisher = (body != null && body.length > 0)
				? HttpRequest.BodyPublishers.ofByteArray(body)
				: HttpRequest.BodyPublishers.noBody();
		if ("GET".equalsIgnoreCase(method)) {
			builder.GET();
		}
		else if ("DELETE".equalsIgnoreCase(method)) {
			builder.method("DELETE", publisher);
		}
		else {
			builder.method(method, publisher);
		}
		return builder.build();
	}
}
