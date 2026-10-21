package com.plata.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.plata.customer.entity.RefreshToken;
import com.plata.customer.exception.InvalidRefreshTokenException;
import com.plata.customer.repository.RefreshTokenRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    private static final long EXPIRATION_DAYS = 30;

    @Mock
    private RefreshTokenRepository repository;

    private RefreshTokenService service() {
        return new RefreshTokenService(repository, EXPIRATION_DAYS);
    }

    @Test
    @DisplayName("the raw token is returned to the caller but only its hash is stored")
    void storesOnlyTheHash() {
        UUID customerId = UUID.randomUUID();

        String rawToken = service().create(customerId);

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());

        assertThat(rawToken).isNotBlank();
        assertThat(saved.getValue().getTokenHash())
                .as("a database leak must not hand out usable refresh tokens")
                .isNotEqualTo(rawToken)
                .hasSize(64)
                .matches("[0-9a-f]{64}");
        assertThat(saved.getValue().getCustomerId()).isEqualTo(customerId);
    }

    @Test
    @DisplayName("two tokens issued in a row are different")
    void issuesDistinctTokens() {
        RefreshTokenService service = service();

        assertThat(service.create(UUID.randomUUID()))
                .isNotEqualTo(service.create(UUID.randomUUID()));
    }

    @Test
    @DisplayName("the stored expiry honours the configured lifetime")
    void appliesConfiguredExpiry() {
        Instant before = Instant.now();

        service().create(UUID.randomUUID());

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());

        assertThat(saved.getValue().getExpiresAt())
                .isBetween(before.plus(EXPIRATION_DAYS, ChronoUnit.DAYS).minusSeconds(5),
                        Instant.now().plus(EXPIRATION_DAYS, ChronoUnit.DAYS).plusSeconds(5));
    }

    @Test
    @DisplayName("consuming a token revokes it, so a replay of the same token fails")
    void consumeIsSingleUse() {
        RefreshTokenService service = service();
        String rawToken = captureCreatedToken(service);
        RefreshToken stored = storedTokenFor(rawToken, service);

        RefreshToken consumed = service.consume(rawToken);

        assertThat(consumed.isRevoked()).isTrue();
        assertThat(stored.isUsable()).isFalse();

        assertThatThrownBy(() -> service.consume(rawToken))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("an unknown token is rejected")
    void rejectsUnknownToken() {
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().consume("not-a-token"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("an expired token is rejected even though it was never revoked")
    void rejectsExpiredToken() {
        RefreshToken expired = RefreshToken.create(
                UUID.randomUUID(),
                "hash",
                Instant.now().minus(1, ChronoUnit.DAYS)
        );
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service().consume("whatever"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    @DisplayName("revoking an unknown token is silent")
    void revokeIsIdempotentForUnknownTokens() {
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        // Logout must not tell the caller whether the token it surrendered was real.
        service().revoke("not-a-token");

        verify(repository, never()).save(any());
    }

    /** Issues a token and wires the repository to find it again by its hash. */
    private String captureCreatedToken(RefreshTokenService service) {
        return service.create(UUID.randomUUID());
    }

    private RefreshToken storedTokenFor(String rawToken, RefreshTokenService service) {
        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());
        RefreshToken stored = saved.getValue();

        when(repository.findByTokenHash(stored.getTokenHash())).thenReturn(Optional.of(stored));
        return stored;
    }
}
