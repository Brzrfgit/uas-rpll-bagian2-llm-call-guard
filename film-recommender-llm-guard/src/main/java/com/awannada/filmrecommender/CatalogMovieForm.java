package com.awannada.filmrecommender;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CatalogMovieForm(
		@NotBlank(message = "Enter a film title.") @Size(max = 160) String title,
		@NotNull(message = "Enter a release year.") @Min(1888) @Max(2035) Integer releaseYear,
		@NotBlank(message = "Choose or enter a genre.") @Size(max = 80) String genre,
		@NotBlank(message = "Enter a short synopsis.") @Size(max = 1200) String synopsis) {
}
