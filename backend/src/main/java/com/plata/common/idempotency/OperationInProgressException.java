package com.plata.common.idempotency;

/**
 * An operation with this key is already running, or stopped partway through.
 *
 * <p>Answered as a 409 so that a client retries later rather than treating the request as failed
 * and sending it again under a fresh key — which would be the one way to end up paying twice.
 */
public class OperationInProgressException extends RuntimeException {

    public OperationInProgressException(String idempotencyKey) {
        super("An operation for idempotency key '" + idempotencyKey + "' is already in progress");
    }
}
