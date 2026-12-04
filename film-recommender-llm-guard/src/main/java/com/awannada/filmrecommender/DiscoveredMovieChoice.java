package com.awannada.filmrecommender;

public record DiscoveredMovieChoice(
		String title,
		Integer releaseYear,
		String synopsis,
		String reason) {
}
