package dev.prep.retry

/**
 * Whether retrying a request that *may already have landed* is safe.
 *
 * This is the crux of the session. Ride dispatch is NON_IDEMPOTENT: fire it twice and two
 * cars roll to one rider. A location upload with a batch key (session 4) is IDEMPOTENT: the
 * server dedupes, so a blind retry is free.
 */
enum class RequestKind { IDEMPOTENT, NON_IDEMPOTENT }

/**
 * How an attempt failed — specifically, what it tells you about whether the server processed
 * the request. "Did it land?" is the only question that matters for deciding a retry.
 */
enum class FailureClass {
    /** The connection never opened. The request definitely did not land. */
    CONNECT_TIMEOUT,

    /** Sent, but no response before the read deadline. It MAY have landed. */
    READ_TIMEOUT,

    /** The socket died after the bytes went out. It MAY have landed. */
    IO_AFTER_SEND,

    /** Server said 5xx: it received the request but did not commit it. Did not land. */
    HTTP_5XX,

    /** Rate limited. Did not land; back off and retry. */
    HTTP_429,

    /** Server said 4xx: malformed / rejected. Permanent — retrying changes nothing. */
    HTTP_4XX,
}

/** The context of a failed attempt, everything [RetryPolicy] needs to decide what's next. */
data class AttemptContext(
    val kind: RequestKind,
    val failure: FailureClass,
    /** 1-based: the attempt that just failed. */
    val attemptNumber: Int,
    /** Milliseconds since the *first* attempt — the budget spans retries, it does not reset. */
    val elapsedMs: Long,
    /** Total wall-clock budget across all attempts. */
    val deadlineMs: Long,
)

enum class FailReason {
    /** 4xx — retrying is pointless. */
    PERMANENT,

    /** Ran out of attempts. */
    EXHAUSTED,

    /** The next retry would not finish inside the budget. */
    DEADLINE_EXCEEDED,
}

/**
 * The decision. Three real outcomes, and the third is the one people miss.
 *
 * [Reconcile] is not a failure and not a retry. It means: the request may have landed, it is
 * not safe to fire again, and the only correct move is to go ask the source of truth what
 * actually happened (session 1's `Reconciling`). A retry loop that treats this as `Retry` is
 * how a rider gets two cars; one that treats it as `Fail` is how a dispatched trip vanishes.
 */
sealed interface RetryVerdict {
    data class Retry(val delayMs: Long) : RetryVerdict
    data object Reconcile : RetryVerdict
    data class Fail(val reason: FailReason) : RetryVerdict
}
