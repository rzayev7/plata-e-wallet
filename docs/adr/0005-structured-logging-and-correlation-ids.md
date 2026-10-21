# ADR-0005: Structured Logging and Correlation IDs

**Status:** Accepted

**Date:** October 21, 2026

---

# Context

`ROADMAP.md` pulls baseline logging forward into Phase 0, with the stated reason that debugging
Phases 1–3 without it teaches bad habits. The deliverable was written as "JSON logs +
request/correlation ID filter".

What existed instead was a `logback-spring.xml` emitting a human-readable pattern
(`%d [%thread] %-5level %logger{36} - %msg`) and no request context at all. That configuration is
fine to read one line at a time and useless for the thing logs are actually for: taking a single
reported failure and recovering every line the system produced while handling it. With one
customer and one developer the difference is invisible. With concurrent transfers (Phase 4) and
interleaved threads it is the whole problem — `%thread` identifies a pool slot, not a request, and
a pool slot is reused by the next request a millisecond later.

Three questions had to be answered: what the machine-readable format is, how request context gets
into it, and whether local development uses the same format as everything else.

---

# Decision

**1. Logs are emitted as JSON in the ECS (Elastic Common Schema) format**, via Spring Boot's
built-in structured logging (`logging.structured.format.console: ecs`). No Logback encoder
dependency is added and no custom layout is written.

**2. `logback-spring.xml` is deleted.** Log levels move to `application.yml`. Boot's own default
Logback configuration is what honours the structured-format property, so a hand-written
configuration file would have had to re-include Boot's internals to keep working.

**3. Every request carries a correlation ID**, applied by `CorrelationIdFilter` at
`HIGHEST_PRECEDENCE`:

* an inbound `X-Correlation-Id` is honoured, so the ID survives a chain of calls;
* an inbound value that is absent, over 64 characters, or contains anything outside
  `[A-Za-z0-9_-]` is replaced with a generated UUID;
* the value is echoed on the response, so a caller can quote the ID that identifies their request;
* the MDC entry is removed in a `finally` block.

**4. The authenticated customer is published to the MDC too**, by `JwtAuthenticationFilter`, and
removed on the way out.

**5. The MDC carries exactly two keys**, declared in `MdcKeys`: `correlationId` and `customerId`.

**6. JSON is used in every environment, including local development.** The `local` profile raises
`com.plata` to DEBUG and changes nothing else.

---

# Rationale

**On ECS rather than a custom layout.** The field names are the part of a log format that has to
be agreed with something outside this codebase. Inventing them means that whatever consumes these
logs later — Phase 5's observability work, or any hosted log product — needs a mapping written by
hand. ECS is understood by that tooling already, and Boot generates it from a one-line property.
The cost of the decision is one property; the cost of reversing it is also one property.

**On deleting `logback-spring.xml`.** Boot applies the structured format inside its own
`console-appender.xml`. A custom configuration either includes Boot's resources — in which case
the file exists only to repeat what the default already does — or it does not, in which case the
property is silently ignored and the logs stay plain text while the configuration claims
otherwise. Silently ignored configuration is the worse failure, so the file goes.

**On sanitising the inbound header.** A correlation ID is written verbatim into the log stream.
Accepting arbitrary caller input there means accepting newlines and quotes into a JSON field,
which is log injection: a caller can forge entries. Length and character-set limits are cheap and
remove the whole class of problem. Rejecting the value rather than failing the request is
deliberate — a malformed correlation header is not a reason to refuse to serve someone.

**On clearing the MDC in `finally`.** Servlet containers reuse threads. A leaked `customerId`
attributes one customer's actions to another in the logs, which in a financial system is worse
than having no attribution at all, because it is wrong rather than missing.

**On JSON locally.** The honest trade is readability against fidelity, and this project has
already been bitten by configuration that behaves differently depending on where it runs. One
format means the thing being debugged locally is the thing that runs in production. Readability is
recovered with a pipe through `jq`, documented in `application.yml`.

---

# Consequences

## Positive

* A single reported failure is now recoverable: one correlation ID selects every line.
* Log output is queryable by customer, which is what an audit question looks like.
* No new dependency, and no layout code to maintain.
* The ID crosses process boundaries already, so Phase 9 needs no change here.

## Negative

* Raw console output is noticeably harder to skim without `jq`; a stack trace in JSON is unpleasant.
* `MdcKeys` is a shared constant holder, which is the kind of class that attracts unrelated
  constants. It is kept to two fields deliberately.
* A correlation ID generated per request is not a trace: it does not span asynchronous work
  handed to another thread. Code that hands work to an executor will have to propagate the MDC
  explicitly, and nothing enforces that yet.

---

# Alternatives Considered

## Keep the pattern layout and add MDC fields to it

Rejected. It answers the correlation half and not the machine-readable half, and `%X{...}` in a
pattern still has to be parsed by whatever consumes it.

## `logstash-logback-encoder`

Rejected. It is the conventional answer and would work, but it is a dependency and a
hand-maintained field layout to do what the framework now does with a property.

## Micrometer Tracing / OpenTelemetry trace IDs instead of a bespoke correlation ID

Deferred, not rejected. Distributed tracing is an explicit Phase 5 deliverable, and a trace ID is
strictly better than this filter. Pulling the tracing stack into Phase 0 would mean adopting
tracing infrastructure before there is a second process to trace between. When Phase 5 arrives,
`CorrelationIdFilter` is expected to be replaced by trace/span propagation rather than extended.

## Plain text locally, JSON elsewhere

Rejected, on the "configuration that behaves differently depending on where it runs" reasoning
above.

---

# Review

Revisit this decision if:

* Phase 5 adopts Micrometer Tracing — at which point this filter should be retired, not kept
  alongside it.
* Asynchronous processing arrives (Phase 7) and MDC propagation needs to become a framework
  concern rather than something each call site remembers.
* A log consumer is chosen that wants a different schema. The format is one property; the field
  names in `MdcKeys` are the part worth thinking about.
