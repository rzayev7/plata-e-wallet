package com.plata.customer.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CustomerCreateRequestDto {

    @NotBlank
    @Email
    @Size(max = 255, message = "must be at most 255 characters")
    private String email;

    @NotBlank
    @Size(min = 12, max = 72, message = "must be between 12 and 72 characters")
    private String rawPassword;

    @NotBlank
    @Size(max = 100, message = "must be at most 100 characters")
    private String firstName;

    @NotBlank
    @Size(max = 100, message = "must be at most 100 characters")
    private String lastName;

    @Size(max = 30, message = "must be at most 30 characters")
    @Pattern(
            regexp = "^$|^\\+?[0-9 ()-]{7,30}$",
            message = "must be 7 to 30 characters using digits, spaces, hyphens, parentheses or a leading +"
    )
    private String phoneNumber;
}
