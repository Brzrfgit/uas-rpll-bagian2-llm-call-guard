package com.awannada.filmrecommender;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "discovery_suggestions", uniqueConstraints = @UniqueConstraint(
		name = "uk_discovery_suggestions_request_rank",
		columnNames = { "request_id", "rank" }))
public class DiscoverySuggestion {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "request_id", nullable = false)
	private DiscoveryRequest request;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "catalog_movie_id")
	private Movie catalogMovie;

	@Column(name = "rank", nullable = false)
	private int rank;

	@Column(nullable = false, length = 160)
	private String title;

	@Column(name = "release_year", nullable = false)
	private int releaseYear;

	@Column(nullable = false, length = 80)
	private String genre;

	@Column(nullable = false, length = 1200)
	private String synopsis;

	@Column(nullable = false, length = 500)
	private String reason;

	protected DiscoverySuggestion() {
	}

	DiscoverySuggestion(
			DiscoveryRequest request,
			int rank,
			String title,
			int releaseYear,
			String genre,
			String synopsis,
			String reason,
			Movie catalogMovie) {
		this.request = request;
		this.rank = rank;
		this.title = title;
		this.releaseYear = releaseYear;
		this.genre = genre;
		this.synopsis = synopsis;
		this.reason = reason;
		this.catalogMovie = catalogMovie;
	}

	public void linkCatalogMovie(Movie movie) {
		this.catalogMovie = movie;
	}

	public Long getId() {
		return id;
	}

	public DiscoveryRequest getRequest() {
		return request;
	}

	public Movie getCatalogMovie() {
		return catalogMovie;
	}

	public boolean isInCatalog() {
		return catalogMovie != null;
	}

	public int getRank() {
		return rank;
	}

	public String getTitle() {
		return title;
	}

	public int getReleaseYear() {
		return releaseYear;
	}

	public String getGenre() {
		return genre;
	}

	public String getSynopsis() {
		return synopsis;
	}

	public String getReason() {
		return reason;
	}
}
