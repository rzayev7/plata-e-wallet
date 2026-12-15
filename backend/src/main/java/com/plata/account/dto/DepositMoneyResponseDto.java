package com.plata.account.dto;

import com.plata.common.money.Currency;
import com.plata.ledger.dto.PostedTransactionDto;
import java.util.UUID;

/**
 * @param transactionId the ledger transaction the deposit produced, so the client can find the
 *                      movement in the account's history without searching for it
 * @param balance       the account's balance after the deposit, in minor units
 */
public record DepositMoneyResponseDto(
        UUID accountId,
        UUID transactionId,
        Long balance,
        Currency currency
) {

    public static DepositMoneyResponseDto of(UUID accountId, PostedTransactionDto posted, long balance) {
        return new DepositMoneyResponseDto(accountId, posted.transactionId(), balance, posted.currency());
    }
}
