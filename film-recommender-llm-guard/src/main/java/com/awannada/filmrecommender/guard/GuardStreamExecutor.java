package com.awannada.filmrecommender.guard;

import java.io.IOException;
import java.io.InputStream;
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
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.random.RandomGenerator;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import reactor.core.publisher.Flux;

/**
 * Shared streaming NDJSON HTTP-boundary guard engine executing Clauses C1–C6.
 * Pre-first-event failures (timeout {@code tau_1}, HTTP 5xx/429, connection drop) are retried
 * transparently before delivering any chunk to the caller; once the first valid NDJSON frame is
 * delivered ({@code delta = true}), subsequent chunks are bounded by {@code tau_i} (idle timeout)
 * and gated through {@link GuardedNdjsonStream}.
 */
public final class GuardStreamExecutor {

	private sealed interface PumpSignal permits FrameSignal, EndSignal, ErrorSignal {
	}

	private record FrameSignal(byte[] frame) implements PumpSignal {
	}

	private record EndSignal() implements PumpSignal {
	}

	private record ErrorSignal(Throwable error) implements PumpSignal {
	}

	public record OpenedStream(
			int statusCode,
			Map<String, List<String>> headers,
			Flux<byte[]> frames,
			int attempts) {
	}

	private final HttpClient httpClient;
	private final GuardPolicy policy;
	private final ObservationRegistry registry;
	private final String transportName;
	private final Clock clock;

	public GuardStreamExecutor(
			HttpClient httpClient,
			GuardPolicy policy,
			ObservationRegistry registry,
			String transportName) {
		this(httpClient, policy, registry, transportName, Clock.systemUTC());
	}

	public GuardStreamExecutor(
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

	public OpenedStream open(
			String method,
			URI uri,
			Map<String, List<String>> requestHeaders,
			byte[] requestBody) {

		long callStartNanos = System.nanoTime();
		Observation callObs = GuardObservations.startCall(registry, transportName, "stream");
		RandomGenerator rng = new Random(policy.randomSeed());

		int attempts = 0;
		while (true) {
			attempts++;
			Duration elapsed = Duration.ofNanos(System.nanoTime() - callStartNanos);
			Duration firstEventLimit = RetryRules.boundedAttemptTimeout(policy, policy.firstEventTimeout(), elapsed);
			Observation attemptObs = GuardObservations.startAttempt(registry, callObs, attempts);

			FailureKind failureKind = null;
			int httpStatus = -1;
			Duration retryAfter = null;
			Throwable attemptError = null;
			OpenedStream errorHttpOutcome = null;

			InputStream rawStream = null;
			Thread pumpThread = null;
			try {
				HttpRequest request = GuardSyncExecutor.buildHttpRequest(
						method, uri, requestHeaders, requestBody, Duration.ofMinutes(15));
				var responseFuture = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
				HttpResponse<InputStream> response;
				try {
					response = responseFuture.get(Math.max(1L, firstEventLimit.toMillis()), TimeUnit.MILLISECONDS);
				}
				catch (java.util.concurrent.TimeoutException te) {
					responseFuture.cancel(true);
					throw new HttpTimeoutException("Streaming response headers timed out after " + firstEventLimit);
				}
				catch (java.util.concurrent.ExecutionException ee) {
					Throwable cause = ee.getCause();
					if (cause instanceof HttpTimeoutException hte) {
						throw hte;
					}
					if (cause instanceof IOException ioe) {
						throw ioe;
					}
					throw new IOException("Streaming request failed: " + (cause != null ? cause.getMessage() : ee.getMessage()), cause);
				}
				httpStatus = response.statusCode();
				Map<String, List<String>> respHeaders = response.headers().map();
				rawStream = response.body();

				if (httpStatus < 200 || httpStatus >= 300) {
					byte[] errBytes = rawStream != null ? rawStream.readAllBytes() : new byte[0];
					closeQuietly(rawStream);
					failureKind = FailureKind.fromHttpStatus(httpStatus);
					retryAfter = RetryRules.extractRetryAfter(respHeaders, clock);
					attemptError = new GuardException(
							failureKind, httpStatus, attempts, "HTTP " + httpStatus + " from streaming Ollama", null);
					errorHttpOutcome = new OpenedStream(
							httpStatus,
							respHeaders,
							errBytes.length > 0 ? Flux.just(errBytes) : Flux.empty(),
							attempts);
				}
				else {
					BlockingQueue<PumpSignal> queue = new LinkedBlockingQueue<>();
					InputStream streamRef = rawStream;
					pumpThread = new Thread(() -> pumpNdjson(streamRef, queue), "llm-guard-ndjson-pump");
					pumpThread.setDaemon(true);
					pumpThread.start();

					long remainingMs = Math.max(1L, firstEventLimit.toMillis()
							- Duration.ofNanos(System.nanoTime() - callStartNanos - elapsed.toNanos()).toMillis());
					PumpSignal first = queue.poll(remainingMs, TimeUnit.MILLISECONDS);
					if (first == null) {
						closeQuietly(rawStream);
						pumpThread.interrupt();
						failureKind = FailureKind.NO_RESPONSE;
						attemptError = new GuardException(
								FailureKind.NO_RESPONSE,
								httpStatus,
								attempts,
								"No NDJSON event arrived within first-event timeout " + policy.firstEventTimeout(),
								null);
					}
					else if (first instanceof ErrorSignal errSig) {
						closeQuietly(rawStream);
						Throwable err = errSig.error();
						if (err instanceof GuardException ge) {
							failureKind = ge.getKind();
							attemptError = new GuardException(
									ge.getKind(), httpStatus, attempts, ge.getMessage(), ge.getCause());
						}
						else {
							failureKind = FailureKind.CONNECTION;
							attemptError = new GuardException(
									FailureKind.CONNECTION, httpStatus, attempts, "Stream read failed before first event", err);
						}
					}
					else if (first instanceof EndSignal) {
						closeQuietly(rawStream);
						failureKind = FailureKind.TRUNCATED_STREAM;
						attemptError = new GuardException(
								FailureKind.TRUNCATED_STREAM,
								httpStatus,
								attempts,
								"NDJSON stream ended immediately with no events",
								null);
					}
					else if (first instanceof FrameSignal firstFrame) {
						int acceptedStatus = httpStatus;
						int acceptedAttempts = attempts;
						InputStream streamForFlux = rawStream;
						Thread threadForFlux = pumpThread;
						Flux<byte[]> frameFlux = createPostFirstEventFlux(
								firstFrame.frame(),
								queue,
								streamForFlux,
								threadForFlux,
								callObs,
								attemptObs,
								acceptedStatus,
								acceptedAttempts);
						return new OpenedStream(httpStatus, respHeaders, frameFlux, attempts);
					}
				}
			}
			catch (HttpTimeoutException te) {
				closeQuietly(rawStream);
				interruptQuietly(pumpThread);
				failureKind = FailureKind.NO_RESPONSE;
				attemptError = new GuardException(
						FailureKind.NO_RESPONSE, -1, attempts, "Streaming handshake timed out", te);
			}
			catch (IOException ioe) {
				closeQuietly(rawStream);
				interruptQuietly(pumpThread);
				failureKind = FailureKind.CONNECTION;
				attemptError = new GuardException(
						FailureKind.CONNECTION, -1, attempts, "Streaming connection error: " + ioe.getMessage(), ioe);
			}
			catch (InterruptedException ie) {
				closeQuietly(rawStream);
				interruptQuietly(pumpThread);
				Thread.currentThread().interrupt();
				failureKind = FailureKind.CANCELLED;
				GuardException cancelled = new GuardException(
						FailureKind.CANCELLED, -1, attempts, "Streaming open interrupted", ie);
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
					policy.firstEventTimeout(),
					rng);

			GuardObservations.finishAttemptFailure(
					attemptObs,
					httpStatus,
					failureKind,
					decision.retry() ? "retry" : "stop",
					attemptError);

			if (!decision.retry()) {
				GuardObservations.finishCallFailure(callObs, failureKind, attempts, attemptError);
				if (errorHttpOutcome != null) {
					return errorHttpOutcome;
				}
				if (attemptError instanceof GuardException ge) {
					throw ge;
				}
				throw new GuardException(failureKind, httpStatus, attempts, "Guard stopped stream call", attemptError);
			}

			sleepQuietly(decision.waitDuration(), callObs, attempts);
		}
	}

	private Flux<byte[]> createPostFirstEventFlux(
			byte[] firstFrame,
			BlockingQueue<PumpSignal> queue,
			InputStream rawStream,
			Thread pumpThread,
			Observation callObs,
			Observation attemptObs,
			int httpStatus,
			int attempts) {

		AtomicBoolean subscribed = new AtomicBoolean(false);
		return Flux.create(sink -> {
			if (!subscribed.compareAndSet(false, true)) {
				sink.complete();
				return;
			}
			AtomicBoolean finished = new AtomicBoolean(false);
			sink.onCancel(() -> {
				if (finished.compareAndSet(false, true)) {
					closeQuietly(rawStream);
					interruptQuietly(pumpThread);
					GuardException cancelled = new GuardException(
							FailureKind.CANCELLED, httpStatus, attempts, "Stream cancelled by caller", null);
					GuardObservations.finishAttemptFailure(attemptObs, httpStatus, FailureKind.CANCELLED, "stop", cancelled);
					GuardObservations.finishCallFailure(callObs, FailureKind.CANCELLED, attempts, cancelled);
				}
			});

			Thread consumer = new Thread(() -> {
				try {
					sink.next(firstFrame);
					long idleMs = Math.max(1L, policy.idleTimeout().toMillis());
					while (!finished.get()) {
						PumpSignal sig = queue.poll(idleMs, TimeUnit.MILLISECONDS);
						if (finished.get()) {
							return;
						}
						if (sig == null) {
							closeQuietly(rawStream);
							interruptQuietly(pumpThread);
							GuardException idleEx = new GuardException(
									FailureKind.IDLE_STREAM,
									httpStatus,
									attempts,
									"Stream idle for more than " + policy.idleTimeout(),
									null);
							failFlux(sink, finished, attemptObs, callObs, httpStatus, attempts, FailureKind.IDLE_STREAM, idleEx);
							return;
						}
						if (sig instanceof FrameSignal frame) {
							sink.next(frame.frame());
						}
						else if (sig instanceof EndSignal) {
							if (finished.compareAndSet(false, true)) {
								GuardObservations.finishAttemptSuccess(attemptObs, httpStatus);
								GuardObservations.finishCallSuccess(callObs, attempts);
								sink.complete();
							}
							return;
						}
						else if (sig instanceof ErrorSignal errSig) {
							Throwable rawErr = errSig.error();
							GuardException ge = rawErr instanceof GuardException existing
									? new GuardException(existing.getKind(), httpStatus, attempts, existing.getMessage(), existing.getCause())
									: new GuardException(FailureKind.CONNECTION, httpStatus, attempts, "Stream read error", rawErr);
							failFlux(sink, finished, attemptObs, callObs, httpStatus, attempts, ge.getKind(), ge);
							return;
						}
					}
				}
				catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					GuardException cancelled = new GuardException(
							FailureKind.CANCELLED, httpStatus, attempts, "Stream consumer interrupted", ie);
					failFlux(sink, finished, attemptObs, callObs, httpStatus, attempts, FailureKind.CANCELLED, cancelled);
				}
				finally {
					closeQuietly(rawStream);
				}
			}, "llm-guard-ndjson-consumer");
			consumer.setDaemon(true);
			consumer.start();
			sink.onDispose(consumer::interrupt);
		});
	}

	private static void failFlux(
			reactor.core.publisher.FluxSink<byte[]> sink,
			AtomicBoolean finished,
			Observation attemptObs,
			Observation callObs,
			int httpStatus,
			int attempts,
			FailureKind kind,
			GuardException ge) {
		if (finished.compareAndSet(false, true)) {
			GuardObservations.finishAttemptFailure(attemptObs, httpStatus, kind, "stop", ge);
			GuardObservations.finishCallFailure(callObs, kind, attempts, ge);
			sink.error(ge);
		}
	}

	private static void pumpNdjson(InputStream inputStream, BlockingQueue<PumpSignal> queue) {
		GuardedNdjsonStream gate = new GuardedNdjsonStream();
		byte[] buf = new byte[4096];
		try {
			int read;
			while ((read = inputStream.read(buf)) != -1) {
				if (read == 0) {
					continue;
				}
				GuardedNdjsonStream.ChunkResult res = gate.feed(buf, 0, read);
				for (byte[] frame : res.validFrames()) {
					queue.offer(new FrameSignal(frame));
				}
				if (res.failure() != null) {
					queue.offer(new ErrorSignal(res.failure()));
					return;
				}
			}
			GuardedNdjsonStream.ChunkResult endRes = gate.finish();
			for (byte[] frame : endRes.validFrames()) {
				queue.offer(new FrameSignal(frame));
			}
			if (endRes.failure() != null) {
				queue.offer(new ErrorSignal(endRes.failure()));
			}
			else {
				queue.offer(new EndSignal());
			}
		}
		catch (IOException ioe) {
			if (gate.isTerminalSeen()) {
				queue.offer(new EndSignal());
			}
			else if (ioe.getCause() instanceof HttpTimeoutException hte) {
				queue.offer(new ErrorSignal(new GuardException(
						FailureKind.NO_RESPONSE, -1, 1, "Stream timed out: " + hte.getMessage(), hte)));
			}
			else {
				queue.offer(new ErrorSignal(ioe));
			}
		}
		finally {
			closeQuietly(inputStream);
		}
	}

	private void sleepQuietly(Duration wait, Observation callObs, int attempts) {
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
					FailureKind.CANCELLED, -1, attempts, "Interrupted during stream retry backoff", ie);
			GuardObservations.finishCallFailure(callObs, FailureKind.CANCELLED, attempts, cancelled);
			throw cancelled;
		}
	}

	private static void closeQuietly(InputStream is) {
		if (is != null) {
			try {
				is.close();
			}
			catch (IOException ignored) {
			}
		}
	}

	private static void interruptQuietly(Thread t) {
		if (t != null) {
			t.interrupt();
		}
	}
}
