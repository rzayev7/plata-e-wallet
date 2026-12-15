package com.plata.account.service.impl;

import com.plata.account.dto.AccountResponseDto;
import com.plata.account.dto.CreateAccountRequestDto;
import com.plata.account.dto.DepositMoneyRequestDto;
import com.plata.account.dto.DepositMoneyResponseDto;
import com.plata.account.dto.RenameAccountRequestDto;
import com.plata.account.dto.TransferMoneyRequestDto;
import com.plata.account.dto.TransferMoneyResponseDto;
import com.plata.account.dto.WithdrawMoneyRequestDto;
import com.plata.account.dto.WithdrawMoneyResponseDto;
import com.plata.account.entity.Account;
import com.plata.account.enums.AccountType;
import com.plata.account.exception.AccountNotFoundException;
import com.plata.account.exception.NotSameCurrencyException;
import com.plata.account.exception.SameAccountTransferException;
import com.plata.account.exception.SystemAccountMissingException;
import com.plata.account.repository.AccountRepository;
import com.plata.account.service.AccountService;
import com.plata.common.idempotency.IdempotencyService;
import com.plata.common.money.Currency;
import com.plata.ledger.dto.PostedTransactionDto;
import com.plata.ledger.dto.TransactionHistoryItemDto;
import com.plata.ledger.service.LedgerService;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account operations, and the only place that decides whether money is allowed to move.
 *
 * <p>Every movement follows the same four steps, in this order:
 *
 * <ol>
 *   <li>lock the account rows involved, so no concurrent movement can interleave;
 *   <li>read the balances the ledger reports;
 *   <li>ask the {@link Account} whether its rules permit the movement;
 *   <li>record it in the ledger.
 * </ol>
 *
 * <p>Steps 1 and 2 are inseparable now that the balance is derived. The lock is what makes the
 * check in step 3 mean anything by the time step 4 runs — see
 * {@link AccountRepository#findByIdForUpdate}.
 *
 * <p>The ledger is reached only through {@link LedgerService}, never through its repositories or
 * entities (ADR-0004 rule 3). This class supplies the SYSTEM counterparty for deposits and
 * withdrawals, because which account is the platform's own is an account-module fact.
 */
@Service
@RequiredArgsConstructor
public class AccountServiceImpl implements AccountService {

    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;
    private final IdempotencyService idempotencyService;

    // ----------------------------------------------------------------- basics

    @Override
    @Transactional
    public AccountResponseDto createAccount(UUID customerId, CreateAccountRequestDto accountDto) {
        Account account = accountRepository.save(
                Account.openFor(customerId, accountDto.currency(), accountDto.name()));
        // A brand new account has no entries, so its balance is zero without asking the ledger.
        return AccountResponseDto.from(account, 0L);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountResponseDto> listAccounts(UUID customerId) {
        List<Account> accounts = accountRepository.findAllByOwnerId(customerId);

        // One query for every balance rather than one per account: a customer with three accounts
        // should not cost four round trips.
        Map<UUID, Long> balances = ledgerService.balancesOf(
                accounts.stream().map(Account::getId).toList());

        return accounts.stream()
                .map(account -> AccountResponseDto.from(
                        account, balances.getOrDefault(account.getId(), 0L)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public AccountResponseDto getAccount(UUID customerId, UUID accountId) {
        Account account = ownedAccount(customerId, accountId);
        return AccountResponseDto.from(account, ledgerService.balanceOf(accountId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<TransactionHistoryItemDto> listTransactions(
            UUID customerId, UUID accountId, Pageable pageable) {
        // Ownership is checked before the history is read, so that a stranger's account id
        // returns 404 rather than an empty page — an empty page would confirm the id exists.
        ownedAccount(customerId, accountId);
        return ledgerService.history(accountId, pageable);
    }

    // ------------------------------------------------------------------ money

    @Override
    @Transactional
    public DepositMoneyResponseDto depositMoney(
            UUID customerId, UUID accountId, DepositMoneyRequestDto request, String idempotencyKey) {

        return idempotencyService.execute(
                customerId, idempotencyKey, "deposit", request, DepositMoneyResponseDto.class,
                () -> {
                    Account account = lockedOwnedAccount(customerId, accountId);
                    account.assertCanReceive();

                    PostedTransactionDto posted = ledgerService.recordDeposit(
                            accountId,
                            systemAccountIdFor(account.getCurrency()),
                            request.amount(),
                            account.getCurrency(),
                            request.reference());

                    return DepositMoneyResponseDto.of(
                            accountId, posted, ledgerService.balanceOf(accountId));
                });
    }

    @Override
    @Transactional
    public WithdrawMoneyResponseDto withdrawMoney(
            UUID customerId, UUID accountId, WithdrawMoneyRequestDto request, String idempotencyKey) {

        return idempotencyService.execute(
                customerId, idempotencyKey, "withdraw", request, WithdrawMoneyResponseDto.class,
                () -> {
                    Account account = lockedOwnedAccount(customerId, accountId);
                    account.assertCanSend(ledgerService.balanceOf(accountId), request.amount());

                    PostedTransactionDto posted = ledgerService.recordWithdrawal(
                            accountId,
                            systemAccountIdFor(account.getCurrency()),
                            request.amount(),
                            account.getCurrency(),
                            request.reference());

                    return WithdrawMoneyResponseDto.of(
                            accountId, posted, ledgerService.balanceOf(accountId));
                });
    }

    @Override
    @Transactional
    public TransferMoneyResponseDto transferMoney(
            UUID customerId, UUID sourceAccountId, TransferMoneyRequestDto request, String idempotencyKey) {

        return idempotencyService.execute(
                customerId, idempotencyKey, "transfer", request, TransferMoneyResponseDto.class,
                () -> doTransfer(customerId, sourceAccountId, request));
    }

    private TransferMoneyResponseDto doTransfer(
            UUID customerId, UUID sourceAccountId, TransferMoneyRequestDto request) {

        UUID destinationAccountId = request.destinationAccountId();
        if (sourceAccountId.equals(destinationAccountId)) {
            // Checked before any lock is taken: locking the same row twice would otherwise be the
            // first thing that happened, and the error would be about locking rather than about
            // the request.
            throw new SameAccountTransferException(sourceAccountId);
        }

        Locked locked = lockBoth(sourceAccountId, destinationAccountId);
        Account source = locked.source();
        Account destination = locked.destination();

        if (!source.isOwnedBy(customerId)) {
            throw new AccountNotFoundException(sourceAccountId);
        }
        if (destination.getType() != AccountType.CUSTOMER) {
            // The platform's own accounts are not a destination a customer may name. Reported as
            // not found rather than forbidden: their ids are not public knowledge.
            throw new AccountNotFoundException(destinationAccountId);
        }
        if (source.getCurrency() != destination.getCurrency()) {
            throw new NotSameCurrencyException();
        }

        source.assertCanSend(ledgerService.balanceOf(sourceAccountId), request.amount());
        destination.assertCanReceive();

        PostedTransactionDto posted = ledgerService.recordTransfer(
                sourceAccountId,
                destinationAccountId,
                request.amount(),
                source.getCurrency(),
                request.reference());

        return TransferMoneyResponseDto.of(
                posted,
                sourceAccountId,
                destinationAccountId,
                ledgerService.balanceOf(sourceAccountId),
                ledgerService.balanceOf(destinationAccountId));
    }

    /**
     * Locks both sides of a transfer, always in ascending id order.
     *
     * <p>The order is the point. Two simultaneous transfers in opposite directions between the
     * same pair of accounts would each hold the lock the other wants and deadlock; taking the
     * locks in the same sequence regardless of which account is sending makes that impossible,
     * and one of the two simply waits.
     */
    private Locked lockBoth(UUID sourceAccountId, UUID destinationAccountId) {
        List<UUID> ordered = java.util.stream.Stream.of(sourceAccountId, destinationAccountId)
                .sorted(Comparator.naturalOrder())
                .toList();

        Account first = lockedAccount(ordered.get(0));
        Account second = lockedAccount(ordered.get(1));

        return first.getId().equals(sourceAccountId)
                ? new Locked(first, second)
                : new Locked(second, first);
    }

    private record Locked(Account source, Account destination) {
    }

    // --------------------------------------------------------------- lifecycle

    @Override
    @Transactional
    public AccountResponseDto freezeAccount(UUID customerId, UUID accountId) {
        Account account = ownedAccount(customerId, accountId);
        account.freeze();
        return AccountResponseDto.from(account, ledgerService.balanceOf(accountId));
    }

    @Override
    @Transactional
    public AccountResponseDto unfreezeAccount(UUID customerId, UUID accountId) {
        Account account = ownedAccount(customerId, accountId);
        account.unfreeze();
        return AccountResponseDto.from(account, ledgerService.balanceOf(accountId));
    }

    @Override
    @Transactional
    public AccountResponseDto closeAccount(UUID customerId, UUID accountId) {
        // Locked rather than merely loaded: closing is only legal at a zero balance, so a
        // concurrent deposit landing between the balance check and the status write would leave
        // money in a closed account.
        Account account = lockedOwnedAccount(customerId, accountId);
        long balance = ledgerService.balanceOf(accountId);
        account.close(balance);
        return AccountResponseDto.from(account, balance);
    }

    @Override
    @Transactional
    public AccountResponseDto renameAccount(
            UUID customerId, UUID accountId, RenameAccountRequestDto request) {
        Account account = ownedAccount(customerId, accountId);
        account.rename(request.name());
        return AccountResponseDto.from(account, ledgerService.balanceOf(accountId));
    }

    // ----------------------------------------------------------------- lookup

    private Account ownedAccount(UUID customerId, UUID accountId) {
        return requireOwnership(
                accountRepository.findById(accountId)
                        .orElseThrow(() -> new AccountNotFoundException(accountId)),
                customerId,
                accountId);
    }

    private Account lockedOwnedAccount(UUID customerId, UUID accountId) {
        return requireOwnership(lockedAccount(accountId), customerId, accountId);
    }

    private Account lockedAccount(UUID accountId) {
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    /**
     * Somebody else's account is reported as missing, not as forbidden (ADR-0006). A 403 here
     * would let anyone probe which account ids exist.
     */
    private Account requireOwnership(Account account, UUID customerId, UUID accountId) {
        if (!account.isOwnedBy(customerId)) {
            throw new AccountNotFoundException(accountId);
        }
        return account;
    }

    private UUID systemAccountIdFor(Currency currency) {
        return accountRepository.findByTypeAndCurrency(AccountType.SYSTEM, currency)
                .map(Account::getId)
                .orElseThrow(() -> new SystemAccountMissingException(currency));
    }
}
