package com.plata.account.dto;

import com.plata.ledger.dto.PostedTransactionDto;
import java.util.UUID;

/** Balances are the post-transfer figures for both accounts, in minor units. */
public record TransferMoneyResponseDto(
        UUID transactionId,
        Long amount,
        UUID sourceAccId,
        UUID destinationAccId,
        long sourceAccBalance,
        long destinationAccBalance
) {

    public static TransferMoneyResponseDto of(
            PostedTransactionDto posted,
            UUID sourceAccountId,
            UUID destinationAccountId,
            long sourceBalance,
            long destinationBalance) {
        return new TransferMoneyResponseDto(
                posted.transactionId(),
                posted.amount(),
                sourceAccountId,
                destinationAccountId,
                sourceBalance,
                destinationBalance);
    }
}
