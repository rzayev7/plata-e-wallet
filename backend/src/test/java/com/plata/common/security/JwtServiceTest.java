package com.plata.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.plata.customer.entity.Customer;
import com.plata.customer.enums.CustomerRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import java.lang.reflect.Field;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "test-secret-long-enough-for-hmac-sha256-at-least-32-bytes";

    private final JwtService jwtService = new JwtService(SECRET, 15);

    @Test
    @DisplayName("an access token carries the customer id as subject and the role as a claim")
    void tokenCarriesIdentityAndRole() {
        Customer customer = customerWithId(UUID.randomUUID());

        Claims claims = jwtService.parse(jwtService.generateAccessToken(customer));

        assertThat(claims.getSubject()).isEqualTo(customer.getId().toString());
        assertThat(claims.get("role", String.class)).isEqualTo(CustomerRole.USER.name());
    }

    @Test
    @DisplayName("a token is rejected when signed with a different secret")
    void rejectsTokenSignedWithAnotherSecret() {
        JwtService other = new JwtService("a-completely-different-secret-also-32-bytes-plus", 15);
        String foreignToken = other.generateAccessToken(customerWithId(UUID.randomUUID()));

        assertThatThrownBy(() -> jwtService.parse(foreignToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("an expired token is rejected")
    void rejectsExpiredToken() {
        // A negative lifetime produces a token that was already expired when it was issued,
        // which avoids making the test wait for real time to pass.
        JwtService expiring = new JwtService(SECRET, -1);
        String staleToken = expiring.generateAccessToken(customerWithId(UUID.randomUUID()));

        assertThatThrownBy(() -> jwtService.parse(staleToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("a tampered payload invalidates the signature")
    void rejectsTamperedToken() {
        String token = jwtService.generateAccessToken(customerWithId(UUID.randomUUID()));
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + "x." + parts[2];

        assertThatThrownBy(() -> jwtService.parse(tampered))
                .isInstanceOf(JwtException.class);
    }

    /**
     * {@link Customer} has no setter for its id — the id is assigned by the persistence provider.
     * The unit under test only needs an id to be present, so one is injected reflectively rather
     * than widening the entity for the benefit of a test.
     */
    private Customer customerWithId(UUID id) {
        Customer customer = Customer.create("Ada", "Lovelace", "ada@example.com", null, "hash");
        try {
            Field field = Customer.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(customer, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Customer.id is no longer present under that name", e);
        }
        return customer;
    }
}
