package com.plata.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * End-to-end coverage of money movement over a real ledger: deposits, withdrawals, transfers,
 * the history they produce, the account lifecycle, and the idempotency guarantee.
 *
 * <p>Two assertions recur deliberately, because they are the ones the ledger was introduced to
 * make possible. First, that a reported balance equals the sum of the account's entries — not a
 * number stored beside them. Second, that the entries of every transaction sum to zero, so the
 * platform as a whole never gains or loses money.
 */
class AccountMoneyIntegrationTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetDatabase() {
        jdbcTemplate.execute("DELETE FROM ledger_entries");
        jdbcTemplate.execute("DELETE FROM ledger_transactions");
        jdbcTemplate.execute("DELETE FROM idempotency_keys");
        jdbcTemplate.execute("DELETE FROM chat_message");
        jdbcTemplate.execute("DELETE FROM refresh_tokens");
        // SYSTEM accounts survive: V11 seeds them once and deposits need them.
        jdbcTemplate.execute("DELETE FROM accounts WHERE type = 'CUSTOMER'");
        jdbcTemplate.execute("DELETE FROM customers");
    }

    // ---------------------------------------------------------------- deposit

    @Nested
    @DisplayName("POST /accounts/{id}/deposit")
    class Deposits {

        @Test
        @DisplayName("credits the account and writes a balanced pair of entries")
        void depositCreditsAccount() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 10000, "reference": "Payday"}"""))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance", is(10000)))
                    .andExpect(jsonPath("$.currency", is("AZN")))
                    .andExpect(jsonPath("$.transactionId", notNullValue()));

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(10_000L);
            assertThat(entryCountFor(accountId)).isEqualTo(1);
            assertEveryTransactionBalances();
        }

        @Test
        @DisplayName("the reported balance is the sum of the entries, not a stored number")
        void balanceIsDerived() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            deposit(token, accountId, 2_500L);
            deposit(token, accountId, 1_500L);
            withdraw(token, accountId, 1_000L);

            mockMvc.perform(get("/accounts/" + accountId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance", is("30.00")));

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(3_000L);
        }

        @Test
        @DisplayName("rejects a zero or negative amount with 400")
        void rejectsNonPositiveAmount() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 0}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.amount", notNullValue()));

            assertThat(ledgerBalanceOf(accountId)).isZero();
        }

        @Test
        @DisplayName("another customer's account is reported as not found, not as forbidden")
        void foreignAccountIsNotFound() throws Exception {
            String ada = registerAndLogin("ada@example.com");
            String adasAccount = openAccount(ada, "AZN");

            String grace = registerAndLogin("grace@example.com");

            mockMvc.perform(post("/accounts/" + adasAccount + "/deposit")
                            .header("Authorization", "Bearer " + grace)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isNotFound());

            assertThat(ledgerBalanceOf(adasAccount)).isZero();
        }
    }

    // ------------------------------------------------------------- withdrawal

    @Nested
    @DisplayName("POST /accounts/{id}/withdraw")
    class Withdrawals {

        @Test
        @DisplayName("debits the account")
        void withdrawDebitsAccount() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 5_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/withdraw")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 2000}"""))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance", is(3000)));

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(3_000L);
            assertEveryTransactionBalances();
        }

        @Test
        @DisplayName("refuses to overdraw, and writes nothing when it refuses")
        void refusesToOverdraw() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/withdraw")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 1001}"""))
                    .andExpect(status().isConflict());

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(1_000L);
            assertThat(entryCountFor(accountId))
                    .as("a refused withdrawal must leave no trace in the ledger")
                    .isEqualTo(1);
        }
    }

    // --------------------------------------------------------------- transfer

    @Nested
    @DisplayName("POST /accounts/{id}/transfer")
    class Transfers {

        @Test
        @DisplayName("moves money between two customers and balances")
        void transferMovesMoney() throws Exception {
            String ada = registerAndLogin("ada@example.com");
            String source = openAccount(ada, "AZN");
            deposit(ada, source, 10_000L);

            String grace = registerAndLogin("grace@example.com");
            String destination = openAccount(grace, "AZN");

            mockMvc.perform(post("/accounts/" + source + "/transfer")
                            .header("Authorization", "Bearer " + ada)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"destinationAccountId": "%s", "amount": 2500, "reference": "Rent"}"""
                                    .formatted(destination)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sourceAccBalance", is(7500)))
                    .andExpect(jsonPath("$.destinationAccBalance", is(2500)));

            assertThat(ledgerBalanceOf(source)).isEqualTo(7_500L);
            assertThat(ledgerBalanceOf(destination)).isEqualTo(2_500L);
            assertEveryTransactionBalances();
        }

        @Test
        @DisplayName("refuses a transfer between different currencies")
        void refusesCurrencyMismatch() throws Exception {
            String ada = registerAndLogin("ada@example.com");
            String source = openAccount(ada, "AZN");
            deposit(ada, source, 10_000L);

            String grace = registerAndLogin("grace@example.com");
            String destination = openAccount(grace, "USD");

            mockMvc.perform(post("/accounts/" + source + "/transfer")
                            .header("Authorization", "Bearer " + ada)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"destinationAccountId": "%s", "amount": 100}""".formatted(destination)))
                    .andExpect(status().isConflict());

            assertThat(ledgerBalanceOf(source)).isEqualTo(10_000L);
            assertThat(ledgerBalanceOf(destination)).isZero();
        }

        @Test
        @DisplayName("refuses a transfer to the same account")
        void refusesSelfTransfer() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/transfer")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"destinationAccountId": "%s", "amount": 100}""".formatted(accountId)))
                    .andExpect(status().isConflict());

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(1_000L);
        }

        @Test
        @DisplayName("refuses a transfer to the platform's own account")
        void refusesTransferToSystemAccount() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);

            String systemAccountId = jdbcTemplate.queryForObject(
                    "SELECT id::text FROM accounts WHERE type = 'SYSTEM' AND currency = 'AZN'",
                    String.class);

            mockMvc.perform(post("/accounts/" + accountId + "/transfer")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"destinationAccountId": "%s", "amount": 100}"""
                                    .formatted(systemAccountId)))
                    .andExpect(status().isNotFound());

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(1_000L);
        }
    }

    // ---------------------------------------------------------------- history

    @Nested
    @DisplayName("GET /accounts/{id}/transactions")
    class History {

        @Test
        @DisplayName("lists movements newest first, from this account's point of view")
        void listsHistoryNewestFirst() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            deposit(token, accountId, 5_000L);
            withdraw(token, accountId, 1_000L);

            mockMvc.perform(get("/accounts/" + accountId + "/transactions")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(2)))
                    .andExpect(jsonPath("$.content[0].type", is("WITHDRAWAL")))
                    .andExpect(jsonPath("$.content[0].direction", is("DEBIT")))
                    .andExpect(jsonPath("$.content[0].amount", is(1000)))
                    .andExpect(jsonPath("$.content[1].type", is("DEPOSIT")))
                    .andExpect(jsonPath("$.content[1].direction", is("CREDIT")))
                    .andExpect(jsonPath("$.content[1].amount", is(5000)))
                    .andExpect(jsonPath("$.totalElements", is(2)))
                    .andExpect(jsonPath("$.page", is(0)))
                    .andExpect(jsonPath("$.totalPages", is(1)))
                    .andExpect(jsonPath("$.last", is(true)));
        }

        @Test
        @DisplayName("a deposit shows no counterparty, because the other side is the platform")
        void depositHasNoCounterparty() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);

            mockMvc.perform(get("/accounts/" + accountId + "/transactions")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].counterpartyAccountId", nullValue()));
        }

        @Test
        @DisplayName("both sides of a transfer see it, with opposite directions")
        void transferAppearsOnBothSides() throws Exception {
            String ada = registerAndLogin("ada@example.com");
            String source = openAccount(ada, "AZN");
            deposit(ada, source, 10_000L);

            String grace = registerAndLogin("grace@example.com");
            String destination = openAccount(grace, "AZN");

            transfer(ada, source, destination, 2_500L);

            mockMvc.perform(get("/accounts/" + source + "/transactions")
                            .header("Authorization", "Bearer " + ada))
                    .andExpect(jsonPath("$.content[0].type", is("TRANSFER")))
                    .andExpect(jsonPath("$.content[0].direction", is("DEBIT")))
                    .andExpect(jsonPath("$.content[0].counterpartyAccountId", is(destination)));

            mockMvc.perform(get("/accounts/" + destination + "/transactions")
                            .header("Authorization", "Bearer " + grace))
                    .andExpect(jsonPath("$.content[0].type", is("TRANSFER")))
                    .andExpect(jsonPath("$.content[0].direction", is("CREDIT")))
                    .andExpect(jsonPath("$.content[0].counterpartyAccountId", is(source)));
        }

        @Test
        @DisplayName("pages, and refuses an oversized page")
        void pagesHistory() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            for (int i = 0; i < 3; i++) {
                deposit(token, accountId, 1_000L);
            }

            mockMvc.perform(get("/accounts/" + accountId + "/transactions")
                            .header("Authorization", "Bearer " + token)
                            .param("page", "0")
                            .param("size", "2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(2)))
                    .andExpect(jsonPath("$.totalElements", is(3)))
                    .andExpect(jsonPath("$.totalPages", is(2)))
                    .andExpect(jsonPath("$.last", is(false)));

            mockMvc.perform(get("/accounts/" + accountId + "/transactions")
                            .header("Authorization", "Bearer " + token)
                            .param("size", "500"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("another customer's history is not readable")
        void foreignHistoryIsNotFound() throws Exception {
            String ada = registerAndLogin("ada@example.com");
            String adasAccount = openAccount(ada, "AZN");

            String grace = registerAndLogin("grace@example.com");

            mockMvc.perform(get("/accounts/" + adasAccount + "/transactions")
                            .header("Authorization", "Bearer " + grace))
                    .andExpect(status().isNotFound());
        }
    }

    // ------------------------------------------------------------ idempotency

    @Nested
    @DisplayName("Idempotency-Key")
    class Idempotency {

        @Test
        @DisplayName("a retried deposit moves money once and returns the first answer")
        void retryDoesNotDoubleDeposit() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            String key = "a-key-for-one-deposit";
            String body = """
                    {"amount": 10000, "reference": "Payday"}""";

            MvcResult first = mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andReturn();

            MvcResult second = mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andReturn();

            assertThat(second.getResponse().getContentAsString())
                    .as("the retry must be answered with the stored response, verbatim")
                    .isEqualTo(first.getResponse().getContentAsString());

            assertThat(ledgerBalanceOf(accountId))
                    .as("the money must have moved exactly once")
                    .isEqualTo(10_000L);
            assertThat(entryCountFor(accountId)).isEqualTo(1);
        }

        @Test
        @DisplayName("the same key with a different amount is rejected")
        void reusingKeyForDifferentRequestIsRejected() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            String key = "a-reused-key";

            mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 999999}"""))
                    .andExpect(status().isConflict());

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(100L);
        }

        @Test
        @DisplayName("two customers may use the same key without colliding")
        void keysAreScopedPerCustomer() throws Exception {
            String key = "shared-key";

            String ada = registerAndLogin("ada@example.com");
            String adasAccount = openAccount(ada, "AZN");

            String grace = registerAndLogin("grace@example.com");
            String gracesAccount = openAccount(grace, "AZN");

            for (String[] customer : new String[][] {{ada, adasAccount}, {grace, gracesAccount}}) {
                mockMvc.perform(post("/accounts/" + customer[1] + "/deposit")
                                .header("Authorization", "Bearer " + customer[0])
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"amount": 500}"""))
                        .andExpect(status().isOk());
            }

            assertThat(ledgerBalanceOf(adasAccount)).isEqualTo(500L);
            assertThat(ledgerBalanceOf(gracesAccount)).isEqualTo(500L);
        }

        @Test
        @DisplayName("a failed operation releases the key, so the corrected retry succeeds")
        void failureReleasesTheKey() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            String key = "a-key-that-first-failed";

            // Overdraws, so the operation fails and its transaction rolls back.
            mockMvc.perform(post("/accounts/" + accountId + "/withdraw")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isConflict());

            deposit(token, accountId, 1_000L);

            // The same key again. If the failed attempt had kept its claim, this would be
            // answered "already in progress" and the customer could never retry.
            mockMvc.perform(post("/accounts/" + accountId + "/withdraw")
                            .header("Authorization", "Bearer " + token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isOk());

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(900L);
        }

        @Test
        @DisplayName("without a key, a repeated deposit is a second deposit")
        void withoutKeyRepeatsMoveMoneyTwice() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            deposit(token, accountId, 1_000L);
            deposit(token, accountId, 1_000L);

            assertThat(ledgerBalanceOf(accountId))
                    .as("opting out of the guarantee means repeats are taken at face value")
                    .isEqualTo(2_000L);
        }
    }

    // ------------------------------------------------------------- lifecycle

    @Nested
    @DisplayName("account lifecycle")
    class Lifecycle {

        @Test
        @DisplayName("a frozen account can receive but cannot send")
        void frozenAccountCannotSend() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 5_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/freeze")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("FROZEN")));

            mockMvc.perform(post("/accounts/" + accountId + "/withdraw")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isConflict());

            // Still receives: a freeze stops money leaving, not money arriving.
            mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isOk());

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(5_100L);
        }

        @Test
        @DisplayName("unfreezing restores sending")
        void unfreezeRestoresSending() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 5_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/freeze")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/accounts/" + accountId + "/unfreeze")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("ACTIVE")));

            withdraw(token, accountId, 1_000L);

            assertThat(ledgerBalanceOf(accountId)).isEqualTo(4_000L);
        }

        @Test
        @DisplayName("an account holding money cannot be closed")
        void cannotCloseWithBalance() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/close")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isConflict());

            mockMvc.perform(get("/accounts/" + accountId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(jsonPath("$.status", is("ACTIVE")));
        }

        @Test
        @DisplayName("an emptied account closes, keeps its history, and cannot be reopened")
        void closesWhenEmptied() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);
            withdraw(token, accountId, 1_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/close")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status", is("CLOSED")));

            // The movements remain readable after closing.
            mockMvc.perform(get("/accounts/" + accountId + "/transactions")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(2)));

            mockMvc.perform(post("/accounts/" + accountId + "/unfreeze")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isConflict());

            mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"amount": 100}"""))
                    .andExpect(status().isConflict());
        }

        @Test
        @DisplayName("renaming changes the name and nothing else")
        void renamesAccount() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");
            deposit(token, accountId, 1_000L);

            mockMvc.perform(post("/accounts/" + accountId + "/rename")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "Bills"}"""))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name", is("Bills")))
                    .andExpect(jsonPath("$.balance", is("10.00")))
                    .andExpect(jsonPath("$.status", is("ACTIVE")));
        }

        @Test
        @DisplayName("rejects a blank name")
        void rejectsBlankName() throws Exception {
            String token = registerAndLogin("ada@example.com");
            String accountId = openAccount(token, "AZN");

            mockMvc.perform(post("/accounts/" + accountId + "/rename")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name": "   "}"""))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("an account opened without a name is named after its currency")
        void defaultsNameToCurrency() throws Exception {
            String token = registerAndLogin("ada@example.com");

            mockMvc.perform(post("/accounts/create")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"currency": "USD"}"""))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name", is("USD account")))
                    .andExpect(jsonPath("$.balance", is("0.00")));
        }
    }

    // --- helpers --------------------------------------------------------------------------

    private String registerAndLogin(String email) throws Exception {
        mockMvc.perform(post("/customers/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "Ada",
                                  "lastName": "Lovelace",
                                  "email": "%s",
                                  "phoneNumber": "+994501234567",
                                  "rawPassword": "%s"
                                }
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/customers/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private String openAccount(String token, String currency) throws Exception {
        MvcResult result = mockMvc.perform(post("/accounts/create")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency": "%s", "name": "Spending"}""".formatted(currency)))
                .andExpect(status().isOk())
                .andReturn();

        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private void deposit(String token, String accountId, long amount) throws Exception {
        mockMvc.perform(post("/accounts/" + accountId + "/deposit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": %d}""".formatted(amount)))
                .andExpect(status().isOk());
    }

    private void withdraw(String token, String accountId, long amount) throws Exception {
        mockMvc.perform(post("/accounts/" + accountId + "/withdraw")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": %d}""".formatted(amount)))
                .andExpect(status().isOk());
    }

    private void transfer(String token, String source, String destination, long amount)
            throws Exception {
        mockMvc.perform(post("/accounts/" + source + "/transfer")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"destinationAccountId": "%s", "amount": %d}"""
                                .formatted(destination, amount)))
                .andExpect(status().isOk());
    }

    /** The balance straight from the entries, bypassing the application entirely. */
    private long ledgerBalanceOf(String accountId) {
        Long balance = jdbcTemplate.queryForObject("""
                        SELECT COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE -amount END), 0)
                        FROM ledger_entries WHERE account_id = ?::uuid
                        """,
                Long.class, accountId);
        return balance == null ? 0L : balance;
    }

    private int entryCountFor(String accountId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM ledger_entries WHERE account_id = ?::uuid",
                Integer.class, accountId);
        return count == null ? 0 : count;
    }

    /**
     * The ledger's defining property: no transaction creates or destroys money.
     *
     * <p>Asserted against the database rather than the aggregate, so it would still catch a
     * single entry written by a migration, a repair script, or a future code path that bypasses
     * {@code LedgerTransaction}.
     */
    private void assertEveryTransactionBalances() {
        Integer unbalanced = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT transaction_id
                    FROM ledger_entries
                    GROUP BY transaction_id
                    HAVING SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE -amount END) <> 0
                ) AS unbalanced
                """, Integer.class);

        assertThat(unbalanced)
                .as("every ledger transaction must sum to zero")
                .isZero();
    }
}
