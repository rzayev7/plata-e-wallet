package com.plata.ledger.entity;

import com.plata.common.money.Currency;
import com.plata.ledger.enums.EntryDirection;
import com.plata.ledger.enums.TransactionType;
import com.plata.ledger.exception.UnbalancedTransactionException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;

/**
 * A balanced set of ledger entries — the unit in which money is allowed to move.
 *
 * <p>The invariant this class exists to hold is that the signed amounts of its entries sum to
 * zero. Money is never created or destroyed by a transaction; it only changes which account
 * holds it. ADR-0004's review note anticipated that the ledger would be the module whose rules
 * outgrow a service class, and this is that rule: it lives here, in the aggregate, where it
 * cannot be forgotten by a caller.
 *
 * <p>The factory methods below are the only ways to build one, and each produces an already
 * balanced transaction. {@link #balanced} is the guard for anything they miss.
 */
@Entity
@Getter
@Table(name = "ledger_transactions")
public class LedgerTransaction {

    @Id
    @GeneratedValue
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private Currency currency;

    /** The headline amount, in minor units: what a statement line would show. */
    @Column(nullable = false)
    private long amount;

    /** Optional free text from the caller: "Rent", "Coffee". Never interpreted. */
    @Column(length = 140)
    private String reference;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Cascaded because the entries have no life of their own: a transaction without its entries
     * is meaningless, and an entry without its transaction is unbalanced by definition. Orphan
     * removal is deliberately absent — entries are never removed.
     */
    @OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, orphanRemoval = false)
    private List<LedgerEntry> entries = new ArrayList<>();

    protected LedgerTransaction() {
        // for JPA
    }

    /**
     * Money entering the platform. The customer gains it; the system account is the source.
     *
     * @param systemAccountId the SYSTEM account for this currency
     */
    public static LedgerTransaction deposit(
            UUID accountId, UUID systemAccountId, long amount, Currency currency, String reference) {
        return twoSided(
                TransactionType.DEPOSIT, accountId, EntryDirection.CREDIT,
                systemAccountId, amount, currency, reference);
    }

    /**
     * Money leaving the platform. The customer loses it; the system account absorbs it.
     *
     * @param systemAccountId the SYSTEM account for this currency
     */
    public static LedgerTransaction withdrawal(
            UUID accountId, UUID systemAccountId, long amount, Currency currency, String reference) {
        return twoSided(
                TransactionType.WITHDRAWAL, accountId, EntryDirection.DEBIT,
                systemAccountId, amount, currency, reference);
    }

    /** Money moving between two accounts held on the platform. */
    public static LedgerTransaction transfer(
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amount,
            Currency currency,
            String reference) {
        return twoSided(
                TransactionType.TRANSFER, sourceAccountId, EntryDirection.DEBIT,
                destinationAccountId, amount, currency, reference);
    }

    /**
     * Builds a transaction with one entry on the named account and the mirror entry on its
     * counterparty, which is what every movement in the platform currently is.
     */
    private static LedgerTransaction twoSided(
            TransactionType type,
            UUID accountId,
            EntryDirection direction,
            UUID counterpartyAccountId,
            long amount,
            Currency currency,
            String reference) {

        if (type == null) {
            throw new IllegalArgumentException("A ledger transaction must have a type");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("A ledger transaction amount must be greater than zero");
        }
        if (accountId == null || counterpartyAccountId == null) {
            throw new IllegalArgumentException("A ledger transaction must name both accounts");
        }
        if (accountId.equals(counterpartyAccountId)) {
            // Would balance perfectly and move nothing, so it would pass every later check while
            // being meaningless. Rejected here rather than being allowed to pollute history.
            throw new IllegalArgumentException("A ledger transaction cannot name one account twice");
        }

        LedgerTransaction transaction = new LedgerTransaction();
        transaction.type = type;
        transaction.currency = currency;
        transaction.amount = amount;
        transaction.reference = normalizeReference(reference);

        transaction.add(LedgerEntry.of(accountId, direction, amount, currency));
        transaction.add(LedgerEntry.of(counterpartyAccountId, direction.opposite(), amount, currency));

        transaction.requireBalanced();
        return transaction;
    }

    private void add(LedgerEntry entry) {
        entry.attachTo(this);
        entries.add(entry);
    }

    private static String normalizeReference(String reference) {
        if (reference == null) {
            return null;
        }
        String trimmed = reference.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Whether the signed amounts of the entries sum to zero. */
    public boolean balanced() {
        return entries.stream().mapToLong(LedgerEntry::signedAmount).sum() == 0;
    }

    private void requireBalanced() {
        if (entries.size() < 2) {
            throw new UnbalancedTransactionException(
                    "A ledger transaction needs at least two entries, got " + entries.size());
        }
        if (!balanced()) {
            throw new UnbalancedTransactionException(
                    "Ledger entries do not sum to zero for a " + type + " of " + amount + " " + currency);
        }
    }

    public List<LedgerEntry> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    /** The entry written against the given account, if this transaction touched it. */
    public LedgerEntry entryFor(UUID accountId) {
        return entries.stream()
                .filter(entry -> entry.getAccountId().equals(accountId))
                .findFirst()
                .orElse(null);
    }

    /** The account on the other side of the movement from the given one. */
    public UUID counterpartyOf(UUID accountId) {
        return entries.stream()
                .map(LedgerEntry::getAccountId)
                .filter(id -> !id.equals(accountId))
                .findFirst()
                .orElse(null);
    }
}
