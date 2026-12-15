package com.plata.common.idempotency;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Claims keys in their own transaction, separate from the operation they guard.
 *
 * <p>This separation is the whole reason the class exists. If the claim were written in the same
 * transaction as the money movement, it would stay invisible to everyone else until that
 * transaction committed, so two concurrent requests carrying one key would both get as far as
 * moving money and only collide at commit. Committing the claim first makes the second request
 * see it immediately and stop before touching an account.
 *
 * <p>A separate class rather than self-injection: {@code REQUIRES_NEW} is applied by the
 * transactional proxy, and a method calling another method on {@code this} bypasses the proxy
 * entirely — the annotation would be silently ignored.
 */
@Component
@RequiredArgsConstructor
class IdempotencyClaimStore {

    private final IdempotencyRecordRepository repository;

    /**
     * Reserves the key, or reports who already holds it.
     *
     * @return the claim this call created, or the existing record if the key was taken
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    Claim claim(UUID customerId, String key, String operation, String fingerprint) {
        Optional<IdempotencyRecord> existing = repository.findByCustomerIdAndIdempotencyKey(customerId, key);
        if (existing.isPresent()) {
            return new Claim(existing.get(), false);
        }

        try {
            IdempotencyRecord created =
                    repository.saveAndFlush(IdempotencyRecord.claim(customerId, key, operation, fingerprint));
            return new Claim(created, true);
        } catch (DataIntegrityViolationException raced) {
            // Another request inserted the same key between the read above and this write. The
            // unique constraint is what decides the winner; this request is the loser and must
            // defer to whatever that one recorded.
            return repository.findByCustomerIdAndIdempotencyKey(customerId, key)
                    .map(record -> new Claim(record, false))
                    .orElseThrow(() -> raced);
        }
    }

    /**
     * Gives the key back, so a failed attempt does not block the retry it is supposed to enable.
     *
     * <p>{@code REQUIRES_NEW} again, because this runs while the operation's own transaction is
     * being rolled back: anything enlisted in that transaction would be rolled back with it.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void release(UUID recordId) {
        repository.deleteById(recordId);
    }

    /**
     * Records the answer. Runs in the caller's transaction on purpose, so the stored response
     * commits together with the money it describes — never one without the other.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void complete(UUID recordId, int status, String body) {
        repository.findById(recordId).ifPresent(record -> record.complete(status, body));
    }

    /** A claim, and whether this caller is the one that created it. */
    record Claim(IdempotencyRecord record, boolean fresh) {
    }
}
