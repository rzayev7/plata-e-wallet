package com.plata.account.dto;

import com.plata.account.entity.Account;
import com.plata.common.money.Currency;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param name optional; an account opened without one is named after its currency
 */
public record CreateAccountRequestDto(
        @NotNull(message = "Currency is required")
        Currency currency,

        @Size(max = Account.MAX_NAME_LENGTH, message = "Account name must be at most 60 characters")
        String name
) {
}
