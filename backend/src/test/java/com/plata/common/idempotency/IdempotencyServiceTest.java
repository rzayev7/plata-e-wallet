package com.plata.common.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * What a client is promised: send the same key twice and the operation runs once.
 *
 * <p>The claim store is mocked here so each case can set up a specific prior state — no claim, a
 * finished claim, a claim still in flight. The store's own behaviour against a real unique
 * constraint is covered by the integration tests.
 */
@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final String KEY = "11111111-2222-3333-4444-555555555555";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private IdempotencyClaimStore claimStore;

    private IdempotencyService idempotencyService;

    /** Stands in for a money-movement response. */
    private record Response(String accountId, long balance) {
    }

    @BeforeEach
    void setUp() {
        idempotencyService = new IdempotencyService(claimStore, objectMapper);
    }

    @Test
    @DisplayName("the first call runs the operation and stores its response")
    void firstCallRunsOperation() {
        IdempotencyRecord record = claimed();
        when(claimStore.claim(eq(CUSTOMER), eq(KEY), eq("deposit"), anyString()))
                .thenReturn(new IdempotencyClaimStore.Claim(record, true));

        Response response = idempotencyService.execute(
                CUSTOMER, KEY, "deposit", request(100L), Response.class,
                () -> new Response("acc", 100L));

        assertThat(response).isEqualTo(new Response("acc", 100L));
        verify(claimStore).complete(eq(record.getId()), anyInt(), anyString());
    }

    @Test
    @DisplayName("a retry with the same key returns the stored response without running again")
    void retryReplaysStoredResponse() throws Exception {
        IdempotencyRecord record = claimed();
        record.complete(200, objectMapper.writeValueAsString(new Response("acc", 100L)));

        when(claimStore.claim(eq(CUSTOMER), eq(KEY), eq("deposit"), anyString()))
                .thenReturn(new IdempotencyClaimStore.Claim(record, false));

        AtomicInteger timesRun = new AtomicInteger();
        Response response = idempotencyService.execute(
                CUSTOMER, KEY, "deposit", request(100L), Response.class,
                () -> {
                    timesRun.incrementAndGet();
                    return new Response("acc", 200L);
                });

        assertThat(timesRun)
                .as("the money must not move a second time")
                .hasValue(0);
        assertThat(response)
                .as("the caller sees the first attempt's answer, not a fresh one")
                .isEqualTo(new Response("acc", 100L));
    }

    @Test
    @DisplayName("a key still in flight is refused rather than run concurrently")
    void inFlightKeyIsRefused() {
        IdempotencyRecord record = claimed();
        when(claimStore.claim(eq(CUSTOMER), eq(KEY), eq("deposit"), anyString()))
                .thenReturn(new IdempotencyClaimStore.Claim(record, false));

        AtomicInteger timesRun = new AtomicInteger();

        assertThatThrownBy(() -> idempotencyService.execute(
                CUSTOMER, KEY, "deposit", request(100L), Response.class,
                () -> {
                    timesRun.incrementAndGet();
                    return new Response("acc", 100L);
                }))
                .isInstanceOf(OperationInProgressException.class);

        assertThat(timesRun).hasValue(0);
    }

    @Test
    @DisplayName("the same key with a different request is rejected")
    void differentRequestUnderSameKeyIsRejected() {
        // The record below was claimed for a 100 deposit; this call asks for 5000 under the same
        // key. Replaying the stored answer would tell the client a payment succeeded that never
        // happened.
        IdempotencyRecord record = IdempotencyRecord.claim(
                CUSTOMER, KEY, "deposit", "a-fingerprint-from-a-different-request");

        when(claimStore.claim(eq(CUSTOMER), eq(KEY), eq("deposit"), anyString()))
                .thenReturn(new IdempotencyClaimStore.Claim(record, false));

        assertThatThrownBy(() -> idempotencyService.execute(
                CUSTOMER, KEY, "deposit", request(5_000L), Response.class,
                () -> new Response("acc", 5_000L)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    @DisplayName("a failed operation gives the key back so the retry can work")
    void failureReleasesTheKey() {
        IdempotencyRecord record = claimed();
        when(claimStore.claim(eq(CUSTOMER), eq(KEY), eq("deposit"), anyString()))
                .thenReturn(new IdempotencyClaimStore.Claim(record, true));

        assertThatThrownBy(() -> idempotencyService.execute(
                CUSTOMER, KEY, "deposit", request(100L), Response.class,
                () -> {
                    throw new IllegalStateException("the account was frozen");
                }))
                .isInstanceOf(IllegalStateException.class);

        verify(claimStore).release(record.getId());
        verify(claimStore, never()).complete(any(), anyInt(), anyString());
    }

    @Test
    @DisplayName("without a key the operation simply runs, with no claim taken")
    void noKeyMeansNoGuarantee() {
        AtomicInteger timesRun = new AtomicInteger();

        for (String noKey : new String[] {null, "", "   "}) {
            idempotencyService.execute(
                    CUSTOMER, noKey, "deposit", request(100L), Response.class,
                    () -> new Response("acc", timesRun.incrementAndGet()));
        }

        assertThat(timesRun)
                .as("opting out means every call runs")
                .hasValue(3);
        verify(claimStore, never()).claim(any(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("a key longer than the column allows is refused before anything runs")
    void refusesOverlongKey() {
        String tooLong = "k".repeat(IdempotencyService.MAX_KEY_LENGTH + 1);

        assertThatThrownBy(() -> idempotencyService.execute(
                CUSTOMER, tooLong, "deposit", request(100L), Response.class,
                () -> new Response("acc", 100L)))
                .isInstanceOf(IllegalArgumentException.class);

        verify(claimStore, never()).claim(any(), anyString(), anyString(), anyString());
    }

    /**
     * A claim whose fingerprint matches {@link #request}, so that fingerprint checking is not
     * what fails in the tests that are about something else.
     */
    private IdempotencyRecord claimed() {
        return IdempotencyRecord.claim(CUSTOMER, KEY, "deposit", fingerprintOf(request(100L)));
    }

    private record DepositRequest(long amount, String reference) {
    }

    private static DepositRequest request(long amount) {
        return new DepositRequest(amount, "Payday");
    }

    /** Recomputes what the service would hash, so the stub records agree with it. */
    private String fingerprintOf(Object request) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsBytes(request));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
