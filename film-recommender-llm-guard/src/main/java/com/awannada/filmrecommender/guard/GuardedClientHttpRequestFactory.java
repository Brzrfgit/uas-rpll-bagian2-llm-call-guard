package com.awannada.filmrecommender.guard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Spring {@link ClientHttpRequestFactory} adapter placing the shared {@link GuardSyncExecutor}
 * beneath Spring AI's {@code OllamaApi} synchronous {@code RestClient}.
 */
public class GuardedClientHttpRequestFactory implements ClientHttpRequestFactory {

	private final GuardSyncExecutor executor;

	public GuardedClientHttpRequestFactory(GuardPolicy policy, ObservationRegistry registry) {
		this(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(), policy, registry);
	}

	public GuardedClientHttpRequestFactory(
			HttpClient httpClient, GuardPolicy policy, ObservationRegistry registry) {
		this.executor = new GuardSyncExecutor(httpClient, policy, registry, "spring_ai_ollama");
	}

	@Override
	public ClientHttpRequest createRequest(URI uri, HttpMethod httpMethod) throws IOException {
		return new BufferedGuardedRequest(uri, httpMethod);
	}

	private final class BufferedGuardedRequest implements ClientHttpRequest {

		private final URI uri;
		private final HttpMethod method;
		private final HttpHeaders headers = new HttpHeaders();
		private final Map<String, Object> attributes = new java.util.concurrent.ConcurrentHashMap<>();
		private final ByteArrayOutputStream bodyBuffer = new ByteArrayOutputStream(512);

		BufferedGuardedRequest(URI uri, HttpMethod method) {
			this.uri = uri;
			this.method = method;
		}

		@Override
		public HttpMethod getMethod() {
			return method;
		}

		@Override
		public URI getURI() {
			return uri;
		}

		@Override
		public Map<String, Object> getAttributes() {
			return attributes;
		}

		@Override
		public HttpHeaders getHeaders() {
			return headers;
		}

		@Override
		public OutputStream getBody() throws IOException {
			return bodyBuffer;
		}

		@Override
		public ClientHttpResponse execute() throws IOException {
			boolean validateChatWire = uri.getPath() != null && uri.getPath().endsWith("/api/chat");
			Map<String, List<String>> headerMap = new java.util.LinkedHashMap<>();
			headers.forEach(headerMap::put);
			GuardSyncExecutor.SyncOutcome outcome = executor.execute(
					method.name(),
					uri,
					headerMap,
					bodyBuffer.toByteArray(),
					validateChatWire);
			return new BufferedGuardedResponse(outcome.statusCode(), outcome.headers(), outcome.body());
		}
	}

	private static final class BufferedGuardedResponse implements ClientHttpResponse {

		private final HttpStatusCode statusCode;
		private final HttpHeaders headers = new HttpHeaders();
		private final byte[] body;

		BufferedGuardedResponse(int status, Map<String, List<String>> rawHeaders, byte[] body) {
			this.statusCode = HttpStatusCode.valueOf(status);
			if (rawHeaders != null) {
				rawHeaders.forEach((k, v) -> {
					if (k != null && !k.startsWith(":")) {
						this.headers.addAll(k, v);
					}
				});
			}
			this.body = body;
		}

		@Override
		public HttpStatusCode getStatusCode() {
			return statusCode;
		}

		@Override
		public String getStatusText() {
			return "";
		}

		@Override
		public HttpHeaders getHeaders() {
			return headers;
		}

		@Override
		public InputStream getBody() {
			return new ByteArrayInputStream(body);
		}

		@Override
		public void close() {
		}
	}
}
