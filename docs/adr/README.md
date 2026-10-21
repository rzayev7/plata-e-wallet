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
| [0003](0003-wallet-ownership-and-currency-model.md) | Wallet ownership and currency model | Accepted — **but see note below** | 2026-08-15 |
| [0004](0004-package-structure.md) | Package structure and module boundaries | Accepted | 2026-09-09 |
| [0005](0005-structured-logging-and-correlation-ids.md) | Structured logging and correlation IDs | Accepted | 2026-10-21 |
| [0006](0006-api-error-contract-and-authorization-placement.md) | API error contract and where authorization decisions live | Accepted | 2026-10-21 |

## Outstanding

**ADR-0003 no longer describes the code.** It decides that a customer may own many wallets and
that currency lives on the wallet. The implementation instead gives each customer exactly one
wallet (`Wallet.customer` is `@OneToOne` with a unique constraint) and puts currency on a child
`Account`, one per currency per wallet. The implemented model is the more conventional one, but
the ADR is still marked Accepted, so the repository currently states two different domain models.
This needs an ADR superseding 0003 before Phase 3 builds a ledger on top of either.
