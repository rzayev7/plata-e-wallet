package com.plata.ledger.entity;

import com.plata.common.money.Currency;
import com.plata.ledger.enums.EntryDirection;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One side of a money movement: an amount applied to one account in one direction.
 *
 * <p>An entry is immutable once written. There are no setters and no update path, by design — a
 * ledger that can be edited is not an audit trail. A mistake is corrected by writing a further
 * transaction that offsets it, which is what a real ledger does and what leaves the mistake
 * visible afterwards.
 */
@Entity
@Getter
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue
    private UUID id;

    /**
     * The transaction this entry belongs to.
     *
     * <p>Lazy because history is read entry-first: listing an account's activity already knows
     * which transactions it wants and fetches them in one query, so an eager association here
     * would turn one page of history into one query per row.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private LedgerTransaction transaction;

    /**
     * The account this entry moves money for.
     *
     * <p>Held as a bare id rather than an association to {@code account.entity.Account}: ADR-0004
     * rule 3 forbids one module reaching into another's entities, and the ledger has no business
     * being able to navigate to an account aggregate and change it.
     */
    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 6)
    private EntryDirection direction;

    /** Minor units, always positive. {@link #direction} carries the sign. */
    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private Currency currency;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
        // for JPA
    }

    static LedgerEntry of(UUID accountId, EntryDirection direction, long amount, Currency currency) {
        if (accountId == null) {
            throw new IllegalArgumentException("A ledger entry must name an account");
        }
        if (direction == null) {
            throw new IllegalArgumentException("A ledger entry must have a direction");
        }
        if (currency == null) {
            throw new IllegalArgumentException("A ledger entry must have a currency");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("A ledger entry amount must be greater than zero");
        }

        LedgerEntry entry = new LedgerEntry();
        entry.accountId = accountId;
        entry.direction = direction;
        entry.amount = amount;
        entry.currency = currency;
        return entry;
    }

    void attachTo(LedgerTransaction transaction) {
        this.transaction = transaction;
    }

    /** The amount this entry contributes to its account's balance, signed by direction. */
    public long signedAmount() {
        return direction.signum() * amount;
    }
}
