package com.plata.ledger.exception;

/**
 * A ledger transaction whose entries do not sum to zero.
 *
 * <p>This is never a client's fault and never a recoverable condition: it means code tried to
 * create or destroy money. It is deliberately not mapped to a 4xx — it surfaces as a 500 through
 * the catch-all, because the correct response is a stack trace in the logs and a fix, not a
 * polite message to the caller.
 */
public class UnbalancedTransactionException extends RuntimeException {

    public UnbalancedTransactionException(String message) {
        super(message);
    }
}
