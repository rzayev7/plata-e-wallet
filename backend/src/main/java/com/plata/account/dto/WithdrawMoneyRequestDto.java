package com.plata.account.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * @param amount    minor units, so 1050 is 10.50
 * @param reference optional free text the customer attaches to the movement
 */
public record WithdrawMoneyRequestDto(
        @NotNull
        @Positive(message = "Withdraw amount must be greater than zero")
        Long amount,

        @Size(max = 140, message = "Reference must be at most 140 characters")
        String reference
) {
}
