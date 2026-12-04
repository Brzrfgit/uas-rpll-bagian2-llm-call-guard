package com.awannada.filmrecommender;

import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DiscoveryRequestRepository extends JpaRepository<DiscoveryRequest, Long> {

	@EntityGraph(attributePaths = { "suggestions", "suggestions.catalogMovie" })
	List<DiscoveryRequest> findAllByOrderByCreatedAtDesc();
}
