-- A double-entry ledger, and the end of the stored balance.
--
-- V7 added accounts.balance as a deliberate intermediate step and said this
-- migration would take it away again. It does. From here a balance is not a
-- number someone remembered to update; it is the sum of the entries written
-- against the account, and it cannot drift from the history that produced it.
--
-- Every money movement becomes one transaction holding two or more entries
-- whose debits and credits sum to zero. Money entering or leaving the platform
-- is balanced against the SYSTEM account for that currency, which V6 already
-- described as "the counterparty for money entering and leaving the platform".
--
-- Amounts are always positive. Direction, not sign, says which way money moved.

CREATE TABLE ledger_transactions
(
    id         UUID PRIMARY KEY,
    type       VARCHAR(32)              NOT NULL,
    currency   VARCHAR(3)               NOT NULL,
    amount     BIGINT                   NOT NULL,
    reference  VARCHAR(140),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT ck_ledger_transaction_amount_positive
        CHECK (amount > 0),

    CONSTRAINT ck_ledger_transaction_type
        CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'OPENING_ADJUSTMENT'))
);

CREATE TABLE ledger_entries
(
    id             UUID PRIMARY KEY,
    transaction_id UUID                     NOT NULL,
    account_id     UUID                     NOT NULL,
    direction      VARCHAR(6)               NOT NULL,
    amount         BIGINT                   NOT NULL,
    currency       VARCHAR(3)               NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_ledger_entry_transaction
        FOREIGN KEY (transaction_id)
            REFERENCES ledger_transactions (id),

    CONSTRAINT fk_ledger_entry_account
        FOREIGN KEY (account_id)
            REFERENCES accounts (id),

    CONSTRAINT ck_ledger_entry_amount_positive
        CHECK (amount > 0),

    CONSTRAINT ck_ledger_entry_direction
        CHECK (direction IN ('DEBIT', 'CREDIT'))
);

-- Balance and history are both read per account, newest first.
CREATE INDEX idx_ledger_entries_account_created
    ON ledger_entries (account_id, created_at DESC);

-- Reading a transaction's other side (the counterparty) joins on this.
CREATE INDEX idx_ledger_entries_transaction
    ON ledger_entries (transaction_id);


-- ---------------------------------------------------------------------------
-- The SYSTEM counterparty, one account per currency.
--
-- V6 constrained a SYSTEM account to have no owner and declared a unique index
-- allowing exactly one per currency, but never created any. Deposits and
-- withdrawals need them to have something to balance against.
-- ---------------------------------------------------------------------------

INSERT INTO accounts (id, currency, status, version, type, owner_id, balance)
SELECT gen_random_uuid(), seeded.currency, 'ACTIVE', 0, 'SYSTEM', NULL, 0
FROM (VALUES ('AZN'), ('USD'), ('EUR')) AS seeded(currency)
WHERE NOT EXISTS (SELECT 1
                  FROM accounts existing
                  WHERE existing.type = 'SYSTEM'
                    AND existing.currency = seeded.currency);


-- ---------------------------------------------------------------------------
-- Carry the existing state into the ledger.
--
-- Transfers already have a record of their own, so they are replayed as real
-- TRANSFER transactions rather than being flattened into the opening balance —
-- the history survives the migration. Each keeps its original id, so a transfer
-- that was already reported to a client is still findable under that id.
-- ---------------------------------------------------------------------------

INSERT INTO ledger_transactions (id, type, currency, amount, reference, created_at)
SELECT t.id,
       'TRANSFER',
       source.currency,
       t.transfer_amount,
       'Migrated from the transfer table',
       t.created_at
FROM transfer t
         JOIN accounts source ON source.id = t.from_which_account_id;

INSERT INTO ledger_entries (id, transaction_id, account_id, direction, amount, currency, created_at)
SELECT gen_random_uuid(), t.id, t.from_which_account_id, 'DEBIT', t.transfer_amount, source.currency, t.created_at
FROM transfer t
         JOIN accounts source ON source.id = t.from_which_account_id
UNION ALL
SELECT gen_random_uuid(), t.id, t.to_which_account_id, 'CREDIT', t.transfer_amount, destination.currency, t.created_at
FROM transfer t
         JOIN accounts destination ON destination.id = t.to_which_account_id;


-- Whatever the replayed transfers do not account for is the net effect of
-- deposits and withdrawals, which were never recorded anywhere. That remainder
-- becomes one OPENING_ADJUSTMENT per account, so that every balance after this
-- migration equals the balance before it. The adjustment can be negative — an
-- account that received a transfer and then withdrew it holds less than its
-- transfers imply — so direction is chosen from the sign.
CREATE TEMPORARY TABLE opening_adjustments ON COMMIT DROP AS
SELECT gen_random_uuid() AS transaction_id,
       a.id              AS account_id,
       a.currency        AS currency,
       a.balance - COALESCE((SELECT SUM(e.amount * CASE WHEN e.direction = 'CREDIT' THEN 1 ELSE -1 END)
                             FROM ledger_entries e
                             WHERE e.account_id = a.id), 0) AS delta
FROM accounts a
WHERE a.type = 'CUSTOMER';

DELETE FROM opening_adjustments WHERE delta = 0;

INSERT INTO ledger_transactions (id, type, currency, amount, reference, created_at)
SELECT transaction_id,
       'OPENING_ADJUSTMENT',
       currency,
       abs(delta),
       'Opening balance carried over from accounts.balance',
       now()
FROM opening_adjustments;

INSERT INTO ledger_entries (id, transaction_id, account_id, direction, amount, currency, created_at)
SELECT gen_random_uuid(),
       o.transaction_id,
       o.account_id,
       CASE WHEN o.delta > 0 THEN 'CREDIT' ELSE 'DEBIT' END,
       abs(o.delta),
       o.currency,
       now()
FROM opening_adjustments o
UNION ALL
SELECT gen_random_uuid(),
       o.transaction_id,
       system_account.id,
       CASE WHEN o.delta > 0 THEN 'DEBIT' ELSE 'CREDIT' END,
       abs(o.delta),
       o.currency,
       now()
FROM opening_adjustments o
         JOIN accounts system_account
              ON system_account.type = 'SYSTEM'
                  AND system_account.currency = o.currency;


-- ---------------------------------------------------------------------------
-- Retire what the ledger replaces.
--
-- The transfer table's rows are now ledger transactions carrying the same ids,
-- and the balance column is now derived, so both would only be able to disagree
-- with the ledger from here on.
-- ---------------------------------------------------------------------------

DROP TABLE transfer;

ALTER TABLE accounts
    DROP COLUMN balance;
