package com.awannada.filmrecommender.guard;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JDK wire check for Ollama {@code /api/chat} JSON bodies and NDJSON stream lines
 * implementing Clause C3 (never present an incomplete, malformed, or empty answer as complete).
 */
public final class OllamaWireCheck {

	private OllamaWireCheck() {
	}

	public record NdjsonEvent(boolean done, boolean hasAssistantOutput) {
	}

	/**
	 * Validates a synchronous {@code /api/chat} HTTP 2xx response body.
	 * Throws {@link GuardException} with a permanent {@link FailureKind} on violation.
	 */
	public static void validateSyncChatBody(byte[] bodyBytes) {
		if (bodyBytes == null || bodyBytes.length == 0) {
			throw new GuardException(FailureKind.EMPTY_RESPONSE, "Empty response body from Ollama /api/chat.");
		}
		String text = new String(bodyBytes, StandardCharsets.UTF_8);
		if (text.isBlank()) {
			throw new GuardException(FailureKind.EMPTY_RESPONSE, "Blank response body from Ollama /api/chat.");
		}

		Map<String, Object> root = parseJsonObject(text);
		if (root.containsKey("error") && root.get("error") != null) {
			throw new GuardException(FailureKind.STREAM_ERROR_EVENT,
					"Ollama response carried an error payload: " + root.get("error"));
		}

		Object doneObj = root.get("done");
		if (Boolean.FALSE.equals(doneObj)) {
			throw new GuardException(FailureKind.TRUNCATED_STREAM,
					"Synchronous /api/chat response returned done=false.");
		}

		if (!hasNonEmptyAssistantMessage(root)) {
			throw new GuardException(FailureKind.EMPTY_RESPONSE,
					"Ollama /api/chat response contained empty assistant message content.");
		}
	}

	/**
	 * Parses and classifies a single NDJSON line from streaming {@code /api/chat}.
	 * Never permits an error event or malformed JSON line to be delivered downstream.
	 */
	public static NdjsonEvent validateNdjsonLine(String line) {
		Map<String, Object> root = parseJsonObject(line);
		if (root.containsKey("error") && root.get("error") != null) {
			throw new GuardException(FailureKind.STREAM_ERROR_EVENT,
					"Ollama NDJSON stream emitted an error object: " + root.get("error"));
		}
		boolean done = Boolean.TRUE.equals(root.get("done"));
		boolean hasOutput = hasNonEmptyAssistantMessage(root);
		return new NdjsonEvent(done, hasOutput);
	}

	@SuppressWarnings("unchecked")
	private static boolean hasNonEmptyAssistantMessage(Map<String, Object> root) {
		Object messageObj = root.get("message");
		if (messageObj instanceof Map<?, ?> msg) {
			Object content = msg.get("content");
			if (content instanceof String s && !s.isBlank()) {
				return true;
			}
			Object thinking = msg.get("thinking");
			if (thinking instanceof String t && !t.isBlank()) {
				return true;
			}
			Object toolCalls = msg.get("tool_calls");
			if (toolCalls instanceof List<?> list && !list.isEmpty()) {
				return true;
			}
		}
		Object response = root.get("response");
		return response instanceof String r && !r.isBlank();
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> parseJsonObject(String json) {
		if (json == null || json.isBlank()) {
			throw new GuardException(FailureKind.MALFORMED_RESPONSE, "JSON payload is blank.");
		}
		try {
			JsonReader reader = new JsonReader(json);
			Object parsed = reader.readValue();
			reader.skipWhitespace();
			if (!reader.isAtEnd()) {
				throw new GuardException(FailureKind.MALFORMED_RESPONSE,
						"Unexpected trailing content in JSON payload at index " + reader.pos);
			}
			if (!(parsed instanceof Map<?, ?> map)) {
				throw new GuardException(FailureKind.MALFORMED_RESPONSE, "Expected top-level JSON object.");
			}
			return (Map<String, Object>) map;
		}
		catch (GuardException ge) {
			throw ge;
		}
		catch (RuntimeException ex) {
			throw new GuardException(FailureKind.MALFORMED_RESPONSE, "Malformed JSON payload: " + ex.getMessage(), ex);
		}
	}

	private static final class JsonReader {

		private final String s;
		private final int len;
		private int pos;

		JsonReader(String s) {
			this.s = s;
			this.len = s.length();
		}

		boolean isAtEnd() {
			return pos >= len;
		}

		void skipWhitespace() {
			while (pos < len) {
				char c = s.charAt(pos);
				if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
					pos++;
				}
				else {
					break;
				}
			}
		}

		Object readValue() {
			skipWhitespace();
			if (isAtEnd()) {
				throw new IllegalArgumentException("Unexpected end of JSON");
			}
			char c = s.charAt(pos);
			return switch (c) {
				case '{' -> readObject();
				case '[' -> readArray();
				case '"' -> readString();
				case 't', 'f' -> readBoolean();
				case 'n' -> readNull();
				default -> {
					if (c == '-' || (c >= '0' && c <= '9')) {
						yield readNumber();
					}
					throw new IllegalArgumentException("Unexpected character '" + c + "' at " + pos);
				}
			};
		}

		Map<String, Object> readObject() {
			expect('{');
			Map<String, Object> map = new LinkedHashMap<>();
			skipWhitespace();
			if (peek('}')) {
				pos++;
				return map;
			}
			while (true) {
				skipWhitespace();
				String key = readString();
				skipWhitespace();
				expect(':');
				Object value = readValue();
				map.put(key, value);
				skipWhitespace();
				if (peek(',')) {
					pos++;
				}
				else if (peek('}')) {
					pos++;
					return map;
				}
				else {
					throw new IllegalArgumentException("Expected ',' or '}' in object at " + pos);
				}
			}
		}

		List<Object> readArray() {
			expect('[');
			List<Object> list = new ArrayList<>();
			skipWhitespace();
			if (peek(']')) {
				pos++;
				return list;
			}
			while (true) {
				list.add(readValue());
				skipWhitespace();
				if (peek(',')) {
					pos++;
				}
				else if (peek(']')) {
					pos++;
					return list;
				}
				else {
					throw new IllegalArgumentException("Expected ',' or ']' in array at " + pos);
				}
			}
		}

		String readString() {
			expect('"');
			StringBuilder sb = new StringBuilder();
			while (pos < len) {
				char c = s.charAt(pos++);
				if (c == '"') {
					return sb.toString();
				}
				if (c < 0x20) {
					throw new IllegalArgumentException("Unescaped control character in JSON string at " + pos);
				}
				if (c == '\\') {
					if (pos >= len) {
						throw new IllegalArgumentException("Unterminated escape in JSON string");
					}
					char esc = s.charAt(pos++);
					switch (esc) {
						case '"', '\\', '/' -> sb.append(esc);
						case 'b' -> sb.append('\b');
						case 'f' -> sb.append('\f');
						case 'n' -> sb.append('\n');
						case 'r' -> sb.append('\r');
						case 't' -> sb.append('\t');
						case 'u' -> {
							if (pos + 4 > len) {
								throw new IllegalArgumentException("Invalid unicode escape");
							}
							String hex = s.substring(pos, pos + 4);
							sb.append((char) Integer.parseInt(hex, 16));
							pos += 4;
						}
						default -> throw new IllegalArgumentException("Invalid escape '\\" + esc + "'");
					}
				}
				else {
					sb.append(c);
				}
			}
			throw new IllegalArgumentException("Unterminated JSON string");
		}

		Boolean readBoolean() {
			if (s.startsWith("true", pos)) {
				pos += 4;
				return Boolean.TRUE;
			}
			if (s.startsWith("false", pos)) {
				pos += 5;
				return Boolean.FALSE;
			}
			throw new IllegalArgumentException("Invalid boolean at " + pos);
		}

		Object readNull() {
			if (s.startsWith("null", pos)) {
				pos += 4;
				return null;
			}
			throw new IllegalArgumentException("Invalid literal at " + pos);
		}

		Number readNumber() {
			int start = pos;
			if (s.charAt(pos) == '-') {
				pos++;
			}
			if (pos >= len || !Character.isDigit(s.charAt(pos))) {
				throw new IllegalArgumentException("Invalid number at " + start);
			}
			while (pos < len && Character.isDigit(s.charAt(pos))) {
				pos++;
			}
			boolean isFloat = false;
			if (pos < len && s.charAt(pos) == '.') {
				isFloat = true;
				pos++;
				if (pos >= len || !Character.isDigit(s.charAt(pos))) {
					throw new IllegalArgumentException("Invalid fraction in number at " + start);
				}
				while (pos < len && Character.isDigit(s.charAt(pos))) {
					pos++;
				}
			}
			if (pos < len && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
				isFloat = true;
				pos++;
				if (pos < len && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) {
					pos++;
				}
				if (pos >= len || !Character.isDigit(s.charAt(pos))) {
					throw new IllegalArgumentException("Invalid exponent in number at " + start);
				}
				while (pos < len && Character.isDigit(s.charAt(pos))) {
					pos++;
				}
			}
			String raw = s.substring(start, pos);
			return isFloat ? Double.parseDouble(raw) : Long.parseLong(raw);
		}

		boolean peek(char expected) {
			return pos < len && s.charAt(pos) == expected;
		}

		void expect(char expected) {
			if (pos >= len || s.charAt(pos) != expected) {
				throw new IllegalArgumentException("Expected '" + expected + "' at " + pos);
			}
			pos++;
		}
	}
}
