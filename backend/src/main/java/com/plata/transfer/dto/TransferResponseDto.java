package com.plata.transfer.dto;

import com.plata.transfer.entity.Transfer;

import java.time.Instant;
import java.util.UUID;

/** {@code amount} is in minor units, like the other money-moving responses. */
public record TransferResponseDto(
        UUID id,
        UUID sourceAccountId,
        UUID destinationAccountId,
        long amount,
        Instant createdAt
) {
    public static TransferResponseDto from(Transfer transfer) {
        return new TransferResponseDto(
                transfer.getId(),
                transfer.getFromWhichAccountId(),
                transfer.getToWhichAccountId(),
                transfer.getAmount(),
                transfer.getCreatedAt()
        );
    }
}
