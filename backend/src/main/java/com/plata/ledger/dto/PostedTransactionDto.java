package com.plata.ledger.dto;

import com.plata.common.money.Currency;
import com.plata.ledger.entity.LedgerTransaction;
import com.plata.ledger.enums.TransactionType;
import java.time.Instant;
import java.util.UUID;

/**
 * What the ledger gives back after accepting a movement.
 *
 * <p>A record rather than the {@link LedgerTransaction} entity itself: ADR-0004 rule 3 keeps a
 * module's entities to itself, and handing a managed entity to another module would also hand it
 * the ability to mutate the ledger outside the aggregate's own guards.
 */
public record PostedTransactionDto(
        UUID transactionId,
        TransactionType type,
        long amount,
        Currency currency,
        Instant createdAt
) {

    public static PostedTransactionDto of(LedgerTransaction transaction) {
        return new PostedTransactionDto(
                transaction.getId(),
                transaction.getType(),
                transaction.getAmount(),
                transaction.getCurrency(),
                transaction.getCreatedAt());
    }
}
