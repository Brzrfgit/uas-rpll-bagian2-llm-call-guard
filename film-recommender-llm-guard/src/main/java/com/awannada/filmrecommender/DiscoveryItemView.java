package com.awannada.filmrecommender;

public record DiscoveryItemView(
		Long suggestionId,
		String title,
		int releaseYear,
		String genre,
		String synopsis,
		String reason,
		boolean inCatalog) {
}
