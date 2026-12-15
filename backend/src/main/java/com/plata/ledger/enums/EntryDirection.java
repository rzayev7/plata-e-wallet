package com.plata.ledger.enums;

/**
 * Which way money moved for the account an entry is written against.
 *
 * <p>From the account holder's point of view: a {@code CREDIT} increases the balance, a
 * {@code DEBIT} decreases it. This is the customer's view rather than the bookkeeper's — in
 * double-entry accounting proper, a customer deposit credits a liability, so the signs are the
 * other way round. The customer-facing meaning is chosen deliberately, because every reader of
 * this codebase will be looking at it from the wallet side, and a ledger whose "credit" makes
 * balances go down would be misread every single time.
 *
 * <p>Amounts are always positive; direction carries the sign.
 */
public enum EntryDirection {
    DEBIT,
    CREDIT;

    /** The multiplier this direction contributes to a balance. */
    public int signum() {
        return this == CREDIT ? 1 : -1;
    }

    public EntryDirection opposite() {
        return this == CREDIT ? DEBIT : CREDIT;
    }
}
