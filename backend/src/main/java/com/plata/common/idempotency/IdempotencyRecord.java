package com.plata.common.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;

/**
 * A claim on one client-supplied idempotency key, and the answer that key produced.
 *
 * <p>The row is written before the operation runs and completed after it succeeds, so its state
 * says which of three things is true: no row means the operation has never been attempted, an
 * incomplete row means an attempt is in flight, and a complete row means the answer is known and
 * should be replayed rather than recomputed.
 */
@Entity
@Getter
@Table(name = "idempotency_keys")
public class IdempotencyRecord {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    /** Which endpoint claimed the key, e.g. {@code deposit}. Diagnostics only. */
    @Column(nullable = false, length = 64)
    private String operation;

    /**
     * A hash of the request this key was first used for.
     *
     * <p>Stored so that the same key arriving with a different payload can be rejected. Without
     * it, a client whose key generation is broken would be handed the wrong stored response and
     * would believe a payment it never made had succeeded.
     */
    @Column(name = "request_fingerprint", nullable = false, length = 64)
    private String requestFingerprint;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", columnDefinition = "text")
    private String responseBody;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected IdempotencyRecord() {
        // for JPA
    }

    static IdempotencyRecord claim(
            UUID customerId, String idempotencyKey, String operation, String requestFingerprint) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.customerId = customerId;
        record.idempotencyKey = idempotencyKey;
        record.operation = operation;
        record.requestFingerprint = requestFingerprint;
        return record;
    }

    void complete(int responseStatus, String responseBody) {
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
        this.completedAt = Instant.now();
    }

    /** Whether the operation behind this key finished and its answer can be replayed. */
    public boolean isComplete() {
        return completedAt != null;
    }

    boolean matches(String fingerprint) {
        return requestFingerprint.equals(fingerprint);
    }
}
