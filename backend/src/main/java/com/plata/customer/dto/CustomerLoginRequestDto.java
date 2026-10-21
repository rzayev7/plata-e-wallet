package com.plata.customer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

/**
 * Login payload.
 *
 * <p>Only presence is validated. Applying the signup password policy here would turn a wrong
 * password into a 400 with a message describing the rules, which both leaks the policy and
 * distinguishes "badly formed" from "incorrect" — a distinction an attacker can use and a
 * legitimate user cannot.
 */
@Getter
@Setter
public class CustomerLoginRequestDto {

    @NotBlank
    private String email;

    @NotBlank
    private String password;
}
