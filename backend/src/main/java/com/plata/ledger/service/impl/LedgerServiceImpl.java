package com.plata.ledger.service.impl;

import com.plata.common.money.Currency;
import com.plata.ledger.dto.PostedTransactionDto;
import com.plata.ledger.dto.TransactionHistoryItemDto;
import com.plata.ledger.entity.LedgerEntry;
import com.plata.ledger.entity.LedgerTransaction;
import com.plata.ledger.enums.TransactionType;
import com.plata.ledger.repository.LedgerEntryRepository;
import com.plata.ledger.repository.LedgerTransactionRepository;
import com.plata.ledger.service.LedgerService;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LedgerServiceImpl implements LedgerService {

    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;

    // ------------------------------------------------------------------ reads

    @Override
    @Transactional(readOnly = true)
    public long balanceOf(UUID accountId) {
        Long sum = entryRepository.sumSignedAmountByAccountId(accountId);
        // Null means the account has no entries at all, which is a zero balance.
        return sum == null ? 0L : sum;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Long> balancesOf(Collection<UUID> accountIds) {
        return entryRepository.balancesOf(accountIds);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasEntries(UUID accountId) {
        return entryRepository.existsByAccountId(accountId);
    }

    // ----------------------------------------------------------------- writes

    /**
     * {@code MANDATORY} on all three writes, so that posting to the ledger outside a transaction
     * fails immediately and loudly. A deposit is two entries plus a balance check in the caller;
     * if those were allowed to commit independently the ledger could be left holding one half of
     * a movement, which is the exact failure a ledger is supposed to make impossible.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedTransactionDto recordDeposit(
            UUID accountId, UUID systemAccountId, long amount, Currency currency, String reference) {
        return save(LedgerTransaction.deposit(accountId, systemAccountId, amount, currency, reference));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedTransactionDto recordWithdrawal(
            UUID accountId, UUID systemAccountId, long amount, Currency currency, String reference) {
        return save(LedgerTransaction.withdrawal(accountId, systemAccountId, amount, currency, reference));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedTransactionDto recordTransfer(
            UUID sourceAccountId,
            UUID destinationAccountId,
            long amount,
            Currency currency,
            String reference) {
        return save(LedgerTransaction.transfer(
                sourceAccountId, destinationAccountId, amount, currency, reference));
    }

    private PostedTransactionDto save(LedgerTransaction transaction) {
        // Flushed rather than merely saved, because the caller's next move is almost always to
        // read the balance these entries just changed. Automatic flush-before-query would
        // normally cover that, but relying on it makes the correctness of a money figure depend
        // on Hibernate's flush mode rather than on anything visible here.
        return PostedTransactionDto.of(transactionRepository.saveAndFlush(transaction));
    }

    // ---------------------------------------------------------------- history

    @Override
    @Transactional(readOnly = true)
    public Page<TransactionHistoryItemDto> history(UUID accountId, Pageable pageable) {
        Page<LedgerEntry> entries = entryRepository.findPageByAccountId(accountId, pageable);
        Map<UUID, UUID> counterparties = counterpartiesFor(entries.getContent(), accountId);

        return entries.map(entry ->
                TransactionHistoryItemDto.of(
                        entry, counterparties.get(entry.getTransaction().getId())));
    }

    /**
     * Resolves the other account for each transfer on the page.
     *
     * <p>Only transfers get one. A deposit or a withdrawal is balanced against the SYSTEM account
     * for the currency, and the platform's own account is not something a customer should be shown
     * the id of — so those lines carry no counterparty rather than this module having to ask the
     * account module which ids are system accounts.
     *
     * <p>One query for the whole page, not one per row.
     */
    private Map<UUID, UUID> counterpartiesFor(List<LedgerEntry> entries, UUID accountId) {
        Set<UUID> transferIds = entries.stream()
                .map(LedgerEntry::getTransaction)
                .filter(transaction -> transaction.getType() == TransactionType.TRANSFER)
                .map(LedgerTransaction::getId)
                .collect(Collectors.toSet());

        if (transferIds.isEmpty()) {
            return Map.of();
        }

        Map<UUID, UUID> counterparties = new HashMap<>();
        for (LedgerEntry entry : entryRepository.findAllByTransactionIds(transferIds)) {
            if (!entry.getAccountId().equals(accountId)) {
                counterparties.put(entry.getTransaction().getId(), entry.getAccountId());
            }
        }
        return counterparties;
    }
}
