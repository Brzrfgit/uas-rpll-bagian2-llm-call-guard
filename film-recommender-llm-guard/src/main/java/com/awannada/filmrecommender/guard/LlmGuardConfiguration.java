package com.awannada.filmrecommender.guard;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.model.ollama.autoconfigure.OllamaConnectionDetails;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Spring Boot integration wiring the HTTP-boundary guard beneath Spring AI's {@link OllamaApi}
 * (both synchronous {@code RestClient} and reactive streaming {@code WebClient}) while disabling
 * Spring AI's outer retry loop so one contract governs every call.
 */
@Configuration
@EnableConfigurationProperties(LlmGuardProperties.class)
public class LlmGuardConfiguration {

	@Bean
	@ConditionalOnMissingBean
	public GuardPolicy guardPolicy(LlmGuardProperties properties) {
		return properties.toPolicy();
	}

	@Bean
	@ConditionalOnMissingBean
	public GuardTelemetryRecorder guardTelemetryRecorder() {
		return new GuardTelemetryRecorder();
	}

	@Bean
	@ConditionalOnMissingBean
	public ObservationRegistry observationRegistry(GuardTelemetryRecorder recorder) {
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);
		return registry;
	}

	@Bean
	@ConditionalOnProperty(name = "film.guard.enabled", havingValue = "true", matchIfMissing = true)
	@ConditionalOnMissingBean(RetryTemplate.class)
	public RetryTemplate guardedZeroRetryTemplate() {
		return new RetryTemplate(RetryPolicy.withMaxRetries(0));
	}

	@Bean
	@ConditionalOnProperty(name = "film.guard.enabled", havingValue = "true", matchIfMissing = true)
	@ConditionalOnMissingBean(OllamaApi.class)
	public OllamaApi guardedOllamaApi(
			OllamaConnectionDetails connectionDetails,
			GuardPolicy policy,
			ObservationRegistry observationRegistry,
			ObjectProvider<ResponseErrorHandler> errorHandlerProvider) {

		RestClient.Builder restBuilder = RestClient.builder()
				.requestFactory(new GuardedClientHttpRequestFactory(policy, observationRegistry));
		WebClient.Builder webBuilder = WebClient.builder()
				.clientConnector(new GuardedClientHttpConnector(policy, observationRegistry));

		return OllamaApi.builder()
				.baseUrl(connectionDetails.getBaseUrl())
				.restClientBuilder(restBuilder)
				.webClientBuilder(webBuilder)
				.responseErrorHandler(errorHandlerProvider.getIfAvailable(() -> RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER))
				.build();
	}
}
