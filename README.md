# Plata

> A production-grade digital wallet platform built to explore modern backend engineering.

## Overview

Plata is a long-term software engineering project that demonstrates how a modern digital wallet platform can be designed and implemented using enterprise software engineering practices.

Rather than focusing on rapid feature development, Plata prioritizes correctness, maintainability, scalability, reliability, and clean architecture. The project serves as an engineering laboratory for learning how production-grade financial systems are designed, built, and evolved.

The platform is intentionally developed as if it were a real-world product while remaining independent of any banking institution or payment network.

---

## Purpose

The primary goal of Plata is educational.

This project is designed to bridge the gap between building CRUD applications and engineering complex backend systems.

Throughout its development, Plata explores topics such as:

* Domain-Driven Design (DDD)
* Clean Architecture
* Modular Monolith Architecture
* Event-Driven Architecture
* Transaction Management
* Concurrency
* Security
* API Design
* Database Design
* Distributed Systems
* Observability
* Performance Engineering
* Testing
* Infrastructure as Code

The software is the learning platform.

The real product is the engineering experience gained while building it.

---

## Features

### Version 1

* User Authentication & Authorization ✅
* User Management ✅
* Account Management ✅
* Double-Entry Ledger ✅
* Money Transfers ✅
* Transaction History ✅
* Idempotent Money Operations ✅
* Audit Logging
* Administrative APIs

### Planned Features

* Merchant Wallets
* QR Payments
* Payment Gateway Integrations
* Notifications
* Scheduled Transfers
* Fraud Detection
* Foreign Exchange
* Reporting
* Real-Time Analytics
* Distributed Services

---

## Architecture

Plata begins as a **Modular Monolith** designed with clear module boundaries and Clean Architecture principles.

As the project evolves, selected modules may be extracted into independent services when justified by real engineering requirements.

The architecture emphasizes:

* High cohesion
* Low coupling
* Explicit boundaries
* Testability
* Maintainability
* Incremental evolution

Architectural decisions are documented using Architecture Decision Records (ADRs).

---

## Technology Stack

### Backend

* Java 21
* Spring Boot
* Maven

### Database

* PostgreSQL
* Flyway

### Infrastructure

* Docker
* Docker Compose

### Testing

* JUnit 5
* Testcontainers

### Future Technologies

* Redis
* Kafka
* OpenTelemetry
* Kubernetes
* Terraform

New technologies are introduced only when they solve an actual engineering problem.

---

## Project Structure

```text
docs/
├── adr/
├── architecture/
├── domain/
├── product/
├── roadmap/
└── vision/

src/
├── main/
└── test/
```

---

## Engineering Principles

Plata follows several core principles throughout its development:

* Correctness before speed.
* Simplicity before complexity.
* Architecture evolves through incremental improvements.
* Business rules remain independent of frameworks.
* Every significant architectural decision is documented.
* Every feature includes automated tests.
* APIs are designed for long-term evolution.
* Infrastructure is reproducible.
* Production-ready practices are adopted whenever practical.

---

## API

All endpoints accept and return JSON. Authenticated endpoints expect `Authorization: Bearer <access token>`.

| Method | Path | Auth | Purpose |
|---|---|---|---|
| `POST` | `/customers/create` | — | Register. 201 on success, 409 on duplicate email, 400 on validation failure. |
| `POST` | `/customers/login` | — | Exchange credentials for an access token and a refresh token. |
| `POST` | `/customers/refresh` | refresh token in body | Rotate: returns a new pair and retires the presented token. |
| `POST` | `/customers/logout` | refresh token in body | Revoke the presented refresh token. 204 whether or not it existed. |
| `GET` | `/customers/me` | access token | The profile of the caller, taken from the token. |
| `GET` | `/customers` | access token, `ADMIN` | Administrative listing of all customers. |
| `POST` | `/accounts/create` | access token | Open an account in a currency. One per currency per customer. |
| `GET` | `/accounts` | access token | The caller's accounts, with balances. |
| `GET` | `/accounts/{id}` | access token | One account. |
| `GET` | `/accounts/{id}/transactions` | access token | Paged history, newest first. `?page=0&size=20`. |
| `POST` | `/accounts/{id}/deposit` | access token | Add money. Accepts `Idempotency-Key`. |
| `POST` | `/accounts/{id}/withdraw` | access token | Take money out. Accepts `Idempotency-Key`. |
| `POST` | `/accounts/{id}/transfer` | access token | Send to another account of the same currency. Accepts `Idempotency-Key`. |
| `POST` | `/accounts/{id}/freeze` | access token | Stop the account sending; it can still receive. |
| `POST` | `/accounts/{id}/unfreeze` | access token | Lift a freeze. |
| `POST` | `/accounts/{id}/close` | access token | Permanent, and only at a zero balance. |
| `POST` | `/accounts/{id}/rename` | access token | Change the display name. |

An account belonging to another customer is reported as `404`, never `403`: a `403` would confirm
that the id exists.

### Money

Amounts are **minor units** everywhere the API accepts or returns a number — `1050` is `10.50`.
The one exception is `balance` on an account, which is a major-unit **string** (`"10.50"`),
because a JSON number would be parsed into a float by most clients and `10.50` has no exact float
representation.

### The ledger

Balances are not stored. Every movement is a transaction holding two entries whose debits and
credits sum to zero, and an account's balance is the sum of its entries — so a balance can always
be explained by the movements that produced it, and cannot drift from them
([ADR-0007](docs/adr/0007-double-entry-ledger-as-the-source-of-balances.md)).

Money entering or leaving the platform is balanced against the `SYSTEM` account for that currency.
In history, `direction` is relative to the account being viewed: `CREDIT` raised its balance,
`DEBIT` lowered it. Deposits and withdrawals carry no counterparty, because the other side is the
platform itself.

Movements take a pessimistic row lock on the accounts involved, in ascending id order, so
concurrent transfers cannot overdraw an account or deadlock against each other.

### Idempotency

The three money endpoints accept an optional `Idempotency-Key` header. The first request under a
key runs and its response is stored; a retry under the same key returns that response and moves no
money, which makes a timed-out request safe to send again
([ADR-0008](docs/adr/0008-idempotent-money-operations.md)).

```bash
curl -X POST localhost:8080/accounts/$ACCOUNT/deposit \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" \
  -H 'Content-Type: application/json' \
  -d '{"amount": 10000, "reference": "Payday"}'
```

Reusing a key for a *different* payload is rejected with `409`, as is a request whose key is still
in flight — in both cases the client must not send the payment again under a fresh key.

Access tokens are HS256 JWTs valid for 15 minutes. Refresh tokens are opaque 256-bit random
values, stored only as a SHA-256 hash, valid for 30 days, and single-use — refreshing revokes the
token presented, so a replayed token is rejected.

### Error contract

Every failure, including those raised inside the security filter chain, returns the same shape
(see [ADR-0006](docs/adr/0006-api-error-contract-and-authorization-placement.md)):

```json
{
  "timestamp": "2026-10-21T08:17:36.357Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/customers/create",
  "fieldErrors": { "rawPassword": "must be between 12 and 72 characters" }
}
```

`fieldErrors` is present only for validation failures. Unexpected failures return a generic
message; the stack trace goes to the logs, retrievable by correlation ID.

### Logs

Logs are ECS-formatted JSON. Every line carries a `correlationId`, and lines produced while
handling an authenticated request also carry a `customerId`. An inbound `X-Correlation-Id` is
honoured and echoed on the response, so a reported failure can be traced to its log lines
([ADR-0005](docs/adr/0005-structured-logging-and-correlation-ids.md)).

To read them by hand during development:

```bash
./mvnw spring-boot:run | jq -r '"\(.log.level) \(.message)"'
```

---

## Running the tests

Integration tests run against a real PostgreSQL started by Testcontainers, so a Docker daemon
must be available. No environment variables are needed — the test JWT secret is supplied by the
test configuration.

```bash
./mvnw verify
```

---

## Project Status

🚧 **Active Development**

Phase 0 (engineering foundation), Phase 1 (identity and access) and Phase 2 (account management,
including status and renaming) are complete. Phase 3 (ledger) and Phase 4 (money transfers) are
largely done: the double-entry ledger is in place and balances derive from it, deposits,
withdrawals and transfers are recorded, history is readable, and money operations are idempotent
and safe under concurrency.

Still outstanding in those phases: a dedicated audit trail distinct from the application logs
(Phase 5), and reclaiming idempotency keys left behind by an operation that died mid-flight
(see [ADR-0008](docs/adr/0008-idempotent-money-operations.md)).

See [`docs/roadmap/ROADMAP.md`](docs/roadmap/ROADMAP.md) for the full plan and
[`docs/adr/README.md`](docs/adr/README.md) for the decisions taken so far.

---

## License

This project is licensed under the MIT License.

---

## Author

**Sahib Rzayev**

Plata is a long-term engineering project created to deepen expertise in backend development, software architecture, and financial systems while demonstrating production-grade engineering practices.
