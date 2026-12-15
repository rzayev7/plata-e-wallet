package com.plata.account.service;

import com.plata.account.dto.AccountResponseDto;
import com.plata.account.dto.CreateAccountRequestDto;
import com.plata.account.dto.DepositMoneyRequestDto;
import com.plata.account.dto.DepositMoneyResponseDto;
import com.plata.account.dto.RenameAccountRequestDto;
import com.plata.account.dto.TransferMoneyRequestDto;
import com.plata.account.dto.TransferMoneyResponseDto;
import com.plata.account.dto.WithdrawMoneyRequestDto;
import com.plata.account.dto.WithdrawMoneyResponseDto;
import com.plata.ledger.dto.TransactionHistoryItemDto;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Every operation takes the calling customer's id and verifies ownership itself. An account that
 * belongs to somebody else is reported as not found rather than forbidden, per ADR-0006: a 403
 * would confirm that the id exists.
 *
 * <p>The three money movements take an optional {@code idempotencyKey}. A client that passes one
 * may retry the call safely; a client that passes {@code null} gets no such guarantee.
 */
public interface AccountService {

    AccountResponseDto createAccount(UUID customerId, CreateAccountRequestDto accountDto);

    List<AccountResponseDto> listAccounts(UUID customerId);

    AccountResponseDto getAccount(UUID customerId, UUID accountId);

    DepositMoneyResponseDto depositMoney(
            UUID customerId, UUID accountId, DepositMoneyRequestDto request, String idempotencyKey);

    WithdrawMoneyResponseDto withdrawMoney(
            UUID customerId, UUID accountId, WithdrawMoneyRequestDto request, String idempotencyKey);

    TransferMoneyResponseDto transferMoney(
            UUID customerId, UUID sourceAccountId, TransferMoneyRequestDto request, String idempotencyKey);

    /** The account's movements, newest first, as that account saw them. */
    Page<TransactionHistoryItemDto> listTransactions(UUID customerId, UUID accountId, Pageable pageable);

    AccountResponseDto freezeAccount(UUID customerId, UUID accountId);

    AccountResponseDto unfreezeAccount(UUID customerId, UUID accountId);

    AccountResponseDto closeAccount(UUID customerId, UUID accountId);

    AccountResponseDto renameAccount(UUID customerId, UUID accountId, RenameAccountRequestDto request);
}
