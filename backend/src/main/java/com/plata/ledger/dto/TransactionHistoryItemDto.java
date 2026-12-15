package com.plata.ledger.dto;

import com.plata.common.money.Currency;
import com.plata.ledger.entity.LedgerEntry;
import com.plata.ledger.enums.EntryDirection;
import com.plata.ledger.enums.TransactionType;
import java.time.Instant;
import java.util.UUID;

/**
 * One line of an account's history, as that account saw it.
 *
 * <p>The same transfer produces two of these — a {@code DEBIT} for the sender and a
 * {@code CREDIT} for the receiver — because "what happened" differs depending on which account
 * is being looked at. {@code direction} is therefore always relative to the account whose
 * history was requested.
 *
 * <p>Amounts are minor units, consistent with every other money field the API returns.
 */
public record TransactionHistoryItemDto(
        UUID transactionId,
        UUID entryId,
        TransactionType type,
        EntryDirection direction,
        long amount,
        Currency currency,

        /**
         * The other account involved, or {@code null} when the other side was a SYSTEM account.
         * A deposit's counterparty is the platform itself, which is not a thing the customer has
         * any business seeing the id of.
         */
        UUID counterpartyAccountId,

        String reference,
        Instant createdAt
) {

    public static TransactionHistoryItemDto of(LedgerEntry entry, UUID counterpartyAccountId) {
        return new TransactionHistoryItemDto(
                entry.getTransaction().getId(),
                entry.getId(),
                entry.getTransaction().getType(),
                entry.getDirection(),
                entry.getAmount(),
                entry.getCurrency(),
                counterpartyAccountId,
                entry.getTransaction().getReference(),
                entry.getCreatedAt());
    }
}
