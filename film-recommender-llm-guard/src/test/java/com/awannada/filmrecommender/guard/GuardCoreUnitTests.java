package com.awannada.filmrecommender.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying Clauses C1–C4 of the reliability contract on the Native-Ollama guard core,
 * including exhaustive chunk-split fuzzing of {@link GuardedNdjsonStream}.
 */
class GuardCoreUnitTests {

	@Test
	void retryRulesEnforceTransientVsPermanentAndBudget() {
		GuardPolicy policy = GuardPolicy.benchmark();
		Random rng = new Random(42L);

		RetryRules.RetryDecision r500 = RetryRules.evaluate(
				policy, 1, FailureKind.SERVER_ERROR, false, null, Duration.ofMillis(120), policy.responseTimeout(), rng);
		assertThat(r500.retry()).isTrue();
		assertThat(r500.waitDuration().toMillis()).isBetween(250L, 500L);

		RetryRules.RetryDecision r400 = RetryRules.evaluate(
				policy, 1, FailureKind.CLIENT_ERROR, false, null, Duration.ofMillis(120), policy.responseTimeout(), rng);
		assertThat(r400.retry()).isFalse();

		RetryRules.RetryDecision rMalformed = RetryRules.evaluate(
				policy, 1, FailureKind.MALFORMED_RESPONSE, false, null, Duration.ofMillis(120), policy.responseTimeout(), rng);
		assertThat(rMalformed.retry()).isFalse();

		RetryRules.RetryDecision rAfterDelivery = RetryRules.evaluate(
				policy, 1, FailureKind.SERVER_ERROR, true, null, Duration.ofMillis(120), policy.responseTimeout(), rng);
		assertThat(rAfterDelivery.retry()).isFalse();

		RetryRules.RetryDecision rBudget = RetryRules.evaluate(
				policy, 1, FailureKind.SERVER_ERROR, false, Duration.ofSeconds(18), Duration.ofSeconds(1), policy.responseTimeout(), rng);
		assertThat(rBudget.retry()).isFalse();
		assertThat(rBudget.reason()).isEqualTo("budget_exceeded");
	}

	@Test
	void retryRulesParseRetryAfterSecondsMsAndHttpDate() {
		Clock fixed = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);

		assertThat(RetryRules.parseRetryAfter("1500", "9", fixed)).isEqualTo(Duration.ofMillis(1500));
		assertThat(RetryRules.parseRetryAfter(null, "3", fixed)).isEqualTo(Duration.ofSeconds(3));
		assertThat(RetryRules.parseRetryAfter(null, "Fri, 04 Dec 2026 10:00:05 GMT", fixed))
				.isEqualTo(Duration.ofSeconds(5));

		GuardPolicy policy = GuardPolicy.benchmark();
		RetryRules.RetryDecision tooLong = RetryRules.evaluate(
				policy, 1, FailureKind.RATE_LIMITED, false, Duration.ofSeconds(45), Duration.ZERO, policy.responseTimeout(), new Random(1L));
		assertThat(tooLong.retry()).isFalse();
		assertThat(tooLong.reason()).isEqualTo("retry_after_exceeds_max");
	}

	@Test
	void wireCheckRejectsMalformedEmptyAndErrorSyncResponses() {
		String valid = """
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"{\\"selections\\":[]}"},"done":true}
				""";
		OllamaWireCheck.validateSyncChatBody(valid.getBytes(StandardCharsets.UTF_8));

		assertThatThrownBy(() -> OllamaWireCheck.validateSyncChatBody("<html>502</html>".getBytes(StandardCharsets.UTF_8)))
				.isInstanceOf(GuardException.class)
				.extracting(e -> ((GuardException) e).getKind())
				.isEqualTo(FailureKind.MALFORMED_RESPONSE);

		String emptyMsg = """
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"   "},"done":true}
				""";
		assertThatThrownBy(() -> OllamaWireCheck.validateSyncChatBody(emptyMsg.getBytes(StandardCharsets.UTF_8)))
				.isInstanceOf(GuardException.class)
				.extracting(e -> ((GuardException) e).getKind())
				.isEqualTo(FailureKind.EMPTY_RESPONSE);

		String errPayload = """
				{"error":"model 'llama3.2:1b' not found"}
				""";
		assertThatThrownBy(() -> OllamaWireCheck.validateSyncChatBody(errPayload.getBytes(StandardCharsets.UTF_8)))
				.isInstanceOf(GuardException.class)
				.extracting(e -> ((GuardException) e).getKind())
				.isEqualTo(FailureKind.STREAM_ERROR_EVENT);
	}

	@Test
	void guardedNdjsonStreamEnforcesCompletenessAcrossAllByteSplits() {
		String payload = """
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"Hello "},"done":false}
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"world"},"done":false}
				{"model":"llama3.2:1b","message":{"role":"assistant","content":""},"done":true}
				""";
		byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);

		for (int split = 1; split < bytes.length; split++) {
			GuardedNdjsonStream stream = new GuardedNdjsonStream();
			List<String> emitted = new ArrayList<>();

			GuardedNdjsonStream.ChunkResult r1 = stream.feed(bytes, 0, split);
			assertThat(r1.failure()).isNull();
			r1.validFrames().forEach(f -> emitted.add(new String(f, StandardCharsets.UTF_8)));

			GuardedNdjsonStream.ChunkResult r2 = stream.feed(bytes, split, bytes.length - split);
			assertThat(r2.failure()).isNull();
			r2.validFrames().forEach(f -> emitted.add(new String(f, StandardCharsets.UTF_8)));

			GuardedNdjsonStream.ChunkResult end = stream.finish();
			assertThat(end.failure()).isNull();
			end.validFrames().forEach(f -> emitted.add(new String(f, StandardCharsets.UTF_8)));

			assertThat(emitted).hasSize(3);
			assertThat(stream.isTerminalSeen()).isTrue();
		}
	}

	@Test
	void guardedNdjsonStreamRejectsTruncatedAndDeliversPrecedingBeforeErrorEvent() {
		String truncated = """
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"chunk1"},"done":false}
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"chunk2"},"done":false}
				""";
		GuardedNdjsonStream sTrunc = new GuardedNdjsonStream();
		GuardedNdjsonStream.ChunkResult resTrunc = sTrunc.feed(
				truncated.getBytes(StandardCharsets.UTF_8), 0, truncated.length());
		assertThat(resTrunc.failure()).isNull();
		assertThat(resTrunc.validFrames()).hasSize(2);
		GuardedNdjsonStream.ChunkResult endTrunc = sTrunc.finish();
		assertThat(endTrunc.failure()).isNotNull();
		assertThat(endTrunc.failure().getKind()).isEqualTo(FailureKind.TRUNCATED_STREAM);

		String withError = """
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"part1"},"done":false}
				{"model":"llama3.2:1b","message":{"role":"assistant","content":"part2"},"done":false}
				{"error":"gpu out of memory"}
				""";
		GuardedNdjsonStream sErr = new GuardedNdjsonStream();
		GuardedNdjsonStream.ChunkResult resErr = sErr.feed(
				withError.getBytes(StandardCharsets.UTF_8), 0, withError.length());
		assertThat(resErr.validFrames()).hasSize(2);
		assertThat(new String(resErr.validFrames().get(0), StandardCharsets.UTF_8)).contains("part1");
		assertThat(new String(resErr.validFrames().get(1), StandardCharsets.UTF_8)).contains("part2");
		assertThat(resErr.failure()).isNotNull();
		assertThat(resErr.failure().getKind()).isEqualTo(FailureKind.STREAM_ERROR_EVENT);
	}
}
