package com.plata.common.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Runs an operation at most once per client-supplied key.
 *
 * <p>Wrap a money movement in {@link #execute} and a client may safely retry it. The first call
 * runs the operation and stores its response; later calls with the same key return that stored
 * response without touching an account.
 *
 * <p>Deliberately not an HTTP filter or an {@code @Idempotent} annotation. A filter would have to
 * buffer and replay the servlet response, and would sit outside the transaction that makes the
 * guarantee meaningful. Here the claim, the money and the stored answer are governed by the same
 * transaction boundary, and the code reads in the order it happens.
 */
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    /** Mirrors the column width in migration V12. */
    public static final int MAX_KEY_LENGTH = 128;

    private static final int REPLAYED_STATUS = 200;

    private final IdempotencyClaimStore claimStore;
    private final ObjectMapper objectMapper;

    /**
     * Executes {@code operation} unless this key has already produced an answer.
     *
     * <p>Must be called inside a transaction — {@link IdempotencyClaimStore#complete} is
     * {@code MANDATORY}, so an attempt to use this outside one fails rather than quietly giving
     * up the guarantee.
     *
     * @param customerId  the caller; keys are scoped per customer
     * @param key         the client's key, or {@code null} to run without any guarantee
     * @param operationName short label stored with the claim, for diagnostics
     * @param request     the request payload, hashed to detect a key reused for something else
     * @param responseType the type to deserialize a replayed response into
     * @param operation   the work to do, run only on the first call
     * @throws IdempotencyKeyReusedException if the key was first used for a different request
     * @throws OperationInProgressException  if another attempt holds the key right now
     */
    public <T> T execute(
            UUID customerId,
            String key,
            String operationName,
            Object request,
            Class<T> responseType,
            Supplier<T> operation) {

        // No key means the caller has opted out. Honoured rather than rejected: a balance-neutral
        // retry is the client's risk to take, and forcing a key on every caller would make the
        // API harder to use than the problem warrants.
        if (key == null || key.isBlank()) {
            return operation.get();
        }

        String normalizedKey = key.trim();
        if (normalizedKey.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency key must be at most " + MAX_KEY_LENGTH + " characters");
        }

        String fingerprint = fingerprintOf(request);
        IdempotencyClaimStore.Claim claim =
                claimStore.claim(customerId, normalizedKey, operationName, fingerprint);

        if (!claim.record().matches(fingerprint)) {
            throw new IdempotencyKeyReusedException(normalizedKey);
        }

        if (!claim.fresh()) {
            if (!claim.record().isComplete()) {
                // Either a concurrent attempt is still running, or one died after claiming the
                // key and before finishing. Both mean this request must not run the operation:
                // the first case would double-spend, and in the second the money may already
                // have moved.
                throw new OperationInProgressException(normalizedKey);
            }
            log.info("Replaying stored response for idempotency key {}", normalizedKey);
            return replay(claim.record(), responseType);
        }

        try {
            T response = operation.get();
            claimStore.complete(claim.record().getId(), REPLAYED_STATUS, serialize(response));
            return response;
        } catch (RuntimeException failure) {
            // The operation's own transaction is rolling back, so the money has not moved. Give
            // the key back, otherwise the retry this whole mechanism exists to permit would be
            // answered with "already in progress" forever.
            claimStore.release(claim.record().getId());
            throw failure;
        }
    }

    private <T> T replay(IdempotencyRecord record, Class<T> responseType) {
        try {
            return objectMapper.readValue(record.getResponseBody(), responseType);
        } catch (JsonProcessingException e) {
            // The stored body was written by this application, so this means the response shape
            // changed under a key that is still live. Failing is right: returning a half-parsed
            // answer about money would be worse.
            throw new IllegalStateException(
                    "Stored idempotent response for key '" + record.getIdempotencyKey()
                            + "' can no longer be read as " + responseType.getSimpleName(), e);
        }
    }

    private String serialize(Object response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store idempotent response", e);
        }
    }

    /**
     * A SHA-256 of the serialized request.
     *
     * <p>Hashed rather than stored verbatim so the table holds no amounts or account ids: the
     * only question ever asked of it is "is this the same request as before", and a hash answers
     * that without keeping a second copy of every payment in a second place.
     */
    private String fingerprintOf(Object request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(serialize(request).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JVM", e);
        }
    }
}
