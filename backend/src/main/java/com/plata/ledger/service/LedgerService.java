package com.plata.ledger.service;

import com.plata.common.money.Currency;
import com.plata.ledger.dto.PostedTransactionDto;
import com.plata.ledger.dto.TransactionHistoryItemDto;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The only way into the ledger from outside the module (ADR-0004 rule 3).
 *
 * <p>Note what is absent: there is no "set balance", no "adjust", no way to write a single entry.
 * Money moves only through the three named movements below, each of which produces a balanced
 * transaction. That is the point of putting a ledger here at all.
 *
 * <p>This module does not know what an account is. Callers pass account ids, and pass the SYSTEM
 * counterparty explicitly for deposits and withdrawals, because deciding which account is the
 * platform's own is the account module's job.
 */
public interface LedgerService {

    /**
     * The account's current balance in minor units, derived from its entries.
     *
     * <p>Can legitimately be negative for a SYSTEM account: it is the counterparty to every
     * deposit, so it holds the mirror image of all the money on the platform.
     */
    long balanceOf(UUID accountId);

    /**
     * Balances for several accounts in one query. Accounts with no entries are absent from the
     * map rather than present with a zero, so the caller decides how to read "never used".
     */
    Map<UUID, Long> balancesOf(Collection<UUID> accountIds);

    /** Whether anything has ever been written against this account. */
    boolean hasEntries(UUID accountId);

    /** Records money entering the platform. */
    PostedTransactionDto recordDeposit(
            UUID accountId, UUID systemAccountId, long amount, Currency currency, String reference);

    /** Records money leaving the platform. */
    PostedTransactionDto recordWithdrawal(
            UUID accountId, UUID systemAccountId, long amount, Currency currency, String reference);

    /** Records money moving between two accounts on the platform. */
    PostedTransactionDto recordTransfer(
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amount,
            Currency currency,
            String reference);

    /**
     * One page of the account's history, newest first, with each line expressed from that
     * account's point of view.
     */
    Page<TransactionHistoryItemDto> history(UUID accountId, Pageable pageable);
}
