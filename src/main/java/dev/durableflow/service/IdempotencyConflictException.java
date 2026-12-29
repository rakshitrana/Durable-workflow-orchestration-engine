package dev.durableflow.service;

public class IdempotencyConflictException extends IllegalArgumentException {
    public IdempotencyConflictException(String idempotencyKey) {
        super("Idempotency-Key already used with a different workflow payload: " + idempotencyKey);
    }
}
