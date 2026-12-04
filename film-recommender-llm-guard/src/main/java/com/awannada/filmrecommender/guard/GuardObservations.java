package com.awannada.filmrecommender.guard;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/**
 * Micrometer Observation instrumentation implementing Clauses C5 (record every outcome as it was)
 * and C6 (make every attempt visible) using {@code llm.guard.call} and child {@code llm.guard.attempt}.
 */
public final class GuardObservations {

	public static final String CALL_OBSERVATION_NAME = "llm.guard.call";
	public static final String ATTEMPT_OBSERVATION_NAME = "llm.guard.attempt";

	private GuardObservations() {
	}

	public static Observation startCall(ObservationRegistry registry, String transport, String mode) {
		ObservationRegistry effective = registry != null ? registry : ObservationRegistry.NOOP;
		return Observation.createNotStarted(CALL_OBSERVATION_NAME, effective)
				.lowCardinalityKeyValue("transport", transport)
				.lowCardinalityKeyValue("mode", mode)
				.lowCardinalityKeyValue("outcome", "unknown")
				.lowCardinalityKeyValue("error.type", "none")
				.lowCardinalityKeyValue("attempts", "0")
				.start();
	}

	public static void finishCallSuccess(Observation callObs, int attempts) {
		if (callObs == null) {
			return;
		}
		callObs.lowCardinalityKeyValue("outcome", "success");
		callObs.lowCardinalityKeyValue("error.type", "none");
		callObs.lowCardinalityKeyValue("attempts", String.valueOf(attempts));
		callObs.stop();
	}

	public static void finishCallFailure(Observation callObs, FailureKind kind, int attempts, Throwable error) {
		if (callObs == null) {
			return;
		}
		callObs.lowCardinalityKeyValue("outcome", "failure");
		callObs.lowCardinalityKeyValue("error.type", kind != null ? kind.tagValue() : "unknown");
		callObs.lowCardinalityKeyValue("attempts", String.valueOf(attempts));
		if (error != null) {
			callObs.error(error);
		}
		callObs.stop();
	}

	public static Observation startAttempt(ObservationRegistry registry, Observation parentCall, int attemptNumber) {
		ObservationRegistry effective = registry != null ? registry : ObservationRegistry.NOOP;
		return Observation.createNotStarted(ATTEMPT_OBSERVATION_NAME, effective)
				.parentObservation(parentCall)
				.highCardinalityKeyValue("attempt.number", String.valueOf(attemptNumber))
				.lowCardinalityKeyValue("status", "pending")
				.lowCardinalityKeyValue("error.type", "none")
				.lowCardinalityKeyValue("decision", "none")
				.start();
	}

	public static void finishAttemptSuccess(Observation attemptObs, int httpStatus) {
		if (attemptObs == null) {
			return;
		}
		attemptObs.lowCardinalityKeyValue("status", String.valueOf(httpStatus));
		attemptObs.lowCardinalityKeyValue("error.type", "none");
		attemptObs.lowCardinalityKeyValue("decision", "accept");
		attemptObs.stop();
	}

	public static void finishAttemptFailure(
			Observation attemptObs,
			int httpStatus,
			FailureKind kind,
			String decision,
			Throwable error) {
		if (attemptObs == null) {
			return;
		}
		attemptObs.lowCardinalityKeyValue("status", httpStatus > 0 ? String.valueOf(httpStatus) : "io_error");
		attemptObs.lowCardinalityKeyValue("error.type", kind != null ? kind.tagValue() : "unknown");
		attemptObs.lowCardinalityKeyValue("decision", decision);
		if (error != null) {
			attemptObs.error(error);
		}
		attemptObs.stop();
	}
}
