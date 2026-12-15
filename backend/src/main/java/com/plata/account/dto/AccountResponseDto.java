package com.plata.account.dto;

import com.plata.account.entity.Account;
import com.plata.account.enums.AccountStatus;
import com.plata.common.money.Currency;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * @param balance major units as a string ("10.50"), not a number — a JSON number would be parsed
 *                into a float by most clients, and 10.50 has no exact float representation
 */
public record AccountResponseDto(
        UUID id,
        String name,
        Currency currency,
        String balance,
        AccountStatus status
) {

    private static final int MINOR_UNITS = 2;

    public static AccountResponseDto from(Account account, long balanceMinor) {
        return new AccountResponseDto(
                account.getId(),
                account.getName(),
                account.getCurrency(),
                BigDecimal.valueOf(balanceMinor)
                        .movePointLeft(MINOR_UNITS)
                        .setScale(MINOR_UNITS, RoundingMode.UNNECESSARY)
                        .toPlainString(),
                account.getStatus());
    }
}
