package dev.prep.retry

/**
 * Pure retry policy. No clock, no sleep, no randomness inside `decide` — everything
 * time-dependent arrives in [AttemptContext].
 *
 * Rules the tests encode:
 *
 *  1. "Did it land?" drives everything. CONNECT_TIMEOUT / 5xx / 429 did not land → safe to
 *     retry for any request. READ_TIMEOUT / IO_AFTER_SEND may have landed.
 *  2. A may-have-landed failure on a NON_IDEMPOTENT request is `Reconcile`, never `Retry`.
 *  3. The budget spans retries: a retry whose backoff would overrun `deadlineMs` fails as
 *     DEADLINE_EXCEEDED. Past `MAX_ATTEMPTS`, fails as EXHAUSTED.
 *  4. 4xx is `Fail(PERMANENT)` immediately.
 *  5. Backoff is capped exponential; jitter is applied separately and stays within bounds.
 */
object RetryPolicy {

    const val BASE_DELAY_MS: Long = 1_000
    const val MAX_DELAY_MS: Long = 30_000
    const val MAX_ATTEMPTS: Int = 5

    fun decide(ctx: AttemptContext): RetryVerdict {
        TODO("Session 5: implement me — read RetryPolicyTest first, it is the spec")
    }

    /** Capped exponential backoff for a 1-based attempt number: BASE, 2·BASE, 4·BASE, … */
    fun backoffMs(attemptNumber: Int): Long {
        TODO("Session 5: implement me")
    }

    /**
     * Full jitter: spread the delay uniformly across `[0, delayMs)`. [randomFraction] is a
     * value in `[0.0, 1.0)` supplied by the caller (that is where the randomness lives, so
     * this stays pure and testable).
     */
    fun withFullJitter(delayMs: Long, randomFraction: Double): Long {
        TODO("Session 5: implement me")
    }
}
