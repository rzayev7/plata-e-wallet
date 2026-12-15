# ADR-0008: Idempotency keys on money operations

**Status:** Accepted

**Date:** December 15, 2026

---

# Context

A client that sends a deposit, withdrawal or transfer and never sees the response cannot tell
whether the money moved. Its only two options are both wrong: retry, and risk paying twice, or do
nothing, and risk not paying at all.

This is not hypothetical in this codebase. The Next.js proxy already retries automatically — on a
401 it refreshes the token and sends the same request again. If the first attempt reached Spring
and committed before the access token was judged expired, that retry was a second payment. The
frontend also has nothing stopping a customer pressing a button again on a request that appears
to have hung.

ROADMAP Phase 4 names idempotency as an engineering focus. It was the one item of that phase with
nothing implemented.

---

# Decision

**1. The three money endpoints accept an optional `Idempotency-Key` header.**

The first request under a key runs and its response is stored. Later requests under the same key
return that stored response and move no money.

**2. The key is claimed in its own transaction, before the operation runs.**

This is the part that makes it work under concurrency, and it is why
`IdempotencyClaimStore.claim` is `REQUIRES_NEW`. A claim written in the operation's own
transaction stays invisible until that transaction commits, so two concurrent requests under one
key would both reach the point of moving money and only collide at commit. Committing the claim
first makes the second request see it and stop before touching an account. The unique constraint
on `(customer_id, idempotency_key)` decides the winner.

**3. A request arriving while its key is still in flight gets 409, not a replay.**

There is no answer to replay yet. 409 tells the client to wait rather than to send the payment
again under a fresh key — which is the one action that would actually double-spend.

**4. A failed operation releases its claim.**

Otherwise the retry this whole mechanism exists to permit would be answered "already in progress"
for ever. Release is also `REQUIRES_NEW`, because it runs while the operation's transaction is
being rolled back.

**5. The request body is fingerprinted, and a key reused for a different request is rejected.**

A client whose key generation is broken would otherwise be handed a stored response describing a
payment it never made. Only a SHA-256 of the serialized request is kept, so the table holds no
amounts or account ids: the only question ever asked of it is "is this the same request", and a
hash answers that without storing a second copy of every payment.

**6. Completion is recorded in the operation's transaction.**

So the stored answer and the money it describes commit together, never one without the other.

**7. Keys are scoped per customer, and the header is optional.**

Per customer, so one customer's choice of key cannot collide with another's or be used to
discover that another's exists. Optional, because requiring it on every caller would make the API
harder to use than the problem warrants; a client that omits it simply has no guarantee.

---

# What was considered instead

**A servlet filter or an `@Idempotent` annotation.** Rejected. A filter would have to buffer and
replay the servlet response, and would sit outside the transaction that makes the guarantee
meaningful. The explicit wrapper puts the claim, the money and the stored answer under one
transaction boundary and reads in the order it happens.

**Deriving the key from a hash of the request.** Rejected, because two genuinely separate
payments of the same amount to the same person are identical requests, and the second one is not
a retry. Only the client knows which is which.

---

# Consequences

## Positive

* The proxy's automatic 401 retry is safe, and the frontend now sends a key with every movement.
* A timed-out request has a correct answer available: send it again.
* The failure mode of a crash midway is "this key is stuck at 409", which is safe. It never
  double-spends.

## Negative

* An operation that dies between claiming and completing leaves a key that stays 409 for ever.
  Nothing reclaims those yet; a key that should be released is currently released only on an
  ordinary failure, not on a process death.
* The table grows and nothing expires it. The index on `created_at` exists for the cleanup job
  that does not exist.
* A stored response is deserialized into the current DTO class, so changing a money response's
  shape while keys are live fails loudly. That is preferable to returning a half-parsed answer
  about money, but it is a real constraint on changing those records.

---

# Review

Revisit if:

* Stuck keys become a practical problem — the fix is a scheduled release of incomplete claims
  older than some age, which needs a decision about how long an operation may legitimately take.
* The keys table grows enough to need expiry, which is the same job.
