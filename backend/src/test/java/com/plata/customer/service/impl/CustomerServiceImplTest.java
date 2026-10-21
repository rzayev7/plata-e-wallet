package com.plata.customer.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.plata.common.security.JwtService;
import com.plata.customer.dto.CustomerCreateRequestDto;
import com.plata.customer.dto.CustomerLoginRequestDto;
import com.plata.customer.dto.CustomerLoginResponseDto;
import com.plata.customer.dto.RefreshTokenRequestDto;
import com.plata.customer.entity.Customer;
import com.plata.customer.entity.RefreshToken;
import com.plata.customer.enums.CustomerStatus;
import com.plata.customer.exception.CustomerNotActiveException;
import com.plata.customer.exception.CustomerNotFoundException;
import com.plata.customer.exception.EmailAlreadyExistsException;
import com.plata.customer.exception.InvalidCredentialsException;
import com.plata.customer.exception.InvalidRefreshTokenException;
import com.plata.customer.repository.CustomerRepository;
import com.plata.customer.service.RefreshTokenService;
import java.lang.reflect.Field;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class CustomerServiceImplTest {

    @Mock
    private CustomerRepository customerRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;
    @Mock
    private RefreshTokenService refreshTokenService;

    @InjectMocks
    private CustomerServiceImpl customerService;

    // --- registration ---------------------------------------------------------------------

    @Test
    @DisplayName("registration stores the hash, never the password the caller sent")
    void registrationHashesPassword() {
        when(customerRepository.existsByEmail("ada@example.com")).thenReturn(false);
        when(passwordEncoder.encode("correct-horse-battery")).thenReturn("bcrypt-hash");

        customerService.createCustomer(signupRequest("ada@example.com", "correct-horse-battery"));

        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).save(saved.capture());

        assertThat(saved.getValue().getPasswordHash()).isEqualTo("bcrypt-hash");
    }

    @Test
    @DisplayName("email is normalised before the uniqueness check, so case cannot duplicate an account")
    void registrationNormalisesEmail() {
        when(customerRepository.existsByEmail("ada@example.com")).thenReturn(true);

        assertThatThrownBy(() -> customerService.createCustomer(
                signupRequest("  Ada@Example.COM  ", "correct-horse-battery")))
                .isInstanceOf(EmailAlreadyExistsException.class);

        verify(customerRepository, never()).save(any());
    }

    @Test
    @DisplayName("a duplicate email is rejected before the customer is saved")
    void duplicateEmailCreatesNothing() {
        when(customerRepository.existsByEmail("ada@example.com")).thenReturn(true);

        assertThatThrownBy(() -> customerService.createCustomer(
                signupRequest("ada@example.com", "correct-horse-battery")))
                .isInstanceOf(EmailAlreadyExistsException.class);

        verify(customerRepository, never()).save(any());
    }

    // --- login ----------------------------------------------------------------------------

    @Test
    @DisplayName("login issues an access token and a refresh token")
    void loginIssuesBothTokens() {
        Customer customer = activeCustomer();
        when(customerRepository.findByEmail("ada@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("correct-horse-battery", "bcrypt-hash")).thenReturn(true);
        when(jwtService.generateAccessToken(customer)).thenReturn("access-token");
        when(refreshTokenService.create(customer.getId())).thenReturn("refresh-token");

        CustomerLoginResponseDto response =
                customerService.loginCustomer(loginRequest("ada@example.com", "correct-horse-battery"));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isEqualTo("refresh-token");
    }

    @Test
    @DisplayName("an unknown email fails the same way a wrong password does")
    void unknownEmailIsIndistinguishable() {
        when(customerRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> customerService.loginCustomer(
                loginRequest("nobody@example.com", "correct-horse-battery")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    @DisplayName("a wrong password issues no tokens")
    void wrongPasswordIssuesNoTokens() {
        Customer customer = activeCustomer();
        when(customerRepository.findByEmail("ada@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("wrong", "bcrypt-hash")).thenReturn(false);

        assertThatThrownBy(() -> customerService.loginCustomer(loginRequest("ada@example.com", "wrong")))
                .isInstanceOf(InvalidCredentialsException.class);

        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    @DisplayName("a blocked customer cannot log in even with the right password")
    void blockedCustomerCannotLogIn() {
        Customer customer = customerWithStatus(CustomerStatus.BLOCKED);
        when(customerRepository.findByEmail("ada@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("correct-horse-battery", "bcrypt-hash")).thenReturn(true);

        assertThatThrownBy(() -> customerService.loginCustomer(
                loginRequest("ada@example.com", "correct-horse-battery")))
                .isInstanceOf(CustomerNotActiveException.class);

        verifyNoInteractions(jwtService, refreshTokenService);
    }

    // --- refresh --------------------------------------------------------------------------

    @Test
    @DisplayName("refresh consumes the presented token and issues a new pair")
    void refreshRotatesTokens() {
        Customer customer = activeCustomer();
        RefreshToken presented = RefreshToken.create(
                customer.getId(), "hash", Instant.now().plus(1, ChronoUnit.DAYS));

        when(refreshTokenService.consume("old-refresh")).thenReturn(presented);
        when(customerRepository.findById(customer.getId())).thenReturn(Optional.of(customer));
        when(jwtService.generateAccessToken(customer)).thenReturn("new-access");
        when(refreshTokenService.create(customer.getId())).thenReturn("new-refresh");

        CustomerLoginResponseDto response =
                customerService.refresh(new RefreshTokenRequestDto("old-refresh"));

        assertThat(response.accessToken()).isEqualTo("new-access");
        assertThat(response.refreshToken()).isEqualTo("new-refresh");
    }

    @Test
    @DisplayName("a refresh token pointing at a customer that no longer exists is rejected")
    void refreshRejectsOrphanToken() {
        UUID missingCustomer = UUID.randomUUID();
        when(refreshTokenService.consume("old-refresh")).thenReturn(
                RefreshToken.create(missingCustomer, "hash", Instant.now().plus(1, ChronoUnit.DAYS)));
        when(customerRepository.findById(missingCustomer)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> customerService.refresh(new RefreshTokenRequestDto("old-refresh")))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("a customer blocked after login cannot refresh their way back in")
    void refreshRejectsBlockedCustomer() {
        Customer customer = customerWithStatus(CustomerStatus.SUSPENDED);
        when(refreshTokenService.consume("old-refresh")).thenReturn(
                RefreshToken.create(customer.getId(), "hash", Instant.now().plus(1, ChronoUnit.DAYS)));
        when(customerRepository.findById(customer.getId())).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> customerService.refresh(new RefreshTokenRequestDto("old-refresh")))
                .isInstanceOf(CustomerNotActiveException.class);

        verifyNoInteractions(jwtService);
    }

    @Test
    @DisplayName("logout delegates revocation and reports nothing about the token")
    void logoutRevokes() {
        customerService.logout(new RefreshTokenRequestDto("some-refresh"));

        verify(refreshTokenService).revoke(eq("some-refresh"));
    }

    // --- profile --------------------------------------------------------------------------

    @Test
    @DisplayName("the profile omits the password hash")
    void profileOmitsPasswordHash() {
        Customer customer = activeCustomer();
        when(customerRepository.findById(customer.getId())).thenReturn(Optional.of(customer));

        var profile = customerService.getProfile(customer.getId());

        assertThat(profile.email()).isEqualTo("ada@example.com");
        assertThat(profile.id()).isEqualTo(customer.getId());
        assertThat(profile.toString()).doesNotContain("bcrypt-hash");
    }

    @Test
    @DisplayName("a token for a deleted customer produces a not-found, not a 500")
    void profileOfMissingCustomer() {
        UUID missing = UUID.randomUUID();
        when(customerRepository.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> customerService.getProfile(missing))
                .isInstanceOf(CustomerNotFoundException.class);
    }

    // --- fixtures -------------------------------------------------------------------------

    private CustomerCreateRequestDto signupRequest(String email, String password) {
        CustomerCreateRequestDto dto = new CustomerCreateRequestDto();
        dto.setEmail(email);
        dto.setRawPassword(password);
        dto.setFirstName("Ada");
        dto.setLastName("Lovelace");
        dto.setPhoneNumber("+994 50 000 00 00");
        return dto;
    }

    private CustomerLoginRequestDto loginRequest(String email, String password) {
        CustomerLoginRequestDto dto = new CustomerLoginRequestDto();
        dto.setEmail(email);
        dto.setPassword(password);
        return dto;
    }

    private Customer activeCustomer() {
        return customerWithStatus(CustomerStatus.ACTIVE);
    }

    private Customer customerWithStatus(CustomerStatus status) {
        Customer customer = Customer.create(
                "Ada", "Lovelace", "ada@example.com", "+994 50 000 00 00", "bcrypt-hash");
        set(customer, "id", UUID.randomUUID());
        set(customer, "status", status);
        return customer;
    }

    /**
     * {@link Customer} exposes no setters by design, and {@code create} always produces an ACTIVE
     * customer with no id. Both are assigned reflectively here rather than adding mutators that
     * exist purely for tests.
     */
    private void set(Customer customer, String fieldName, Object value) {
        try {
            Field field = Customer.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(customer, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Customer." + fieldName + " is no longer present", e);
        }
    }
}
