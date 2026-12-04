package com.awannada.filmrecommender.guard;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Stateful NDJSON framing and validation gate enforcing Paper A's two stream properties
 * adapted to Ollama's {@code /api/chat} NDJSON wire format:
 * <ul>
 *   <li><strong>Proposition 1 (Completeness):</strong> EOF is accepted if and only if a terminal
 *       NDJSON frame carrying {@code "done": true} was observed and assistant output was non-empty;
 *       otherwise EOF raises {@link FailureKind#TRUNCATED_STREAM} (or {@link FailureKind#EMPTY_RESPONSE}).</li>
 *   <li><strong>Proposition 2 (Ordering):</strong> Bytes of an error frame or malformed frame are never
 *       emitted downstream; all valid lines preceding it are emitted before throwing {@link GuardException}.</li>
 * </ul>
 */
public final class GuardedNdjsonStream {

	private final ByteArrayOutputStream lineBuffer = new ByteArrayOutputStream(512);
	private boolean terminalSeen;
	private boolean anyOutputSeen;

	/**
	 * Feeds an arbitrary byte chunk (possibly splitting lines mid-character or containing multiple lines)
	 * and returns only validated complete NDJSON lines (each terminated with {@code \n}).
	 * If a line fails validation after earlier valid lines were queued in this chunk, returns the
	 * valid lines first via {@link ChunkResult#validFrames()} together with {@link ChunkResult#failure()}.
	 */
	public ChunkResult feed(byte[] bytes, int offset, int length) {
		List<byte[]> validFrames = new ArrayList<>();
		for (int i = offset; i < offset + length; i++) {
			byte b = bytes[i];
			if (b == '\n') {
				byte[] rawLine = lineBuffer.toByteArray();
				lineBuffer.reset();
				String line = new String(rawLine, StandardCharsets.UTF_8).trim();
				if (line.isEmpty()) {
					continue;
				}
				try {
					OllamaWireCheck.NdjsonEvent event = OllamaWireCheck.validateNdjsonLine(line);
					if (event.done()) {
						terminalSeen = true;
					}
					if (event.hasAssistantOutput()) {
						anyOutputSeen = true;
					}
					validFrames.add((line + "\n").getBytes(StandardCharsets.UTF_8));
				}
				catch (GuardException ge) {
					return new ChunkResult(validFrames, ge);
				}
			}
			else {
				lineBuffer.write(b);
			}
		}
		return new ChunkResult(validFrames, null);
	}

	/**
	 * Completes the stream at EOF. Returns any trailing valid terminal line (if the server closed
	 * cleanly after a final JSON line without trailing {@code \n}) or raises {@link GuardException}
	 * via {@link ChunkResult#failure()}.
	 */
	public ChunkResult finish() {
		List<byte[]> validFrames = new ArrayList<>();
		if (lineBuffer.size() > 0) {
			String trailing = lineBuffer.toString(StandardCharsets.UTF_8).trim();
			lineBuffer.reset();
			if (!trailing.isEmpty()) {
				try {
					OllamaWireCheck.NdjsonEvent event = OllamaWireCheck.validateNdjsonLine(trailing);
					if (event.done()) {
						terminalSeen = true;
					}
					if (event.hasAssistantOutput()) {
						anyOutputSeen = true;
					}
					validFrames.add((trailing + "\n").getBytes(StandardCharsets.UTF_8));
				}
				catch (GuardException ge) {
					boolean looksLikeTruncatedJson = trailing.startsWith("{");
					FailureKind kind = looksLikeTruncatedJson ? FailureKind.TRUNCATED_STREAM : ge.getKind();
					return new ChunkResult(validFrames, new GuardException(
							kind,
							"Stream ended inside an incomplete or malformed frame: " + ge.getMessage(),
							ge));
				}
			}
		}

		if (!terminalSeen) {
			return new ChunkResult(validFrames, new GuardException(
					FailureKind.TRUNCATED_STREAM,
					"Ollama NDJSON stream ended without terminal done=true frame."));
		}
		if (!anyOutputSeen) {
			return new ChunkResult(validFrames, new GuardException(
					FailureKind.EMPTY_RESPONSE,
					"Ollama NDJSON stream completed without any assistant output."));
		}
		return new ChunkResult(validFrames, null);
	}

	public boolean isTerminalSeen() {
		return terminalSeen;
	}

	public record ChunkResult(List<byte[]> validFrames, GuardException failure) {
	}
}
