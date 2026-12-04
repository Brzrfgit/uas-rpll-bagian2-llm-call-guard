package com.awannada.filmrecommender;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(RealHttpRedirectTests.StubConfig.class)
class RealHttpRedirectTests {

	@LocalServerPort
	private int port;

	@Autowired
	private MovieRepository movieRepository;

	@Autowired
	private StubSelector stubSelector;

	@Test
	void firstFormSubmissionWithoutExistingSessionRedirectsCleanlyWithoutHttp500() throws Exception {
		Movie candidate = movieRepository.findByGenreIgnoreCaseOrderByTitleAsc("Mystery").get(0);
		stubSelector.selection = new MovieSelection(candidate.getId(), "Sharp investigation.");

		CookieManager cookieManager = new CookieManager();
		HttpClient client = HttpClient.newBuilder()
				.cookieHandler(cookieManager)
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();

		String formBody = "genre=" + URLEncoder.encode("Mystery", StandardCharsets.UTF_8)
				+ "&preferences=" + URLEncoder.encode("Clever detective story", StandardCharsets.UTF_8);

		HttpResponse<String> postResponse = client.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/recommendations"))
						.header("Content-Type", "application/x-www-form-urlencoded")
						.POST(HttpRequest.BodyPublishers.ofString(formBody))
						.build(),
				HttpResponse.BodyHandlers.ofString());

		assertEquals(302, postResponse.statusCode());
		String location = postResponse.headers().firstValue("Location").orElse(null);
		assertNotNull(location);
		assertFalse(location.contains(";jsessionid"), "Redirect Location must not contain ;jsessionid");

		URI redirectTarget = URI.create("http://localhost:" + port + "/").resolve(location);
		HttpResponse<String> getResponse = client.send(
				HttpRequest.newBuilder(redirectTarget).GET().build(),
				HttpResponse.BodyHandlers.ofString());

		assertEquals(200, getResponse.statusCode());
		assertTrue(getResponse.body().contains(candidate.getTitle()));
		assertTrue(getResponse.body().contains("Sharp investigation."));
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class StubConfig {

		@Bean
		@Primary
		StubSelector stubSelector() {
			return new StubSelector();
		}
	}

	static class StubSelector implements MovieSelectionClient {

		MovieSelection selection;

		@Override
		public MovieSelectionResponse select(String genre, String preferences, List<Movie> candidates) {
			return new MovieSelectionResponse(List.of(selection));
		}
	}
}
