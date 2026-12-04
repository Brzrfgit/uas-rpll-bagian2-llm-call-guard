package com.awannada.filmrecommender.guard;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import io.micrometer.observation.ObservationRegistry;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.client.reactive.ClientHttpConnector;
import org.springframework.http.client.reactive.ClientHttpRequest;
import org.springframework.http.client.reactive.ClientHttpResponse;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Spring WebFlux {@link ClientHttpConnector} adapter placing the shared {@link GuardStreamExecutor}
 * beneath Spring AI's {@code OllamaApi} reactive streaming {@code WebClient}.
 */
public class GuardedClientHttpConnector implements ClientHttpConnector {

	private final GuardStreamExecutor executor;
	private final DataBufferFactory bufferFactory = DefaultDataBufferFactory.sharedInstance;

	public GuardedClientHttpConnector(GuardPolicy policy, ObservationRegistry registry) {
		this(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(), policy, registry);
	}

	public GuardedClientHttpConnector(
			HttpClient httpClient, GuardPolicy policy, ObservationRegistry registry) {
		this.executor = new GuardStreamExecutor(httpClient, policy, registry, "spring_ai_ollama");
	}

	@Override
	public Mono<ClientHttpResponse> connect(
			HttpMethod method,
			URI uri,
			Function<? super ClientHttpRequest, Mono<Void>> requestCallback) {

		CapturedClientHttpRequest request = new CapturedClientHttpRequest(method, uri, bufferFactory);
		return requestCallback.apply(request)
				.then(Mono.fromCallable(() -> {
					Map<String, List<String>> headerMap = new java.util.LinkedHashMap<>();
					request.getHeaders().forEach(headerMap::put);
					GuardStreamExecutor.OpenedStream opened = executor.open(
							method.name(),
							uri,
							headerMap,
							request.bodyBytes());
					return (ClientHttpResponse) new GuardedReactiveResponse(opened, bufferFactory);
				}).subscribeOn(Schedulers.boundedElastic()));
	}

	private static final class CapturedClientHttpRequest implements ClientHttpRequest {

		private final HttpMethod method;
		private final URI uri;
		private final DataBufferFactory bufferFactory;
		private final HttpHeaders headers = new HttpHeaders();
		private final MultiValueMap<String, org.springframework.http.HttpCookie> cookies = new LinkedMultiValueMap<>();
		private final Map<String, Object> attributes = new java.util.concurrent.ConcurrentHashMap<>();
		private final ByteArrayOutputStream bodyBuffer = new ByteArrayOutputStream(512);

		CapturedClientHttpRequest(HttpMethod method, URI uri, DataBufferFactory bufferFactory) {
			this.method = method;
			this.uri = uri;
			this.bufferFactory = bufferFactory;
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
		public MultiValueMap<String, org.springframework.http.HttpCookie> getCookies() {
			return cookies;
		}

		@Override
		public <T> T getNativeRequest() {
			return null;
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
		public DataBufferFactory bufferFactory() {
			return bufferFactory;
		}

		@Override
		public void beforeCommit(java.util.function.Supplier<? extends Mono<Void>> action) {
		}

		@Override
		public boolean isCommitted() {
			return false;
		}

		@Override
		public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
			return DataBufferUtils.join(Flux.from(body))
					.doOnNext(buf -> {
						byte[] bytes = new byte[buf.readableByteCount()];
						buf.read(bytes);
						DataBufferUtils.release(buf);
						bodyBuffer.writeBytes(bytes);
					})
					.then();
		}

		@Override
		public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
			return writeWith(Flux.from(body).flatMap(p -> p));
		}

		@Override
		public Mono<Void> setComplete() {
			return Mono.empty();
		}

		byte[] bodyBytes() {
			return bodyBuffer.toByteArray();
		}
	}

	private static final class GuardedReactiveResponse implements ClientHttpResponse {

		private final HttpStatusCode statusCode;
		private final HttpHeaders headers = new HttpHeaders();
		private final Flux<DataBuffer> body;

		GuardedReactiveResponse(GuardStreamExecutor.OpenedStream opened, DataBufferFactory bufferFactory) {
			this.statusCode = HttpStatusCode.valueOf(opened.statusCode());
			if (opened.headers() != null) {
				opened.headers().forEach((k, v) -> {
					if (k != null && !k.startsWith(":")) {
						this.headers.addAll(k, v);
					}
				});
			}
			// Ensure Spring AI's JacksonDecoder treats NDJSON chunks cleanly
			if (this.headers.getContentType() == null) {
				this.headers.setContentType(MediaType.APPLICATION_NDJSON);
			}
			this.body = opened.frames().map(bytes -> {
				DataBuffer buf = bufferFactory.allocateBuffer(bytes.length);
				buf.write(bytes);
				return buf;
			});
		}

		@Override
		public HttpStatusCode getStatusCode() {
			return statusCode;
		}

		@Override
		public MultiValueMap<String, ResponseCookie> getCookies() {
			return new LinkedMultiValueMap<>();
		}

		@Override
		public HttpHeaders getHeaders() {
			return headers;
		}

		@Override
		public Flux<DataBuffer> getBody() {
			return body;
		}
	}
}
