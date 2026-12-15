package com.plata.account.dto;

import com.plata.common.money.Currency;
import com.plata.ledger.dto.PostedTransactionDto;
import java.util.UUID;

/**
 * @param transactionId the ledger transaction the withdrawal produced
 * @param balance       the account's balance after the withdrawal, in minor units
 */
public record WithdrawMoneyResponseDto(
        UUID accountId,
        UUID transactionId,
        Long balance,
        Currency currency
) {

    public static WithdrawMoneyResponseDto of(UUID accountId, PostedTransactionDto posted, long balance) {
        return new WithdrawMoneyResponseDto(accountId, posted.transactionId(), balance, posted.currency());
    }
}
