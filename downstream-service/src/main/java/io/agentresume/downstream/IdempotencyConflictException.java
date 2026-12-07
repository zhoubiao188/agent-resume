package io.agentresume.downstream;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String key) {
        super("idempotency key was already used with a different payload: " + key);
    }
}
