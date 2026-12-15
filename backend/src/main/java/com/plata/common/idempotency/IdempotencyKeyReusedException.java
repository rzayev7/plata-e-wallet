package com.plata.common.idempotency;

/**
 * The same idempotency key arrived with a different request body.
 *
 * <p>This is a bug in the caller, not a race. Answering it with the stored response would tell a
 * client that a payment succeeded when what actually succeeded was a different payment, so it is
 * reported rather than absorbed.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException(String idempotencyKey) {
        super("Idempotency key '" + idempotencyKey + "' was already used for a different request");
    }
}
