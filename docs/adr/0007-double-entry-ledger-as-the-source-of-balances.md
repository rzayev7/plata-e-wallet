# ADR-0007: A double-entry ledger as the source of balances

**Status:** Accepted

**Date:** December 15, 2026

**Supersedes:** ADR-0003 — Wallet ownership and currency model

---

# Context

Two things forced this decision at the same time.

**The stored balance was always meant to be temporary.** Migration V5 removed `accounts.balance`;
V7 put it back with a comment saying so explicitly:

> V5 removed this column on purpose. It comes back as a deliberate intermediate step: build the
> simple version first, then replace it with a double-entry ledger and see for yourself what the
> ledger buys. The ledger migration will drop this column again.

The simple version was duly built, and what it bought was visible: `Account.deposit()` and
`Account.withdraw()` mutated a number, and nothing anywhere could tell you how that number came
to be. Transfers were recorded in a `transfer` table that no code ever read — `TransferRepository`
had no query methods and no endpoint exposed one — so deposits and withdrawals left no trace at
all. The balance was an assertion, not a conclusion.

**ADR-0003 no longer described the code, and the ADR index said so.** Its outstanding note read:

> This needs an ADR superseding 0003 before Phase 3 builds a ledger on top of either.

ADR-0003 decided that a customer may own many wallets with currency on the wallet. Migration V6
had already implemented something else — accounts owned directly by a customer, one per currency,
with no wallet at all — and had added the `SYSTEM` account type described as "the counterparty for
money entering and leaving the platform", while creating no such accounts. The repository has
therefore been stating two different domain models, and a ledger has to be built on one of them.

---

# Decision

**1. The ledger is the only record of money movement, and balances are derived from it.**

A movement is one `ledger_transactions` row holding two or more `ledger_entries`, whose signed
amounts sum to zero. An account's balance is `SUM(credit) - SUM(debit)` over its entries.
`accounts.balance` is dropped, and with it the possibility of a balance that disagrees with its
own history.

**2. Entries are immutable, and so is the history.**

`LedgerEntry` has no setters and no update path. A mistake is corrected by posting a further
transaction that offsets it, not by editing the original — which is what a real ledger does and
what leaves the mistake visible afterwards.

**3. `SYSTEM` accounts are the counterparty for money entering and leaving the platform.**

Migration V6 defined them; V11 finally creates one per currency. A deposit credits the customer
and debits `SYSTEM`; a withdrawal does the reverse. A `SYSTEM` balance is therefore large and
negative, being the mirror of all customer money, and is exempt from the insufficient-funds rule.
Customers cannot name one as a transfer destination.

**4. `CREDIT` means the balance went up.**

This is the customer's meaning, not the bookkeeper's. In formal double-entry a customer deposit
credits a liability, so the signs are reversed. Everyone reading this codebase is looking at it
from the wallet side, and a ledger whose "credit" made balances fall would be misread every time.
The trade is deliberate: correctness of understanding over fidelity to accounting convention.

**5. Money movements take a pessimistic row lock on the accounts involved.**

This replaces what `@Version` was doing, and it is the direct consequence of decision 1. With a
stored balance, two concurrent withdrawals both wrote one column and the second lost the version
check. A derived balance is never written, so there is no column to collide on: both could read a
sufficient balance, both append entries, and both commit, leaving the account overdrawn with a
ledger that balances perfectly. The lock makes read-check-append serial per account. Locks are
taken in ascending account id order, so two opposing transfers between the same pair cannot
deadlock. `@Version` stays for the lifecycle operations, which do still write the row.

**6. ADR-0003 is superseded.** The implemented model stands: a customer owns accounts directly,
one per currency, and there is no wallet aggregate. The `wallets` table was dropped by V6.

**7. `GET /transfers` is withdrawn, superseded by `GET /accounts/{id}/transactions`.**

The transfer module — its controller, service and `TransferResponseDto` — is removed along with
the `transfer` table it read. `GET /transfers` answered a narrower version of the same question:
it listed transfers only, because deposits and withdrawals were never recorded anywhere, and it
returned them per customer rather than per account. The ledger endpoint lists every movement,
expressed from the point of view of the account being read, which is what a statement is.

This withdraws a published route. It is accepted because the route is days old, the frontend
never called it, and keeping it would mean either retaining the duplicate `transfer` table or
reimplementing it over the ledger as a second, less informative view of the same rows.

The `spring.data.web.pageable.max-page-size` setting added for it is removed too: no controller
takes a `Pageable`, so it had stopped doing anything, and a setting that appears to cap page size
while having no effect is worse than no setting. The cap now lives on the endpoint, as
`@Max(100)`.

---

# What was considered instead

**Keeping the stored balance beside the ledger, as a cache.** Rejected for now. It would make
balance reads a single column lookup and restore `@Version` as the concurrency guard, but it
reintroduces exactly one thing: two sources of truth that can disagree. The reason for building a
ledger is to remove that. Caching is a Phase 6 concern, and when it arrives it should be a cache
that is understood to be one — invalidated and rebuildable — not a second authority.

**Deriving balances without locking, catching overdrafts afterwards.** Rejected. A ledger that
has to be audited for overdrafts after the fact is not enforcing the rule, and the correction
would be a second movement reversing a customer's payment.

---

# Consequences

## Positive

* A balance can always be explained. Every movement that produced it is listed, with a direction
  and a counterparty.
* The accounting invariant is held by the aggregate, not by convention: `LedgerTransaction` will
  not construct an unbalanced transaction, so no caller can write one.
* Transaction history became possible, and the `/accounts/{id}/transactions` endpoint the
  frontend had been waiting on now exists.
* Deposits and withdrawals are recorded at all, which they previously were not.
* An account can be closed safely, because "is this account empty" is now a question with a
  reliable answer.

## Negative

* A balance read is an aggregate query rather than a column read. Fine at this size; it is a
  known candidate for Phase 6, and the index on `(account_id, created_at DESC)` is there for it.
* Row locks mean concurrent movements on one account queue instead of failing. That is the
  intended behaviour, but a slow transaction now blocks others on the same account rather than
  just losing a version check.
* The ledger only ever grows. Nothing archives it yet.
* Migration V11 replays the old `transfer` rows into the ledger and folds everything it cannot
  account for into one `OPENING_ADJUSTMENT` per account, so balances survive exactly. Those
  adjustments are honest about being a migration artefact, but they are not real history: the
  deposits and withdrawals that produced them were never recorded and cannot be recovered.

---

# Review

Revisit this decision if:

* Balance reads become a measured bottleneck — at which point add a cache, deliberately, rather
  than another authoritative column.
* A movement needs more than two entries (fees, splits, foreign exchange). The aggregate already
  supports more; only the factory methods assume two.
* Lock contention on a single hot account becomes a real problem, which would point at queueing
  movements rather than at loosening the guarantee.
