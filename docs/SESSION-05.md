# Session 5 — Retry / Timeout Handling

## Your task

Implement `decide`, `backoffMs`, and `withFullJitter` in
`mobility-core/src/main/kotlin/dev/prep/retry/RetryPolicy.kt`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.retry.*"
```

## The one idea

Every retry decision reduces to one question: **did the request land?** Not "did it fail" —
*did the server process it.* The failure class answers it:

- `CONNECT_TIMEOUT` / `HTTP_5XX` / `HTTP_429` — it did **not** land. Retry is always safe.
- `READ_TIMEOUT` / `IO_AFTER_SEND` — it **may** have landed. Now the request kind decides.

For a may-have-landed failure, an idempotent request (a batch upload with a key) is safe to
retry — the server dedupes. A non-idempotent one (dispatch a ride) is **not**: retrying might
put a second car on the road. That case is neither `Retry` nor `Fail` — it is `Reconcile`,
the same "go ask the source of truth" move as session 1's `Reconciling`. Miss this third
verdict and you either double-dispatch or lose a trip.

Two supporting mechanics: the **budget spans retries** (elapsed time is measured from the
first attempt, not reset per try, so a slow chain of backoffs can't blow a 60-second SLA), and
**backoff is capped exponential with full jitter** (so ten thousand phones reconnecting after
a tower blip don't thundering-herd the dispatch API in lockstep).

## Rules the tests encode

1. Didn't-land failures retry regardless of request kind.
2. May-have-landed + `NON_IDEMPOTENT` → `Reconcile`.
3. May-have-landed + `IDEMPOTENT` → `Retry`.
4. `HTTP_4XX` → `Fail(PERMANENT)`.
5. Past `MAX_ATTEMPTS` → `Fail(EXHAUSTED)`; a backoff that overruns `deadlineMs` →
   `Fail(DEADLINE_EXCEEDED)`.
6. `backoffMs` is capped exponential; `withFullJitter` spreads uniformly across `[0, delay)`.

## Hints

- Branch on `failure` first; only the may-have-landed arm looks at `kind`.
- In the retry arm: check attempts, then compute the backoff, then check the budget —
  `elapsedMs + delay >= deadlineMs` means don't bother.
- `withFullJitter(delay, fraction) = (delay * fraction).toLong()` — the caller passes the
  random fraction so this stays a pure, testable function.

## When you're green

- You reconciled a non-idempotent dispatch. The reconcile query itself times out. What now —
  and does the answer recurse forever?
- Full jitter spreads the herd but lengthens the tail: some clients wait near zero and hammer
  immediately. When is that the wrong trade, and what's the alternative?
- Your deadline is 60 s and the user is staring at a spinner. Is a 60 s retry budget even the
  right UX, or should the *user-facing* timeout and the *reconciliation* budget be different
  numbers?

The **planted model deficiency**: `RequestKind` is a static property of the endpoint, but
real idempotency is a property of the *attempt* — a non-idempotent write that carried an
idempotency key this time is safe to retry, and the type can't say so. It forces `Reconcile`
where `Retry` was safe. Name what you'd carry instead of a two-value enum. Fifth time asking.
