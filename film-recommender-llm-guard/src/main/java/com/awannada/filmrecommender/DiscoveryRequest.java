package com.awannada.filmrecommender;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

@Entity
@Table(name = "discovery_requests")
public class DiscoveryRequest {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 80)
	private String genre;

	@Column(name = "query_text", nullable = false, length = 300)
	private String queryText;

	@Column(name = "model_name", nullable = false, length = 80)
	private String modelName;

	@Column(name = "response_time_ms", nullable = false)
	private long responseTimeMs;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("rank ASC")
	private List<DiscoverySuggestion> suggestions = new ArrayList<>();

	protected DiscoveryRequest() {
	}

	public DiscoveryRequest(String genre, String queryText, String modelName, long responseTimeMs) {
		this.genre = genre;
		this.queryText = queryText;
		this.modelName = modelName;
		this.responseTimeMs = responseTimeMs;
		this.createdAt = Instant.now();
	}

	public DiscoverySuggestion addSuggestion(
			 int rank, String title, int releaseYear, String genre, String synopsis, String reason, Movie catalogMovie) {
		DiscoverySuggestion suggestion = new DiscoverySuggestion(
				this, rank, title, releaseYear, genre, synopsis, reason, catalogMovie);
		suggestions.add(suggestion);
		return suggestion;
	}

	public Long getId() {
		return id;
	}

	public String getGenre() {
		return genre;
	}

	public String getQueryText() {
		return queryText;
	}

	public String getModelName() {
		return modelName;
	}

	public long getResponseTimeMs() {
		return responseTimeMs;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public List<DiscoverySuggestion> getSuggestions() {
		return suggestions;
	}
}
