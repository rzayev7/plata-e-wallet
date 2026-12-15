package com.plata.account.entity;

import com.plata.account.enums.AccountStatus;
import com.plata.account.enums.AccountType;
import com.plata.account.exception.AccountCannotReceiveException;
import com.plata.account.exception.AccountCannotSendException;
import com.plata.account.exception.AccountNotEmptyException;
import com.plata.account.exception.InsufficientFundsException;
import com.plata.account.exception.InvalidAccountStatusTransitionException;
import com.plata.common.money.Currency;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;
import lombok.Getter;

/**
 * An account a customer holds in one currency, or the platform's own account in that currency.
 *
 * <p><b>The balance is not here.</b> It was, until migration V11; it is now the sum of the
 * account's ledger entries. That is why the guard methods below take an amount and a balance
 * rather than reading one: the rules about whether money may move are the account's to enforce,
 * but the number they are enforced against belongs to the ledger. The alternative — giving this
 * entity a repository — would put a query behind a getter and quietly reintroduce the drift the
 * ledger exists to prevent.
 *
 * <p>Per ADR-0004 rule 2 there are no public setters: state changes go through the named methods
 * below, each of which states the rule it enforces.
 */
@Entity
@Getter
@Table(name = "accounts")
public class Account {

    /** The longest name a customer may give an account. Mirrors the column in migration V13. */
    public static final int MAX_NAME_LENGTH = 60;

    @Id
    @GeneratedValue
    private UUID id;

    /** Null for a SYSTEM account: the platform's own account belongs to nobody. */
    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private AccountType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Currency currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;

    @Version
    private Long version;

    protected Account() {
        // for JPA
    }

    public static Account openFor(UUID ownerId, Currency currency, String name) {
        if (ownerId == null) {
            throw new IllegalArgumentException("A customer account must have an owner");
        }
        if (currency == null) {
            throw new IllegalArgumentException("An account must have a currency");
        }

        Account account = new Account();
        account.ownerId = ownerId;
        account.type = AccountType.CUSTOMER;
        account.currency = currency;
        account.status = AccountStatus.ACTIVE;
        account.name = normalizeName(name, currency);
        return account;
    }

    // ------------------------------------------------------------------ rules

    /**
     * Checks that money may be paid in. Does not change anything — the movement itself is the
     * ledger's to record.
     */
    public void assertCanReceive() {
        if (!status.canReceive()) {
            throw new AccountCannotReceiveException(id, status);
        }
    }

    /**
     * Checks that {@code amount} may be paid out, given the balance the ledger reports.
     *
     * <p>A SYSTEM account is exempt from the funds check: as the counterparty to every deposit
     * its balance is the negative of all the money on the platform, and treating that as an
     * overdraft would block every withdrawal on the system.
     */
    public void assertCanSend(long balance, long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }
        if (!status.canSend()) {
            throw new AccountCannotSendException(id, status);
        }
        if (type != AccountType.SYSTEM && balance < amount) {
            throw new InsufficientFundsException(id, balance, amount);
        }
    }

    // -------------------------------------------------------------- lifecycle

    /** Suspends the account: it may still receive money, but may not send any. */
    public void freeze() {
        requireNotClosed(AccountStatus.FROZEN);
        this.status = AccountStatus.FROZEN;
    }

    /** Lifts a freeze. */
    public void unfreeze() {
        requireNotClosed(AccountStatus.ACTIVE);
        this.status = AccountStatus.ACTIVE;
    }

    /**
     * Closes the account for good.
     *
     * <p>Only an empty account may be closed. Closing one that still holds money would strand it:
     * a CLOSED account can neither send nor receive, so there would be no way to get it out
     * again. The customer is told to empty it first.
     */
    public void close(long balance) {
        requireNotClosed(AccountStatus.CLOSED);
        if (balance != 0) {
            throw new AccountNotEmptyException(id, balance);
        }
        this.status = AccountStatus.CLOSED;
    }

    public void rename(String newName) {
        if (status == AccountStatus.CLOSED) {
            throw new InvalidAccountStatusTransitionException(
                    id, status, status, "a closed account cannot be renamed");
        }
        this.name = normalizeName(newName, currency);
    }

    /**
     * CLOSED is terminal. Reopening is not a thing the platform does: the account's history stays
     * readable, and a customer who wants to transact again opens a new account.
     */
    private void requireNotClosed(AccountStatus target) {
        if (status == AccountStatus.CLOSED) {
            throw new InvalidAccountStatusTransitionException(
                    id, status, target, "a closed account cannot be reopened");
        }
    }

    public boolean isOwnedBy(UUID customerId) {
        return ownerId != null && ownerId.equals(customerId);
    }

    private static String normalizeName(String name, Currency currency) {
        if (name == null || name.isBlank()) {
            // The UI was already labelling accounts by currency, so an unnamed account keeps
            // doing what it did rather than showing an empty heading.
            return currency.name() + " account";
        }
        String trimmed = name.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Account name must be at most " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }
}
