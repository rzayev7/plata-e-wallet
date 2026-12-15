package com.plata.ledger.enums;

/**
 * What a ledger transaction represents.
 *
 * <p>Kept deliberately small. A type is added when the platform genuinely does a new kind of
 * thing, not to describe a variation of an existing one — a reversal is a TRANSFER in the other
 * direction, not a type of its own.
 */
public enum TransactionType {

    /** Money entering the platform: the customer's account is credited, SYSTEM is debited. */
    DEPOSIT,

    /** Money leaving the platform: the customer's account is debited, SYSTEM is credited. */
    WITHDRAWAL,

    /** Money moving between two accounts inside the platform. SYSTEM is not involved. */
    TRANSFER,

    /**
     * Written only by migration V11, to carry the balance that {@code accounts.balance} held
     * before the ledger existed. Nothing in the application produces one.
     */
    OPENING_ADJUSTMENT
}
