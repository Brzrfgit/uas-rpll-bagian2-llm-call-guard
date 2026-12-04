package com.awannada.filmrecommender.guard;

/**
 * Failure taxonomy for OpenAI/Ollama HTTP and NDJSON model calls,
 * following the six-clause reliability contract.
 */
public enum FailureKind {

	// Transient failures (FT)
	RATE_LIMITED(true, "rate_limited"),
	SERVER_ERROR(true, "server_error"),
	REQUEST_TIMEOUT(true, "request_timeout"),
	CONNECTION(true, "connection"),
	NO_RESPONSE(true, "no_response"),

	// Permanent failures
	AUTHENTICATION(false, "authentication"),
	CLIENT_ERROR(false, "client_error"),
	MALFORMED_RESPONSE(false, "malformed_response"),
	EMPTY_RESPONSE(false, "empty_response"),
	TRUNCATED_STREAM(false, "truncated_stream"),
	STREAM_ERROR_EVENT(false, "stream_error_event"),
	IDLE_STREAM(false, "idle_stream"),
	CANCELLED(false, "cancelled");

	private final boolean transientFailure;
	private final String tagValue;

	FailureKind(boolean transientFailure, String tagValue) {
		this.transientFailure = transientFailure;
		this.tagValue = tagValue;
	}

	public boolean isTransient() {
		return transientFailure;
	}

	public String tagValue() {
		return tagValue;
	}

	public static FailureKind fromHttpStatus(int statusCode) {
		if (statusCode == 429) {
			return RATE_LIMITED;
		}
		if (statusCode == 408) {
			return REQUEST_TIMEOUT;
		}
		if (statusCode == 401 || statusCode == 403) {
			return AUTHENTICATION;
		}
		if (statusCode >= 500 && statusCode <= 599) {
			return SERVER_ERROR;
		}
		return CLIENT_ERROR;
	}
}
