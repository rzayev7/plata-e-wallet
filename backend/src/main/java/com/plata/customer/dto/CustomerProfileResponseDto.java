package com.plata.customer.dto;

import com.plata.customer.enums.CustomerRole;
import com.plata.customer.enums.CustomerStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * The profile of the authenticated customer, as returned by {@code GET /customers/me}.
 *
 * <p>Carries {@code role} and {@code status} because the caller is the owner of this data and a
 * client needs both to decide what to show. It does not carry the password hash, which is the
 * reason this exists as a DTO instead of returning the entity.
 */
public record CustomerProfileResponseDto(
        UUID id,
        String firstName,
        String lastName,
        String email,
        String phoneNumber,
        CustomerRole role,
        CustomerStatus status,
        Instant createdAt
) {
}
