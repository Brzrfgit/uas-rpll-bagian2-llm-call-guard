package com.awannada.filmrecommender;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MovieDiscoveryService {

	private static final Logger LOGGER = LoggerFactory.getLogger(MovieDiscoveryService.class);
	private static final int MAX_DISCOVERIES = 3;
	private static final int MAX_TITLE_LENGTH = 160;
	private static final int MAX_SYNOPSIS_LENGTH = 1200;
	private static final int MAX_REASON_LENGTH = 500;

	private final MovieRepository movieRepository;
	private final DiscoveryRequestRepository discoveryRequestRepository;
	private final DiscoverySuggestionRepository discoverySuggestionRepository;
	private final MovieDiscoveryClient discoveryClient;
	private final String modelName;

	public MovieDiscoveryService(
			MovieRepository movieRepository,
			DiscoveryRequestRepository discoveryRequestRepository,
			DiscoverySuggestionRepository discoverySuggestionRepository,
			MovieDiscoveryClient discoveryClient,
			@Value("${spring.ai.ollama.chat.model:llama3.2}") String modelName) {
		this.movieRepository = movieRepository;
		this.discoveryRequestRepository = discoveryRequestRepository;
		this.discoverySuggestionRepository = discoverySuggestionRepository;
		this.discoveryClient = discoveryClient;
		this.modelName = modelName;
	}

	@Transactional
	public DiscoveryOutcome discover(RecommendationForm form) {
		long startedAt = System.nanoTime();
		try {
			MovieDiscoveryResponse response = discoveryClient.discover(form.genre(), form.preferences());
			long elapsedMs = Math.max(1L, (System.nanoTime() - startedAt) / 1_000_000L);
			List<DiscoveredMovieChoice> choices = validateAndSanitize(response);
			if (choices.isEmpty()) {
				return DiscoveryOutcome.noResults();
			}

			DiscoveryRequest request = new DiscoveryRequest(
					form.genre().trim(), form.preferences().trim(), modelName, elapsedMs);
			for (int index = 0; index < choices.size(); index++) {
				DiscoveredMovieChoice choice = choices.get(index);
				String title = truncate(choice.title().trim(), MAX_TITLE_LENGTH);
				int year = choice.releaseYear();
				String synopsis = truncate(choice.synopsis().trim(), MAX_SYNOPSIS_LENGTH);
				String reason = truncate(choice.reason().trim(), MAX_REASON_LENGTH);
				Movie existingCatalogMovie = movieRepository
						.findByTitleIgnoreCaseAndReleaseYear(title, year)
						.orElse(null);
				request.addSuggestion(index + 1, title, year, form.genre().trim(), synopsis, reason, existingCatalogMovie);
			}

			DiscoveryRequest saved = discoveryRequestRepository.saveAndFlush(request);
			List<DiscoveryItemView> views = saved.getSuggestions().stream()
					.map(suggestion -> new DiscoveryItemView(
							suggestion.getId(),
							suggestion.getTitle(),
							suggestion.getReleaseYear(),
							suggestion.getGenre(),
							suggestion.getSynopsis(),
							suggestion.getReason(),
							suggestion.isInCatalog()))
					.toList();
			return DiscoveryOutcome.success(views, modelName, elapsedMs);
		}
		catch (MovieSelectionException exception) {
			LOGGER.warn("AI global film discovery failed; no discovery request was saved.", exception);
			return DiscoveryOutcome.error();
		}
	}

	@Transactional
	public CatalogSaveResult promoteSuggestionToCatalog(Long suggestionId) {
		DiscoverySuggestion suggestion = discoverySuggestionRepository.findById(suggestionId)
				.orElseThrow(() -> new IllegalArgumentException("Discovery suggestion not found."));
		Optional<Movie> existing = movieRepository.findByTitleIgnoreCaseAndReleaseYear(
				suggestion.getTitle(), suggestion.getReleaseYear());
		boolean created = existing.isEmpty();
		Movie catalogMovie = existing.orElseGet(() -> movieRepository.saveAndFlush(new Movie(
				suggestion.getTitle(),
				suggestion.getReleaseYear(),
				suggestion.getGenre(),
				suggestion.getSynopsis())));

		linkMatchingSuggestions(catalogMovie);
		return new CatalogSaveResult(catalogMovie, created);
	}

	@Transactional
	public CatalogSaveResult addCatalogMovie(CatalogMovieForm form) {
		String title = form.title().trim();
		int year = form.releaseYear();
		String genre = form.genre().trim();
		String synopsis = form.synopsis().trim();

		Optional<Movie> existing = movieRepository.findByTitleIgnoreCaseAndReleaseYear(title, year);
		boolean created = existing.isEmpty();
		Movie movie = existing.orElseGet(() -> movieRepository.saveAndFlush(new Movie(title, year, genre, synopsis)));
		linkMatchingSuggestions(movie);
		return new CatalogSaveResult(movie, created);
	}

	private void linkMatchingSuggestions(Movie movie) {
		List<DiscoverySuggestion> matching = discoverySuggestionRepository
				.findByTitleIgnoreCaseAndReleaseYear(movie.getTitle(), movie.getReleaseYear());
		for (DiscoverySuggestion item : matching) {
			item.linkCatalogMovie(movie);
		}
		discoverySuggestionRepository.flush();
	}

	private List<DiscoveredMovieChoice> validateAndSanitize(MovieDiscoveryResponse response) {
		if (response == null || response.films() == null) {
			throw new MovieSelectionException("The AI returned a malformed discovery response.");
		}
		List<DiscoveredMovieChoice> valid = new ArrayList<>();
		for (DiscoveredMovieChoice choice : response.films()) {
			if (choice == null
					|| choice.title() == null || choice.title().isBlank()
					|| choice.releaseYear() == null || choice.releaseYear() < 1888 || choice.releaseYear() > 2035
					|| choice.synopsis() == null || choice.synopsis().isBlank()
					|| choice.reason() == null || choice.reason().isBlank()) {
				throw new MovieSelectionException("The AI returned an incomplete film discovery entry.");
			}
			valid.add(choice);
			if (valid.size() == MAX_DISCOVERIES) {
				break;
			}
		}
		return valid;
	}

	private String truncate(String text, int maxLength) {
		return text.length() <= maxLength ? text : text.substring(0, maxLength);
	}

	public record CatalogSaveResult(Movie movie, boolean created) {
	}
}
