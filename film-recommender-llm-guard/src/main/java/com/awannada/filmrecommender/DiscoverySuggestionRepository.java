package com.awannada.filmrecommender;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DiscoverySuggestionRepository extends JpaRepository<DiscoverySuggestion, Long> {

	List<DiscoverySuggestion> findByTitleIgnoreCaseAndReleaseYear(String title, int releaseYear);
}
