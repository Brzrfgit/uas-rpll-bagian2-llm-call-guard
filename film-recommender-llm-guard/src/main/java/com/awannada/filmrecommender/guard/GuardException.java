package com.awannada.filmrecommender.guard;

/**
 * Exception raised when an HTTP-boundary reliability contract clause is violated
 * (e.g., no response, malformed JSON, empty output, truncated stream, or stream error event).
 */
public class GuardException extends RuntimeException {

	private final FailureKind kind;
	private final int httpStatus;
	private final int attempts;

	public GuardException(FailureKind kind, String message) {
		this(kind, -1, 1, message, null);
	}

	public GuardException(FailureKind kind, String message, Throwable cause) {
		this(kind, -1, 1, message, cause);
	}

	public GuardException(FailureKind kind, int httpStatus, int attempts, String message, Throwable cause) {
		super(message, cause);
		this.kind = kind;
		this.httpStatus = httpStatus;
		this.attempts = attempts;
	}

	public FailureKind getKind() {
		return kind;
	}

	public int getHttpStatus() {
		return httpStatus;
	}

	public int getAttempts() {
		return attempts;
	}

	/**
	 * Searches the causal chain of any Throwable for a {@link GuardException}.
	 */
	public static GuardException findInChain(Throwable throwable) {
		Throwable current = throwable;
		int depth = 0;
		while (current != null && depth < 32) {
			if (current instanceof GuardException guardException) {
				return guardException;
			}
			current = current.getCause();
			depth++;
		}
		return null;
	}
}
