package com.awannada.filmrecommender.benchmark;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local scripted HTTP/1.1 Ollama {@code /api/chat} provider backed by {@link ServerSocket}
 * for deterministic fault injection (S01–S15) and server-side attempt/gap measurement.
 */
public final class ScriptedOllamaProvider implements AutoCloseable {

	public enum Scenario {
		S01_HAPPY_PATH,
		S02_TRANSIENT_500_THEN_200,
		S03_PERSISTENT_503,
		S04_RATE_LIMIT_429_THEN_200,
		S05_PERSISTENT_429,
		S06_CLIENT_ERROR_400,
		S07_AUTH_ERROR_401,
		S08_TRANSIENT_SILENCE_THEN_200,
		S09_HTTP_200_NON_JSON,
		S10_HTTP_200_EMPTY_CONTENT,
		S11_STREAM_TRUNCATED,
		S12_STREAM_ERROR_EVENT,
		S13_SLOW_LIVE_STREAM,
		S14_PERMANENT_HANG,
		S15_SLOW_FIRST_TOKEN
	}

	public enum PayloadProfile {
		BENCHMARK_TEXT,
		CURATED_FILM_SELECTION,
		GLOBAL_FILM_DISCOVERY
	}

	private final ServerSocket serverSocket;
	private final ExecutorService executor = Executors.newCachedThreadPool();
	private final AtomicInteger attemptCounter = new AtomicInteger(0);
	private final List<Long> arrivalNanos = new CopyOnWriteArrayList<>();

	private volatile Scenario activeScenario = Scenario.S01_HAPPY_PATH;
	private volatile PayloadProfile payloadProfile = PayloadProfile.BENCHMARK_TEXT;
	private volatile long hangMs = 5_000L;
	private volatile long slowFirstTokenMs = 5_500L;
	private volatile long slowChunkGapMs = 1_500L;
	private volatile int retryAfterSeconds = 2;
	private volatile long curatedMovieId = 1L;
	private volatile boolean running = true;

	public ScriptedOllamaProvider() throws IOException {
		this.serverSocket = new ServerSocket(0, 128, InetAddress.getLoopbackAddress());
		Thread acceptThread = new Thread(this::acceptLoop, "scripted-ollama-accept");
		acceptThread.setDaemon(true);
		acceptThread.start();
	}

	public int getPort() {
		return serverSocket.getLocalPort();
	}

	public String getBaseUrl() {
		return "http://127.0.0.1:" + getPort();
	}

	public void reset(Scenario scenario, PayloadProfile profile) {
		this.activeScenario = scenario;
		this.payloadProfile = profile;
		this.attemptCounter.set(0);
		this.arrivalNanos.clear();
	}

	public void setTimings(long hangMs, long slowFirstTokenMs, long slowChunkGapMs, int retryAfterSeconds) {
		this.hangMs = hangMs;
		this.slowFirstTokenMs = slowFirstTokenMs;
		this.slowChunkGapMs = slowChunkGapMs;
		this.retryAfterSeconds = retryAfterSeconds;
	}

	public void setCuratedMovieId(long curatedMovieId) {
		this.curatedMovieId = curatedMovieId;
	}

	public int getAttemptCount() {
		return attemptCounter.get();
	}

	public List<Long> getArrivalNanos() {
		return new ArrayList<>(arrivalNanos);
	}

	public List<Double> getInterAttemptGapsMs() {
		List<Long> times = getArrivalNanos();
		List<Double> gaps = new ArrayList<>();
		for (int i = 1; i < times.size(); i++) {
			gaps.add((times.get(i) - times.get(i - 1)) / 1_000_000.0);
		}
		return gaps;
	}

	private void acceptLoop() {
		while (running) {
			try {
				Socket socket = serverSocket.accept();
				executor.submit(() -> handleConnection(socket));
			}
			catch (IOException ignored) {
				if (!running) {
					return;
				}
			}
		}
	}

	private void handleConnection(Socket socket) {
		try (socket) {
			socket.setTcpNoDelay(true);
			BufferedInputStream in = new BufferedInputStream(socket.getInputStream());
			OutputStream out = socket.getOutputStream();

			HttpRequestData req = readHttpRequest(in);
			if (req == null) {
				return;
			}
			if (req.path.startsWith("/api/tags")) {
				writeSimpleJson(out, 200, "{\"models\":[{\"name\":\"llama3.2:1b\"}]}", null);
				return;
			}

			int attempt = attemptCounter.incrementAndGet();
			arrivalNanos.add(System.nanoTime());
			boolean streaming = req.body.contains("\"stream\":true") || req.body.contains("\"stream\": true");
			dispatchScenario(out, socket, attempt, streaming);
		}
		catch (Exception ignored) {
		}
	}

	private void dispatchScenario(OutputStream out, Socket socket, int attempt, boolean streaming)
			throws IOException, InterruptedException {
		Scenario scenario = this.activeScenario;
		switch (scenario) {
			case S01_HAPPY_PATH -> writeSuccess(out, streaming);
			case S02_TRANSIENT_500_THEN_200 -> {
				if (attempt == 1) {
					writeSimpleJson(out, 500, "{\"error\":\"internal server error\"}", null);
				}
				else {
					writeSuccess(out, streaming);
				}
			}
			case S03_PERSISTENT_503 -> writeSimpleJson(out, 503, "{\"error\":\"service unavailable\"}", null);
			case S04_RATE_LIMIT_429_THEN_200 -> {
				if (attempt == 1) {
					writeSimpleJson(out, 429, "{\"error\":\"rate limit exceeded\"}",
							"Retry-After: " + retryAfterSeconds + "\r\n");
				}
				else {
					writeSuccess(out, streaming);
				}
			}
			case S05_PERSISTENT_429 -> writeSimpleJson(out, 429, "{\"error\":\"rate limit exceeded\"}",
					"Retry-After: " + retryAfterSeconds + "\r\n");
			case S06_CLIENT_ERROR_400 -> writeSimpleJson(out, 400, "{\"error\":\"invalid request payload\"}", null);
			case S07_AUTH_ERROR_401 -> writeSimpleJson(out, 401, "{\"error\":\"unauthorized api token\"}", null);
			case S08_TRANSIENT_SILENCE_THEN_200 -> {
				if (attempt == 1) {
					Thread.sleep(hangMs);
					if (!socket.isClosed()) {
						writeSimpleJson(out, 504, "{\"error\":\"gateway timeout\"}", null);
					}
				}
				else {
					writeSuccess(out, streaming);
				}
			}
			case S09_HTTP_200_NON_JSON -> {
				String bad = "<html><body>upstream proxy HTML error page</body></html>";
				writeRaw(out, 200, "text/html; charset=utf-8", bad.getBytes(StandardCharsets.UTF_8), null);
			}
			case S10_HTTP_200_EMPTY_CONTENT -> {
				if (streaming) {
					List<String> frames = List.of(
							"{\"model\":\"llama3.2:1b\",\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":false}\n",
							"{\"model\":\"llama3.2:1b\",\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true,\"done_reason\":\"stop\"}\n");
					writeStreamFrames(out, frames, 0L, 0L);
				}
				else {
					writeSimpleJson(out, 200,
							"{\"model\":\"llama3.2:1b\",\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true}",
							null);
				}
			}
			case S11_STREAM_TRUNCATED -> {
				if (streaming) {
					List<String> partial = List.of(
							ndjsonChunk("The "),
							ndjsonChunk("Martian "),
							ndjsonChunk("(2015) "));
					writeStreamFrames(out, partial, 0L, 20L);
					// Abruptly close without done:true!
				}
				else {
					writeSimpleJson(out, 200,
							"{\"model\":\"llama3.2:1b\",\"message\":{\"role\":\"assistant\",\"content\":\"partial\"},\"done\":false}",
							null);
				}
			}
			case S12_STREAM_ERROR_EVENT -> {
				if (streaming) {
					List<String> withErr = List.of(
							ndjsonChunk("Knives "),
							ndjsonChunk("Out "),
							ndjsonChunk("(2019) "),
							"{\"error\":\"model runner crashed mid-generation\"}\n");
					writeStreamFrames(out, withErr, 0L, 20L);
				}
				else {
					writeSimpleJson(out, 200, "{\"error\":\"model runner crashed\"}", null);
				}
			}
			case S13_SLOW_LIVE_STREAM -> {
				if (streaming) {
					List<String> frames = List.of(
							ndjsonChunk("Chunk1 "),
							ndjsonChunk("Chunk2 "),
							ndjsonChunk("Chunk3 "),
							ndjsonChunk("Chunk4 "),
							ndjsonChunk("Chunk5 "),
							ndjsonDoneChunk());
					writeStreamFrames(out, frames, slowChunkGapMs, slowChunkGapMs);
				}
				else {
					writeSuccess(out, false);
				}
			}
			case S14_PERMANENT_HANG -> {
				Thread.sleep(hangMs);
				if (!socket.isClosed()) {
					writeSimpleJson(out, 504, "{\"error\":\"permanent hang simulated\"}", null);
				}
			}
			case S15_SLOW_FIRST_TOKEN -> {
				if (streaming) {
					List<String> frames = List.of(
							ndjsonChunk("Delayed "),
							ndjsonChunk("first "),
							ndjsonChunk("token "),
							ndjsonChunk("complete"),
							ndjsonDoneChunk());
					writeStreamFrames(out, frames, slowFirstTokenMs, slowChunkGapMs);
				}
				else {
					Thread.sleep(slowFirstTokenMs);
					writeSuccess(out, false);
				}
			}
		}
	}

	private void writeSuccess(OutputStream out, boolean streaming) throws IOException, InterruptedException {
		String content = buildContentForProfile();
		if (!streaming) {
			String escaped = escapeJson(content);
			String json = "{\"model\":\"llama3.2:1b\",\"created_at\":\"2026-12-04T11:00:00Z\","
					+ "\"message\":{\"role\":\"assistant\",\"content\":\"" + escaped + "\"},"
					+ "\"done\":true,\"done_reason\":\"stop\",\"prompt_eval_count\":12,\"eval_count\":18}";
			writeSimpleJson(out, 200, json, null);
		}
		else {
			int mid = Math.max(1, content.length() / 2);
			String p1 = content.substring(0, mid);
			String p2 = content.substring(mid);
			List<String> frames = List.of(
					ndjsonChunk(p1),
					ndjsonChunk(p2),
					ndjsonDoneChunk());
			writeStreamFrames(out, frames, 0L, 0L);
		}
	}

	private String buildContentForProfile() {
		return switch (payloadProfile) {
			case BENCHMARK_TEXT -> "Hello from scripted Ollama benchmark.";
			case CURATED_FILM_SELECTION ->
				"{\"selections\":[{\"movieId\":" + curatedMovieId + ",\"reason\":\"Strong match for a clever mystery investigation.\"}]}";
			case GLOBAL_FILM_DISCOVERY ->
				"{\"films\":[{\"title\":\"The Martian\",\"releaseYear\":2015,"
						+ "\"synopsis\":\"An astronaut is stranded alone on Mars and fights to survive.\","
						+ "\"reason\":\"Directly matches a man left alone on Mars.\"}]}";
		};
	}

	private static String ndjsonChunk(String token) {
		return "{\"model\":\"llama3.2:1b\",\"created_at\":\"2026-12-04T11:00:00Z\","
				+ "\"message\":{\"role\":\"assistant\",\"content\":\"" + escapeJson(token) + "\"},\"done\":false}\n";
	}

	private static String ndjsonDoneChunk() {
		return "{\"model\":\"llama3.2:1b\",\"created_at\":\"2026-12-04T11:00:00Z\","
				+ "\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true,\"done_reason\":\"stop\","
				+ "\"prompt_eval_count\":10,\"eval_count\":6}\n";
	}

	private static void writeSimpleJson(OutputStream out, int status, String json, String extraHeaders)
			throws IOException {
		writeRaw(out, status, "application/json", json.getBytes(StandardCharsets.UTF_8), extraHeaders);
	}

	private static void writeRaw(
			OutputStream out, int status, String contentType, byte[] body, String extraHeaders) throws IOException {
		StringBuilder hdr = new StringBuilder();
		hdr.append("HTTP/1.1 ").append(status).append(' ').append(reasonPhrase(status)).append("\r\n");
		hdr.append("Content-Type: ").append(contentType).append("\r\n");
		hdr.append("Content-Length: ").append(body.length).append("\r\n");
		if (extraHeaders != null) {
			hdr.append(extraHeaders);
		}
		hdr.append("Connection: close\r\n\r\n");
		out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));
		out.write(body);
		out.flush();
	}

	private static void writeStreamFrames(
			OutputStream out, List<String> frames, long initialDelayMs, long interDelayMs)
			throws IOException, InterruptedException {
		String hdr = "HTTP/1.1 200 OK\r\n"
				+ "Content-Type: application/x-ndjson\r\n"
				+ "Connection: close\r\n\r\n";
		out.write(hdr.getBytes(StandardCharsets.US_ASCII));
		out.flush();

		for (int i = 0; i < frames.size(); i++) {
			long delay = (i == 0) ? initialDelayMs : interDelayMs;
			if (delay > 0) {
				Thread.sleep(delay);
			}
			out.write(frames.get(i).getBytes(StandardCharsets.UTF_8));
			out.flush();
		}
	}

	private static String reasonPhrase(int status) {
		return switch (status) {
			case 200 -> "OK";
			case 400 -> "Bad Request";
			case 401 -> "Unauthorized";
			case 429 -> "Too Many Requests";
			case 500 -> "Internal Server Error";
			case 503 -> "Service Unavailable";
			case 504 -> "Gateway Timeout";
			default -> "Status";
		};
	}

	private static String escapeJson(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
	}

	private record HttpRequestData(String method, String path, String body) {
	}

	private static HttpRequestData readHttpRequest(InputStream in) throws IOException {
		ByteArrayOutputStream headerBuf = new ByteArrayOutputStream(512);
		int prev3 = -1, prev2 = -1, prev1 = -1;
		int b;
		while ((b = in.read()) != -1) {
			headerBuf.write(b);
			if (prev3 == '\r' && prev2 == '\n' && prev1 == '\r' && b == '\n') {
				break;
			}
			prev3 = prev2;
			prev2 = prev1;
			prev1 = b;
		}
		if (headerBuf.size() == 0) {
			return null;
		}
		String headerText = headerBuf.toString(StandardCharsets.US_ASCII);
		String[] lines = headerText.split("\r\n");
		if (lines.length == 0) {
			return null;
		}
		String[] reqLine = lines[0].split(" ");
		String method = reqLine.length > 0 ? reqLine[0] : "POST";
		String path = reqLine.length > 1 ? reqLine[1] : "/";

		int contentLength = 0;
		boolean chunked = false;
		for (int i = 1; i < lines.length; i++) {
			String lower = lines[i].toLowerCase(Locale.ROOT);
			if (lower.startsWith("content-length:")) {
				contentLength = Integer.parseInt(lines[i].substring("content-length:".length()).trim());
			}
			else if (lower.startsWith("transfer-encoding:") && lower.contains("chunked")) {
				chunked = true;
			}
		}

		byte[] bodyBytes;
		if (chunked) {
			bodyBytes = readChunkedBody(in);
		}
		else if (contentLength > 0) {
			bodyBytes = in.readNBytes(contentLength);
		}
		else {
			bodyBytes = new byte[0];
		}
		return new HttpRequestData(method, path, new String(bodyBytes, StandardCharsets.UTF_8));
	}

	private static byte[] readChunkedBody(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		while (true) {
			String sizeLine = readCrLfLine(in);
			if (sizeLine == null) {
				break;
			}
			int semi = sizeLine.indexOf(';');
			String hex = (semi >= 0 ? sizeLine.substring(0, semi) : sizeLine).trim();
			if (hex.isEmpty()) {
				continue;
			}
			int size = Integer.parseInt(hex, 16);
			if (size == 0) {
				readCrLfLine(in);
				break;
			}
			byte[] chunk = in.readNBytes(size);
			out.writeBytes(chunk);
			readCrLfLine(in);
		}
		return out.toByteArray();
	}

	private static String readCrLfLine(InputStream in) throws IOException {
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		int prev = -1;
		int b;
		while ((b = in.read()) != -1) {
			if (prev == '\r' && b == '\n') {
				byte[] raw = buf.toByteArray();
				return new String(raw, 0, Math.max(0, raw.length - 1), StandardCharsets.US_ASCII);
			}
			buf.write(b);
			prev = b;
		}
		return buf.size() == 0 ? null : buf.toString(StandardCharsets.US_ASCII);
	}

	@Override
	public void close() throws IOException {
		running = false;
		serverSocket.close();
		executor.shutdownNow();
	}
}
