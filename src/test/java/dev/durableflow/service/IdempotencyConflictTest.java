package dev.durableflow.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class IdempotencyConflictTest {
    @Test
    void conflictNamesTheReusedKey() {
        IdempotencyConflictException exception = new IdempotencyConflictException("order-key");

        assertTrue(exception.getMessage().contains("order-key"));
    }
}
