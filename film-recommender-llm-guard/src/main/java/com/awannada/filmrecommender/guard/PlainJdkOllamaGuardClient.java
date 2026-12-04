package com.awannada.filmrecommender.guard;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import io.micrometer.observation.ObservationRegistry;

/**
 * Framework-independent {@code java.net.http} client using the identical guard core
 * (Clauses C1–C6) for direct Ollama {@code /api/chat} synchronous and NDJSON streaming calls.
 */
public class PlainJdkOllamaGuardClient {

	private static final Map<String, List<String>> JSON_HEADERS = Map.of(
			"Content-Type", List.of("application/json"),
			"Accept", List.of("application/json"));

	private final GuardSyncExecutor syncExecutor;
	private final GuardStreamExecutor streamExecutor;

	public PlainJdkOllamaGuardClient(GuardPolicy policy, ObservationRegistry registry) {
		this(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(), policy, registry);
	}

	public PlainJdkOllamaGuardClient(HttpClient client, GuardPolicy policy, ObservationRegistry registry) {
		this.syncExecutor = new GuardSyncExecutor(client, policy, registry, "plain_jdk");
		this.streamExecutor = new GuardStreamExecutor(client, policy, registry, "plain_jdk");
	}

	public String chatSync(URI chatUri, String requestJson) {
		GuardSyncExecutor.SyncOutcome outcome = syncExecutor.execute(
				"POST",
				chatUri,
				JSON_HEADERS,
				requestJson.getBytes(StandardCharsets.UTF_8),
				true);
		if (outcome.statusCode() < 200 || outcome.statusCode() >= 300) {
			throw new GuardException(
					FailureKind.fromHttpStatus(outcome.statusCode()),
					outcome.statusCode(),
					outcome.attempts(),
					"Ollama HTTP error " + outcome.statusCode(),
					null);
		}
		return new String(outcome.body(), StandardCharsets.UTF_8);
	}

	public List<String> chatStream(URI chatUri, String requestJson) {
		GuardStreamExecutor.OpenedStream opened = streamExecutor.open(
				"POST",
				chatUri,
				JSON_HEADERS,
				requestJson.getBytes(StandardCharsets.UTF_8));
		if (opened.statusCode() < 200 || opened.statusCode() >= 300) {
			throw new GuardException(
					FailureKind.fromHttpStatus(opened.statusCode()),
					opened.statusCode(),
					opened.attempts(),
					"Ollama streaming HTTP error " + opened.statusCode(),
					null);
		}
		return opened.frames()
				.map(bytes -> new String(bytes, StandardCharsets.UTF_8))
				.collectList()
				.block();
	}
}
