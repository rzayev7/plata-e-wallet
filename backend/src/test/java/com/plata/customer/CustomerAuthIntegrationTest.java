package com.plata.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.plata.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

/**
 * End-to-end coverage of the Phase 1 identity surface: registration, login, refresh rotation,
 * logout, profile, and role-based access to the administrative listing.
 */
class CustomerAuthIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetDatabase() {
        // Child tables first: ledger entries point at transactions and accounts, chat_message,
        // refresh_tokens and idempotency_keys point at customers, and accounts point at their
        // owning customer.
        //
        // The SYSTEM accounts are left alone. Migration V11 seeds one per currency and nothing
        // recreates them between tests, so deleting them would leave every later deposit with no
        // counterparty to balance against.
        jdbcTemplate.execute("DELETE FROM ledger_entries");
        jdbcTemplate.execute("DELETE FROM ledger_transactions");
        jdbcTemplate.execute("DELETE FROM idempotency_keys");
        jdbcTemplate.execute("DELETE FROM chat_message");
        jdbcTemplate.execute("DELETE FROM refresh_tokens");
        jdbcTemplate.execute("DELETE FROM accounts WHERE type = 'CUSTOMER'");
        jdbcTemplate.execute("DELETE FROM customers");
    }

    @Nested
    @DisplayName("POST /customers/create")
    class Registration {

        @Test
        @DisplayName("creates the customer and never echoes the password")
        void createsCustomer() throws Exception {
            mockMvc.perform(post("/customers/create")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(signupJson("ada@example.com")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.email", is("ada@example.com")))
                    .andExpect(jsonPath("$.firstName", is("Ada")))
                    .andExpect(jsonPath("$.rawPassword").doesNotExist())
                    .andExpect(jsonPath("$.passwordHash").doesNotExist());

            assertThat(count("customers")).isEqualTo(1);
            assertThat(countCustomerAccounts())
                    .as("registration creates the customer only; accounts are opened explicitly")
                    .isZero();
        }

        @Test
        @DisplayName("stores the email lowercased, so case cannot create a second account")
        void normalisesEmail() throws Exception {
            register("Ada@EXAMPLE.com");

            String stored = jdbcTemplate.queryForObject(
                    "SELECT email FROM customers", String.class);
            assertThat(stored).isEqualTo("ada@example.com");

            mockMvc.perform(post("/customers/create")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(signupJson("ADA@example.COM")))
                    .andExpect(status().isConflict());
        }

        @Test
        @DisplayName("rejects a duplicate email with 409")
        void rejectsDuplicate() throws Exception {
            register("ada@example.com");

            mockMvc.perform(post("/customers/create")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(signupJson("ada@example.com")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status", is(409)))
                    .andExpect(jsonPath("$.path", is("/customers/create")));
        }

        @Test
        @DisplayName("reports every invalid field, and stores nothing")
        void rejectsInvalidPayload() throws Exception {
            String payload = """
                    {
                      "email": "not-an-email",
                      "rawPassword": "short",
                      "firstName": "",
                      "lastName": "Lovelace",
                      "phoneNumber": "not a phone number"
                    }
                    """;

            mockMvc.perform(post("/customers/create")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", is("Validation failed")))
                    .andExpect(jsonPath("$.fieldErrors.email", notNullValue()))
                    .andExpect(jsonPath("$.fieldErrors.rawPassword", notNullValue()))
                    .andExpect(jsonPath("$.fieldErrors.firstName", notNullValue()))
                    .andExpect(jsonPath("$.fieldErrors.phoneNumber", notNullValue()));

            assertThat(count("customers")).isZero();
        }

        @Test
        @DisplayName("rejects a password below the minimum length")
        void rejectsShortPassword() throws Exception {
            String payload = """
                    {
                      "email": "ada@example.com",
                      "rawPassword": "elevenchar",
                      "firstName": "Ada",
                      "lastName": "Lovelace"
                    }
                    """;

            mockMvc.perform(post("/customers/create")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.rawPassword", notNullValue()));
        }

        @Test
        @DisplayName("a malformed body is a 400, not a 500")
        void rejectsMalformedJson() throws Exception {
            mockMvc.perform(post("/customers/create")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{ this is not json"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", is("Malformed request body")));
        }
    }

    @Nested
    @DisplayName("POST /customers/login")
    class Login {

        @Test
        @DisplayName("returns an access token and a refresh token")
        void issuesTokens() throws Exception {
            register("ada@example.com");

            mockMvc.perform(post("/customers/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson("ada@example.com", PASSWORD)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken", notNullValue()))
                    .andExpect(jsonPath("$.refreshToken", notNullValue()));
        }

        @Test
        @DisplayName("an unknown email and a wrong password are indistinguishable")
        void doesNotRevealWhetherEmailExists() throws Exception {
            register("ada@example.com");

            String wrongPassword = mockMvc.perform(post("/customers/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson("ada@example.com", "definitely-not-the-password")))
                    .andExpect(status().isUnauthorized())
                    .andReturn().getResponse().getContentAsString();

            String unknownEmail = mockMvc.perform(post("/customers/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson("nobody@example.com", PASSWORD)))
                    .andExpect(status().isUnauthorized())
                    .andReturn().getResponse().getContentAsString();

            assertThat(JsonPath.<String>read(wrongPassword, "$.message"))
                    .isEqualTo(JsonPath.read(unknownEmail, "$.message"))
                    .isEqualTo("Invalid email or password");
        }

        @Test
        @DisplayName("a blocked customer is refused with 403")
        void refusesBlockedCustomer() throws Exception {
            register("ada@example.com");
            jdbcTemplate.update("UPDATE customers SET status = 'BLOCKED'");

            mockMvc.perform(post("/customers/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson("ada@example.com", PASSWORD)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status", is(403)));
        }

        @Test
        @DisplayName("a missing password is a validation failure")
        void requiresPassword() throws Exception {
            mockMvc.perform(post("/customers/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"ada@example.com\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.password", notNullValue()));
        }
    }

    @Nested
    @DisplayName("GET /customers/me")
    class Profile {

        @Test
        @DisplayName("returns the caller profile without the password hash")
        void returnsOwnProfile() throws Exception {
            register("ada@example.com");
            String accessToken = login("ada@example.com");

            mockMvc.perform(get("/customers/me").header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email", is("ada@example.com")))
                    .andExpect(jsonPath("$.role", is("USER")))
                    .andExpect(jsonPath("$.status", is("ACTIVE")))
                    .andExpect(jsonPath("$.id", notNullValue()))
                    .andExpect(jsonPath("$.passwordHash").doesNotExist());
        }

        @Test
        @DisplayName("without a token the response is a 401 in the standard error shape")
        void requiresAuthentication() throws Exception {
            mockMvc.perform(get("/customers/me"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status", is(401)))
                    .andExpect(jsonPath("$.message", is("Authentication required")))
                    .andExpect(jsonPath("$.path", is("/customers/me")));
        }

        @Test
        @DisplayName("a forged token is refused")
        void rejectsForgedToken() throws Exception {
            String forged = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhZG1pbiJ9.not-a-valid-signature";

            mockMvc.perform(get("/customers/me").header("Authorization", "Bearer " + forged))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("POST /customers/refresh and /customers/logout")
    class TokenLifecycle {

        @Test
        @DisplayName("refresh returns a new pair and retires the presented token")
        void rotatesRefreshToken() throws Exception {
            register("ada@example.com");
            String firstRefresh = refreshTokenFromLogin("ada@example.com");

            MvcResult refreshed = mockMvc.perform(post("/customers/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + firstRefresh + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken", notNullValue()))
                    .andReturn();

            String secondRefresh = JsonPath.read(
                    refreshed.getResponse().getContentAsString(), "$.refreshToken");

            assertThat(secondRefresh).isNotEqualTo(firstRefresh);

            mockMvc.perform(post("/customers/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + firstRefresh + "\"}"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("a refresh token is unusable after logout")
        void logoutRevokesRefreshToken() throws Exception {
            register("ada@example.com");
            String refreshToken = refreshTokenFromLogin("ada@example.com");

            mockMvc.perform(post("/customers/logout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                    .andExpect(status().isNoContent());

            mockMvc.perform(post("/customers/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("logout of an unknown token still succeeds, revealing nothing")
        void logoutOfUnknownTokenSucceeds() throws Exception {
            mockMvc.perform(post("/customers/logout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"never-issued\"}"))
                    .andExpect(status().isNoContent());
        }

        @Test
        @DisplayName("an unknown refresh token is refused")
        void refreshRejectsUnknownToken() throws Exception {
            mockMvc.perform(post("/customers/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"never-issued\"}"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("GET /customers")
    class CustomerListing {

        /**
         * The listing is the contact picker for direct messaging, so any authenticated customer
         * can read it. It is deliberately not restricted to ADMIN: gating it would leave the
         * messaging UI with no way to offer someone to message.
         */
        @Test
        @DisplayName("any authenticated customer gets the listing")
        void allowsAnyAuthenticatedCustomer() throws Exception {
            register("ada@example.com");
            register("grace@example.com");

            String accessToken = login("ada@example.com");

            mockMvc.perform(get("/customers").header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.customers", hasSize(2)));
        }

        @Test
        @DisplayName("the listing never carries a password hash")
        void listingOmitsCredentials() throws Exception {
            register("ada@example.com");

            String accessToken = login("ada@example.com");

            mockMvc.perform(get("/customers").header("Authorization", "Bearer " + accessToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.customers[0].passwordHash").doesNotExist())
                    .andExpect(jsonPath("$.customers[0].rawPassword").doesNotExist());
        }

        @Test
        @DisplayName("an anonymous caller is refused with 401")
        void refusesAnonymous() throws Exception {
            mockMvc.perform(get("/customers"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("correlation IDs")
    class CorrelationIds {

        @Test
        @DisplayName("every response carries one")
        void respondsWithCorrelationId() throws Exception {
            mockMvc.perform(get("/customers/me"))
                    .andExpect(header().exists("X-Correlation-Id"));
        }

        @Test
        @DisplayName("an inbound correlation ID is preserved")
        void preservesInboundCorrelationId() throws Exception {
            mockMvc.perform(get("/customers/me").header("X-Correlation-Id", "trace-abc-123"))
                    .andExpect(header().string("X-Correlation-Id", "trace-abc-123"));
        }

        @Test
        @DisplayName("an inbound value that could corrupt the logs is replaced")
        void rejectsUnsafeInboundCorrelationId() throws Exception {
            mockMvc.perform(get("/customers/me")
                            .header("X-Correlation-Id", "bad\nvalue \"quoted\""))
                    .andExpect(header().string("X-Correlation-Id",
                            org.hamcrest.Matchers.not("bad\nvalue \"quoted\"")));
        }
    }

    // --- helpers --------------------------------------------------------------------------

    private void register(String email) throws Exception {
        mockMvc.perform(post("/customers/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson(email)))
                .andExpect(status().isCreated());
    }

    private String login(String email) throws Exception {
        return JsonPath.read(loginResponse(email), "$.accessToken");
    }

    private String refreshTokenFromLogin(String email) throws Exception {
        return JsonPath.read(loginResponse(email), "$.refreshToken");
    }

    private String loginResponse(String email) throws Exception {
        return mockMvc.perform(post("/customers/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static String signupJson(String email) {
        return """
                {
                  "email": "%s",
                  "rawPassword": "%s",
                  "firstName": "Ada",
                  "lastName": "Lovelace",
                  "phoneNumber": "+994 50 123 45 67"
                }
                """.formatted(email, PASSWORD);
    }

    private static String loginJson(String email, String password) {
        return """
                {
                  "email": "%s",
                  "password": "%s"
                }
                """.formatted(email, password);
    }

    private int count(String table) {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    /** Excludes the SYSTEM accounts that migration V11 seeds, which are always present. */
    private int countCustomerAccounts() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM accounts WHERE type = 'CUSTOMER'", Integer.class);
        return count == null ? 0 : count;
    }
}
