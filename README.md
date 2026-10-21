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
* CI/CD
* Infrastructure as Code

The software is the learning platform.

The real product is the engineering experience gained while building it.

---

## Features

### Version 1

* User Authentication & Authorization
* User Management
* Wallet Management
* Double-Entry Ledger
* Money Transfers
* Transaction History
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
* GitHub Actions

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

Phase 0 (engineering foundation) and Phase 1 (identity and access) are complete. Phase 2 (wallet
management) is in progress.

See [`docs/roadmap/ROADMAP.md`](docs/roadmap/ROADMAP.md) for the full plan and
[`docs/adr/README.md`](docs/adr/README.md) for the decisions taken so far.

---

## License

This project is licensed under the MIT License.

---

## Author

**Sahib Rzayev**

Plata is a long-term engineering project created to deepen expertise in backend development, software architecture, and financial systems while demonstrating production-grade engineering practices.
