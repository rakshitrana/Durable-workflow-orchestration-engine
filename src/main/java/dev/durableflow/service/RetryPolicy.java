package dev.durableflow.service;

import java.time.Duration;

public final class RetryPolicy {
    private static final long MAX_BACKOFF_MILLIS = Duration.ofMinutes(5).toMillis();

    private RetryPolicy() {
    }

    public static Duration backoff(long initialMillis, int failedAttempt) {
        if (initialMillis < 1 || failedAttempt < 1) {
            throw new IllegalArgumentException("Backoff and attempt must be positive");
        }
        int exponent = Math.min(failedAttempt - 1, 30);
        long multiplier = 1L << exponent;
        long delay = initialMillis > MAX_BACKOFF_MILLIS / multiplier
                ? MAX_BACKOFF_MILLIS
                : Math.min(initialMillis * multiplier, MAX_BACKOFF_MILLIS);
        return Duration.ofMillis(delay);
    }
}