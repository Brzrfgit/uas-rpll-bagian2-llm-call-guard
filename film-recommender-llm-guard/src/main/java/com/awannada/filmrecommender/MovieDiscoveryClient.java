package com.awannada.filmrecommender;

public interface MovieDiscoveryClient {

	MovieDiscoveryResponse discover(String genre, String query);
}
