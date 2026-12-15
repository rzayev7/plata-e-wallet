-- A name a customer chooses, so that three accounts are distinguishable by
-- something other than their UUID.
--
-- Backfilled from the currency rather than left null, because the column is
-- NOT NULL and every existing account needs an answer. "AZN account" is dull
-- but it is what the UI was already showing.

ALTER TABLE accounts
    ADD COLUMN name VARCHAR(60);

UPDATE accounts
SET name = currency || CASE WHEN type = 'SYSTEM' THEN ' system account' ELSE ' account' END
WHERE name IS NULL;

ALTER TABLE accounts
    ALTER COLUMN name SET NOT NULL;

ALTER TABLE accounts
    ADD CONSTRAINT ck_account_name_not_blank
        CHECK (length(btrim(name)) > 0);
