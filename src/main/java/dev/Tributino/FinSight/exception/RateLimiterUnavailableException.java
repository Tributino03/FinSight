package dev.Tributino.FinSight.exception;

public class RateLimiterUnavailableException extends RuntimeException {

    public RateLimiterUnavailableException(Throwable cause) {
        super("Service temporarily unavailable. Please try again later.", cause);
    }
}
