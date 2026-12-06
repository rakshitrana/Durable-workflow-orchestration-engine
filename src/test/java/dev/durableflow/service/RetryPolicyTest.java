package dev.durableflow.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RetryPolicyTest {
    @Test
    void doublesBackoffAndCapsAtFiveMinutes() {
        assertEquals(Duration.ofMillis(500), RetryPolicy.backoff(500, 1));
        assertEquals(Duration.ofSeconds(1), RetryPolicy.backoff(500, 2));
        assertEquals(Duration.ofMinutes(5), RetryPolicy.backoff(30_000, 5));
    }

    @Test
    void rejectsInvalidBackoffInputs() {
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.backoff(0, 1));
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.backoff(100, 0));
    }
}