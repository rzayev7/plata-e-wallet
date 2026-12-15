-- Idempotency keys for money operations.
--
-- A client that sends a deposit, withdrawal or transfer and never sees the
-- response cannot know whether the money moved. Without a key its only options
-- are to retry and risk paying twice, or to do nothing and risk not paying at
-- all. With one, the retry is free: the second request returns the first
-- request's answer and moves no money.
--
-- The unique constraint is the whole mechanism. Two concurrent requests
-- carrying the same key both try to insert; exactly one succeeds, and the loser
-- is told the operation is already in progress rather than being allowed to
-- run a second time.
--
-- The fingerprint catches a different mistake: the same key reused for a
-- genuinely different request, which means the client's key generation is
-- broken and must be reported rather than silently answered with the wrong
-- stored response.

CREATE TABLE idempotency_keys
(
    id                  UUID PRIMARY KEY,
    customer_id         UUID                     NOT NULL,
    idempotency_key     VARCHAR(128)             NOT NULL,
    operation           VARCHAR(64)              NOT NULL,
    request_fingerprint VARCHAR(64)              NOT NULL,
    response_status     INTEGER,
    response_body       TEXT,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at        TIMESTAMP WITH TIME ZONE,

    CONSTRAINT fk_idempotency_key_customer
        FOREIGN KEY (customer_id)
            REFERENCES customers (id),

    -- Scoped per customer: one customer's choice of key cannot collide with
    -- another's, and cannot be used to discover that another's exists.
    CONSTRAINT uq_idempotency_customer_key
        UNIQUE (customer_id, idempotency_key)
);

-- Reclaiming expired keys scans by age.
CREATE INDEX idx_idempotency_keys_created_at
    ON idempotency_keys (created_at);
