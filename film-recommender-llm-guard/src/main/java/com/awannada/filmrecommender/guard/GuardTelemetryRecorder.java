package com.awannada.filmrecommender.guard;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;

/**
 * Micrometer {@link ObservationHandler} capturing completed {@code llm.guard.call},
 * {@code llm.guard.attempt}, and Spring AI {@code gen_ai.client.operation} observations
 * for production diagnostics and automated benchmark verification.
 */
public class GuardTelemetryRecorder implements ObservationHandler<Observation.Context> {

	public record RecordedObservation(
			String name,
			String transport,
			String mode,
			String outcome,
			String errorType,
			String attempts,
			String status,
			String decision,
			boolean hasError,
			String errorClass) {
	}

	private final List<RecordedObservation> records = new CopyOnWriteArrayList<>();

	@Override
	public boolean supportsContext(Observation.Context context) {
		return true;
	}

	@Override
	public void onStop(Observation.Context context) {
		String name = context.getName();
		String transport = getTag(context, "transport");
		String mode = getTag(context, "mode");
		String outcome = getTag(context, "outcome");
		String errorType = getTag(context, "error.type");
		String attempts = getTag(context, "attempts");
		String status = getTag(context, "status");
		String decision = getTag(context, "decision");
		Throwable err = context.getError();
		boolean hasError = err != null || "failure".equals(outcome);
		String errorClass = err != null ? err.getClass().getSimpleName() : "";

		records.add(new RecordedObservation(
				name, transport, mode, outcome, errorType, attempts, status, decision, hasError, errorClass));
	}

	public List<RecordedObservation> snapshot() {
		return new ArrayList<>(records);
	}

	public List<RecordedObservation> snapshotByName(String name) {
		List<RecordedObservation> out = new ArrayList<>();
		for (RecordedObservation rec : records) {
			if (name.equals(rec.name())) {
				out.add(rec);
			}
		}
		return out;
	}

	public void clear() {
		records.clear();
	}

	private static String getTag(Observation.Context context, String key) {
		for (KeyValue kv : context.getLowCardinalityKeyValues()) {
			if (key.equals(kv.getKey())) {
				return kv.getValue();
			}
		}
		for (KeyValue kv : context.getHighCardinalityKeyValues()) {
			if (key.equals(kv.getKey())) {
				return kv.getValue();
			}
		}
		return "";
	}
}
