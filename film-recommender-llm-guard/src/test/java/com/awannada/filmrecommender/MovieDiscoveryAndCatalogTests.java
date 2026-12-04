package com.awannada.filmrecommender;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(MovieDiscoveryAndCatalogTests.StubDiscoveryConfig.class)
@Transactional
class MovieDiscoveryAndCatalogTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MovieRepository movieRepository;

	@Autowired
	private DiscoveryRequestRepository discoveryRequestRepository;

	@Autowired
	private DiscoverySuggestionRepository discoverySuggestionRepository;

	@Autowired
	private StubMovieDiscoveryClient discoveryClient;

	@BeforeEach
	void resetState() {
		discoveryRequestRepository.deleteAll();
		discoveryClient.reset();
	}

	@Test
	void discoveryModeFindsOpenWorldFilmAndSavesTelemetryHistory() throws Exception {
		discoveryClient.respond(List.of(new DiscoveredMovieChoice(
				"How to Train Your Dragon",
				2010,
				"A young Viking defies tradition by befriending an injured dragon he names Toothless.",
				"Directly matches a Viking son becoming friends with a dragon.")));

		MvcResult postResult = mockMvc.perform(post("/recommendations")
						.param("mode", "DISCOVERY")
						.param("genre", "Animation")
						.param("preferences", "son of viking be friend with a dragon"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"))
				.andReturn();

		String html = mockMvc.perform(get("/").flashAttrs(postResult.getFlashMap()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();

		assertTrue(html.contains("How to Train Your Dragon"));
		assertTrue(html.contains("Directly matches a Viking son becoming friends with a dragon."));
		assertTrue(html.contains("+ Add to Curated Catalog"));
		assertEquals(1, discoveryRequestRepository.count());

		DiscoveryRequest saved = discoveryRequestRepository.findAllByOrderByCreatedAtDesc().get(0);
		assertTrue(saved.getResponseTimeMs() >= 1L);
		assertNotNull(saved.getModelName());
		assertEquals(1, saved.getSuggestions().size());
		assertFalse(saved.getSuggestions().get(0).isInCatalog());
	}

	@Test
	void promoteDiscoverySuggestionAddsFilmToCuratedCatalogIdempotently() throws Exception {
		discoveryClient.respond(List.of(new DiscoveredMovieChoice(
				"How to Train Your Dragon",
				2010,
				"A young Viking defies tradition by befriending an injured dragon.",
				"Matches Viking and dragon friendship.")));

		mockMvc.perform(post("/recommendations")
						.param("mode", "DISCOVERY")
						.param("genre", "Animation")
						.param("preferences", "son of viking be friend with a dragon"))
				.andExpect(status().is3xxRedirection());

		Long suggestionId = discoverySuggestionRepository.findAll().get(0).getId();
		long countBefore = movieRepository.count();

		mockMvc.perform(post("/catalog/from-discovery/" + suggestionId))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"));

		assertEquals(countBefore + 1, movieRepository.count());
		assertTrue(movieRepository.existsByTitleAndReleaseYear("How to Train Your Dragon", 2010));
		assertTrue(discoverySuggestionRepository.findById(suggestionId).orElseThrow().isInCatalog());

		mockMvc.perform(post("/catalog/from-discovery/" + suggestionId))
				.andExpect(status().is3xxRedirection());

		assertEquals(countBefore + 1, movieRepository.count());
	}

	@Test
	void manualCatalogFormAddsFilmAndPreventsDuplicates() throws Exception {
		long initialCount = movieRepository.count();

		MvcResult created = mockMvc.perform(post("/catalog/movies")
						.param("title", "Kung Fu Panda")
						.param("releaseYear", "2008")
						.param("genre", "Animation")
						.param("synopsis", "A clumsy panda is unexpectedly chosen to fulfill an ancient martial arts prophecy."))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"))
				.andReturn();

		String html = mockMvc.perform(get("/").flashAttrs(created.getFlashMap()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();

		assertEquals(initialCount + 1, movieRepository.count());
		assertTrue(html.contains("Added &#39;Kung Fu Panda (2008)&#39; to the curated catalog.")
				|| html.contains("Kung Fu Panda"));

		mockMvc.perform(post("/catalog/movies")
						.param("title", "Kung Fu Panda")
						.param("releaseYear", "2008")
						.param("genre", "Animation")
						.param("synopsis", "Duplicate entry attempt."))
				.andExpect(status().is3xxRedirection());

		assertEquals(initialCount + 1, movieRepository.count());
	}

	@Test
	void malformedDiscoveryOutputIsRejectedWithoutSaving() throws Exception {
		discoveryClient.respondRaw(new MovieDiscoveryResponse(List.of(
				new DiscoveredMovieChoice("", null, "", ""))));

		MvcResult postResult = mockMvc.perform(post("/recommendations")
						.param("mode", "DISCOVERY")
						.param("genre", "Animation")
						.param("preferences", "test query"))
				.andExpect(status().is3xxRedirection())
				.andReturn();

		String html = mockMvc.perform(get("/").flashAttrs(postResult.getFlashMap()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();

		assertTrue(html.contains("AI film discovery is temporarily unavailable. Please try again."));
		assertEquals(0, discoveryRequestRepository.count());
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class StubDiscoveryConfig {

		@Bean
		@Primary
		StubMovieDiscoveryClient stubMovieDiscoveryClient() {
			return new StubMovieDiscoveryClient();
		}
	}

	static class StubMovieDiscoveryClient implements MovieDiscoveryClient {

		private MovieDiscoveryResponse response = new MovieDiscoveryResponse(List.of());

		void reset() {
			response = new MovieDiscoveryResponse(List.of());
		}

		void respond(List<DiscoveredMovieChoice> films) {
			response = new MovieDiscoveryResponse(films);
		}

		void respondRaw(MovieDiscoveryResponse raw) {
			response = raw;
		}

		@Override
		public MovieDiscoveryResponse discover(String genre, String query) {
			return response;
		}
	}
}
