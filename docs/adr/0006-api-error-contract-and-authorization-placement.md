# ADR-0006: API Error Contract and Where Authorization Decisions Live

**Status:** Accepted

**Date:** October 21, 2026

---

# Context

Phase 1 closed with an error contract that was real but partial, and with authorization rules in a
place that does not scale past the customer module.

**On errors.** A `GlobalExceptionHandler` existed in `customer/exceptions` and covered five
exception types. Three problems followed from it:

1. There was no handler for `Exception`, so anything unanticipated returned Spring's default error
   body — which in a stack trace carries class names, SQL fragments and framework internals to the
   caller.
2. Validation failures returned the literal string `"Validation failed"` and discarded every field
   error, so a client could not tell the user which field to fix.
3. Failures raised inside the security filter chain never reached the advice at all. An
   unauthenticated request got an empty 401 body from `HttpStatusEntryPoint`, so the API answered
   some errors with JSON and others with nothing.

There was also a copy-paste defect: the handler for invalid credentials reported
`"Validation failed"` with a 401.

**On authorization.** Access rules lived entirely in `SecurityConfig` as path matchers, including
`.requestMatchers(HttpMethod.GET, "/customers").authenticated()` — which let any authenticated
customer read every customer's email address. That is an authorization defect, but the structural
problem is that a path matcher is matched against a string that no longer exists once a controller
is renamed, and nothing fails when the two drift apart.

---

# Decision

**1. One error shape, for every failure, from every layer.** `common/exception/ErrorResponse`
carries `timestamp`, `status`, `error`, `message`, `path` and — for validation failures only —
`fieldErrors`, a field-name-to-reason map. Absent fields are omitted rather than serialised as
null.

**2. The advice lives in `common/exception`,** not in a feature module.

**3. Failures inside the security filter chain are rendered in the same shape.**
`SecurityErrorResponder` implements both `AuthenticationEntryPoint` and `AccessDeniedHandler` and
writes `ErrorResponse` directly, because a request rejected by the filter chain never reaches the
dispatcher servlet and therefore cannot be handled by a controller advice.

**4. There is a catch-all `Exception` handler.** It logs at error with the stack trace — against
the correlation ID from ADR-0005 — and returns a generic message. Internal detail goes to the
logs, never to the caller.

**5. Authentication failures are indistinguishable from one another.** An unknown email and a
wrong password both produce 401 with the body `"Invalid email or password"`. The message is a
constant in the handler, so the two paths cannot drift apart.

**6. Role checks live on the controller method, as `@PreAuthorize`.** `SecurityConfig` declares
only which endpoints are reachable without authentication; everything else is
`anyRequest().authenticated()` plus a method-level rule where a role is required. Method security
is enabled with `@EnableMethodSecurity`.

**7. The session is stateless.** `SessionCreationPolicy.STATELESS` is set explicitly rather than
relied upon as a consequence of not using sessions.

**8. Validation is bounded by the schema.** Every request field is length-constrained to match its
column, so over-long input is a 400 from the validator rather than a 500 from a database
constraint.

**9. The password policy is length-only: 12 to 72 characters, no composition rules.**

---

# Rationale

**On one shape including filter-chain errors (decisions 1 and 3).** "Every error looks the same"
is only worth stating if it holds for the errors that are inconvenient to reach. An API that
returns JSON for a conflict and an empty body for a missing token has not got an error contract;
it has an error contract plus exceptions to it, and the exceptions are the cases a client hits
first.

**On the catch-all (decision 4).** The argument for letting exceptions escape is that it makes
debugging easier. It does — for whoever is reading the response, who in production is not the
developer. Structured logging (ADR-0005) already puts the stack trace somewhere retrievable by
correlation ID, so nothing is lost by withholding it from the client.

**On the identical authentication failure (decision 5).** This is BR-002. The reason it is written
as a shared constant rather than two equal literals is that two equal literals stay equal only
until someone improves one of them.

**On `@PreAuthorize` over path matchers (decision 6).** A path matcher and the route it protects
are two statements of the same fact, kept in agreement by hand. Renaming a route silently widens
access, and no test fails unless somebody wrote one for that specific path. An annotation on the
method cannot be separated from the method. The matcher list does keep one job — naming the
endpoints that need no token at all — because that is a property of the application's perimeter
rather than of any single handler, and it is short enough to read in one go.

**On length-only passwords (decision 9).** This follows NIST SP 800-63B. Composition rules are
the most reliable way to produce `Password1!`: they constrain the search space the attacker
explores while pushing users toward predictable substitutions. Length is the property that
actually costs an attacker work. The 72-byte ceiling is not a policy choice at all — BCrypt
silently ignores input past 72 bytes, so accepting a longer password would mean accepting one
whose tail is never verified, which is worse than refusing it.

---

# Consequences

## Positive

* A client needs one error-handling path.
* Unexpected failures cannot leak internals, and are retrievable from the logs by correlation ID.
* Authorization rules are read next to the thing they protect.
* Validation failures tell the user what to fix.
* Where a role is required, the requirement is declared on the method that enforces it.

## Negative

* Two places now render errors — the advice and `SecurityErrorResponder` — and a change to the
  shape has to touch both. They are held together only by both constructing `ErrorResponse`.
* `@PreAuthorize` rules are not visible in one list, so answering "what can an ADMIN reach?"
  means reading the controllers. ArchUnit or a documented endpoint table would mitigate this; both
  are deferred.
* `@PreAuthorize` expressions are strings evaluated at runtime, so a typo in a role name is not a
  compile error. Only a test catches it, which is why each role rule has one.
* A 12-character minimum will be experienced as strict by anyone used to 8.

---

# Alternatives Considered

## RFC 7807 `application/problem+json`

Not adopted, and this is the alternative most likely to win on review. `BACKLOG.md` Story 1.1
explicitly specifies problem details, and Spring provides `ProblemDetail` out of the box, so the
cost is low and the result is a standard media type rather than a bespoke one. It was not adopted
here because the existing endpoints already return the shape above and Phase 1 was being closed
rather than redesigned; changing the error media type is a breaking API change and deserves its
own decision rather than being folded into a hardening pass. **This ADR does not settle the
question — it records that the bespoke shape was kept for continuity.**

## Keeping role checks in `SecurityConfig`

Rejected, on the drift reasoning above.

## Returning field errors as a list of objects rather than a map

Rejected. A map keyed by field name is what a form renderer wants. The cost is that a field with
several violations reports only the first, which is accepted — a field is one thing for the user
to fix.

## Composition rules in the password policy

Rejected, on the NIST reasoning above.

---

# Review

Revisit this decision if:

* The RFC 7807 question above is taken up. If it is, it should be settled before any external
  client exists, because afterwards it is a breaking change with a migration attached.
* The set of `@PreAuthorize` rules grows past the point where reading the controllers answers
  "who can reach what". At that point an ArchUnit rule or a generated endpoint table is the fix,
  not a return to path matchers.
* Ownership checks (Epic 3 onwards) start repeating the same expression across controllers, which
  is the signal to move the rule into the service layer rather than the API layer.
* `GET /customers` needs narrowing. It is currently readable by any authenticated customer
  because direct messaging uses it as a contact picker, so it returns every registered customer
  to anyone with an account. Restricting it to ADMIN was considered and not done, because that
  would leave the messaging UI with no way to offer someone to message. The fix is a dedicated
  contacts endpoint returning only what a picker needs — id and display name, not email — at
  which point the full listing can be gated. **This is an open exposure, not a settled
  decision.**
