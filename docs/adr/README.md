# Architecture Decision Records

An ADR records a decision that was expensive to make and would be expensive to reverse, together
with the reasoning and the alternatives that were rejected. The reasoning is the point: a decision
without it cannot be revisited later, only re-argued from scratch.

Write one when a change affects how modules relate, what the data model means, how the system
behaves under failure, or what the API guarantees. Do not write one for a library version bump, a
refactor that preserves behaviour, or a decision that can be reversed in an afternoon.

## Conventions

* Filename: `NNNN-kebab-case-title.md`, numbered sequentially and never reused.
* An ADR is never edited to say something different once accepted. It is **superseded** by a new
  one, and its own status line is updated to point forward.
* Status is one of **Accepted**, **Superseded by ADR-NNNN**, or **Rejected**.
* Start from [`template.md`](template.md).

## Index

| # | Title | Status | Date |
|---|---|---|---|
| [0001](0001-use-modular-monolith.md) | Use a modular monolith architecture | Accepted | 2026-07-21 |
| [0002](0002-module-communication-boundaries.md) | Module communication boundaries | Superseded by ADR-0004 | 2026-07-28 |
| [0003](0003-wallet-ownership-and-currency-model.md) | Wallet ownership and currency model | Superseded by ADR-0007 | 2026-08-15 |
| [0004](0004-package-structure.md) | Package structure and module boundaries | Accepted | 2026-09-09 |
| [0005](0005-structured-logging-and-correlation-ids.md) | Structured logging and correlation IDs | Accepted | 2026-10-21 |
| [0006](0006-api-error-contract-and-authorization-placement.md) | API error contract and where authorization decisions live | Accepted | 2026-10-21 |
| [0007](0007-double-entry-ledger-as-the-source-of-balances.md) | A double-entry ledger as the source of balances | Accepted | 2026-12-15 |
| [0008](0008-idempotent-money-operations.md) | Idempotency keys on money operations | Accepted | 2026-12-15 |

## Outstanding

Nothing. The ADR-0003 discrepancy recorded here — the repository stating two different domain
models, one in the ADR and another in the code — was settled by [ADR-0007](0007-double-entry-ledger-as-the-source-of-balances.md),
which supersedes it and accepts the implemented model: a customer owns accounts directly, one per
currency, with no wallet aggregate.
