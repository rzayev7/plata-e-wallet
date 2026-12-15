package com.plata.account.dto;

import com.plata.account.entity.Account;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameAccountRequestDto(
        @NotBlank(message = "Account name is required")
        @Size(max = Account.MAX_NAME_LENGTH, message = "Account name must be at most 60 characters")
        String name
) {
}
