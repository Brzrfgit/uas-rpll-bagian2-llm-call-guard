package com.awannada.filmrecommender.guard;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the HTTP-boundary LLM call guard ({@code film.guard.*}).
 */
@ConfigurationProperties(prefix = "film.guard")
public class LlmGuardProperties {

	private boolean enabled = true;
	private int maxAttempts = 3;
	private Duration responseTimeout = Duration.ofSeconds(60);
	private Duration firstEventTimeout = Duration.ofSeconds(30);
	private Duration idleTimeout = Duration.ofSeconds(30);
	private Duration totalBudget = Duration.ofMinutes(5);
	private Duration baseBackoff = Duration.ofMillis(500);
	private Duration maxBackoff = Duration.ofSeconds(8);
	private Duration maxRetryAfter = Duration.ofSeconds(30);
	private double jitter = 0.5;
	private long randomSeed = 42L;

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public int getMaxAttempts() {
		return maxAttempts;
	}

	public void setMaxAttempts(int maxAttempts) {
		this.maxAttempts = maxAttempts;
	}

	public Duration getResponseTimeout() {
		return responseTimeout;
	}

	public void setResponseTimeout(Duration responseTimeout) {
		this.responseTimeout = responseTimeout;
	}

	public Duration getFirstEventTimeout() {
		return firstEventTimeout;
	}

	public void setFirstEventTimeout(Duration firstEventTimeout) {
		this.firstEventTimeout = firstEventTimeout;
	}

	public Duration getIdleTimeout() {
		return idleTimeout;
	}

	public void setIdleTimeout(Duration idleTimeout) {
		this.idleTimeout = idleTimeout;
	}

	public Duration getTotalBudget() {
		return totalBudget;
	}

	public void setTotalBudget(Duration totalBudget) {
		this.totalBudget = totalBudget;
	}

	public Duration getBaseBackoff() {
		return baseBackoff;
	}

	public void setBaseBackoff(Duration baseBackoff) {
		this.baseBackoff = baseBackoff;
	}

	public Duration getMaxBackoff() {
		return maxBackoff;
	}

	public void setMaxBackoff(Duration maxBackoff) {
		this.maxBackoff = maxBackoff;
	}

	public Duration getMaxRetryAfter() {
		return maxRetryAfter;
	}

	public void setMaxRetryAfter(Duration maxRetryAfter) {
		this.maxRetryAfter = maxRetryAfter;
	}

	public double getJitter() {
		return jitter;
	}

	public void setJitter(double jitter) {
		this.jitter = jitter;
	}

	public long getRandomSeed() {
		return randomSeed;
	}

	public void setRandomSeed(long randomSeed) {
		this.randomSeed = randomSeed;
	}

	public GuardPolicy toPolicy() {
		return new GuardPolicy(
				maxAttempts,
				responseTimeout,
				firstEventTimeout,
				idleTimeout,
				totalBudget,
				baseBackoff,
				maxBackoff,
				maxRetryAfter,
				jitter,
				randomSeed);
	}
}
