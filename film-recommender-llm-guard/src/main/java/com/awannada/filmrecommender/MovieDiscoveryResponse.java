package com.awannada.filmrecommender;

import java.util.List;

public record MovieDiscoveryResponse(List<DiscoveredMovieChoice> films) {
}
