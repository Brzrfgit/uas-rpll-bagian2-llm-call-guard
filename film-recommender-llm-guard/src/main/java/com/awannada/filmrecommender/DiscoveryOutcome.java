package com.awannada.filmrecommender;

import java.util.List;

public record DiscoveryOutcome(
		RecommendationOutcome.Status status,
		List<DiscoveryItemView> films,
		String modelName,
		long responseTimeMs,
		String message) {

	public DiscoveryOutcome {
		films = List.copyOf(films);
	}

	public static DiscoveryOutcome success(List<DiscoveryItemView> films, String modelName, long responseTimeMs) {
		return new DiscoveryOutcome(RecommendationOutcome.Status.SUCCESS, films, modelName, responseTimeMs, "");
	}

	public static DiscoveryOutcome noResults() {
		return new DiscoveryOutcome(
				RecommendationOutcome.Status.NO_RESULTS, List.of(), "", 0L, "No matching films were found.");
	}

	public static DiscoveryOutcome error() {
		return new DiscoveryOutcome(
				RecommendationOutcome.Status.ERROR,
				List.of(),
				"",
				0L,
				"AI film discovery is temporarily unavailable. Please try again.");
	}
}
