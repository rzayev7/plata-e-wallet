package com.plata.account.controller;

import com.plata.account.dto.AccountResponseDto;
import com.plata.account.dto.CreateAccountRequestDto;
import com.plata.account.dto.DepositMoneyRequestDto;
import com.plata.account.dto.DepositMoneyResponseDto;
import com.plata.account.dto.RenameAccountRequestDto;
import com.plata.account.dto.TransferMoneyRequestDto;
import com.plata.account.dto.TransferMoneyResponseDto;
import com.plata.account.dto.WithdrawMoneyRequestDto;
import com.plata.account.dto.WithdrawMoneyResponseDto;
import com.plata.account.service.AccountService;
import com.plata.common.web.PageResponse;
import com.plata.ledger.dto.TransactionHistoryItemDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

/**
 * The customer-facing account API.
 *
 * <p>Ownership is not checked here. The service resolves every account against the authenticated
 * customer, per ADR-0006: a controller that filtered by owner would have to be trusted to do it
 * on every endpoint, and the one that forgot would be the bug.
 */
@RestController
@RequestMapping("/accounts")
@RequiredArgsConstructor
@Validated
@Tag(name = "Accounts", description = "Account management, money movements and history")
public class AccountController {

    /** Keeps one oversized request from pulling a customer's entire history into memory. */
    private static final int MAX_PAGE_SIZE = 100;

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private static final String IDEMPOTENCY_DESCRIPTION = """
            Optional. A unique value per logical operation — a UUID is ideal. Retrying with the \
            same key returns the first attempt's response and moves no money, which makes a \
            timed-out request safe to send again. Reusing a key for a different payload is \
            rejected with 409.""";

    private final AccountService accountService;

    // ----------------------------------------------------------------- basics

    @Operation(
            summary = "Open a new account",
            description = "Opens an account for the authenticated customer in the given currency. "
                    + "One account per currency per customer."
    )
    @PostMapping("/create")
    public AccountResponseDto createAccount(
            @AuthenticationPrincipal UUID customerId,
            @RequestBody @Valid CreateAccountRequestDto request) {
        return accountService.createAccount(customerId, request);
    }

    @Operation(summary = "List accounts", description = "Every account belonging to the caller.")
    @GetMapping
    public List<AccountResponseDto> listAccounts(@AuthenticationPrincipal UUID customerId) {
        return accountService.listAccounts(customerId);
    }

    @Operation(summary = "Get one account", description = "The caller's account by id.")
    @GetMapping("/{accountId}")
    public AccountResponseDto getAccount(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId) {
        return accountService.getAccount(customerId, accountId);
    }

    @Operation(
            summary = "List account transactions",
            description = "Deposits, withdrawals and transfers for one account, newest first. "
                    + "`direction` is relative to this account: CREDIT increased its balance, "
                    + "DEBIT reduced it. Deposits and withdrawals carry no counterparty, because "
                    + "the other side is the platform's own account."
    )
    @GetMapping("/{accountId}/transactions")
    public PageResponse<TransactionHistoryItemDto> listTransactions(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return PageResponse.of(
                accountService.listTransactions(customerId, accountId, PageRequest.of(page, size)));
    }

    // ------------------------------------------------------------------ money

    @Operation(
            summary = "Deposit money",
            description = "Credits the account and debits the platform's account for the currency."
    )
    @PostMapping("/{accountId}/deposit")
    public DepositMoneyResponseDto depositMoney(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId,
            @RequestBody @Valid DepositMoneyRequestDto request,
            @Parameter(description = IDEMPOTENCY_DESCRIPTION)
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        return accountService.depositMoney(customerId, accountId, request, idempotencyKey);
    }

    @Operation(
            summary = "Withdraw money",
            description = "Debits the account, if it is active and holds enough."
    )
    @PostMapping("/{accountId}/withdraw")
    public WithdrawMoneyResponseDto withdrawMoney(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId,
            @RequestBody @Valid WithdrawMoneyRequestDto request,
            @Parameter(description = IDEMPOTENCY_DESCRIPTION)
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        return accountService.withdrawMoney(customerId, accountId, request, idempotencyKey);
    }

    @Operation(
            summary = "Transfer money",
            description = "Moves money to another customer account of the same currency."
    )
    @PostMapping("/{sourceAccountId}/transfer")
    public TransferMoneyResponseDto transferMoney(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID sourceAccountId,
            @RequestBody @Valid TransferMoneyRequestDto request,
            @Parameter(description = IDEMPOTENCY_DESCRIPTION)
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        return accountService.transferMoney(customerId, sourceAccountId, request, idempotencyKey);
    }

    // -------------------------------------------------------------- lifecycle

    @Operation(
            summary = "Freeze an account",
            description = "A frozen account can still receive money but cannot send any."
    )
    @PostMapping("/{accountId}/freeze")
    public AccountResponseDto freezeAccount(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId) {
        return accountService.freezeAccount(customerId, accountId);
    }

    @Operation(summary = "Unfreeze an account", description = "Returns a frozen account to active.")
    @PostMapping("/{accountId}/unfreeze")
    public AccountResponseDto unfreezeAccount(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId) {
        return accountService.unfreezeAccount(customerId, accountId);
    }

    @Operation(
            summary = "Close an account",
            description = "Permanent. Only an account with a zero balance can be closed, and a "
                    + "closed account cannot be reopened. Its history stays readable."
    )
    @PostMapping("/{accountId}/close")
    public AccountResponseDto closeAccount(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId) {
        return accountService.closeAccount(customerId, accountId);
    }

    @Operation(summary = "Rename an account", description = "Changes the display name only.")
    @PostMapping("/{accountId}/rename")
    public AccountResponseDto renameAccount(
            @AuthenticationPrincipal UUID customerId,
            @PathVariable UUID accountId,
            @RequestBody @Valid RenameAccountRequestDto request) {
        return accountService.renameAccount(customerId, accountId, request);
    }
}
