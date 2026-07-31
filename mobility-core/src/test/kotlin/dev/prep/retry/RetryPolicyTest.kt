package dev.prep.retry

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * This suite IS the spec. The single question the policy answers is **"did the request
 * land?"** — and when the honest answer is "maybe", a non-idempotent write must reconcile,
 * never retry.
 */
class RetryPolicyTest {

    private fun ctx(
        kind: RequestKind,
        failure: FailureClass,
        attemptNumber: Int = 1,
        elapsedMs: Long = 0,
        deadlineMs: Long = 60_000,
    ) = AttemptContext(kind, failure, attemptNumber, elapsedMs, deadlineMs)

    // -------------------------------------------------- it definitely did not land

    @Nested
    inner class DidNotLand {

        @Test
        fun `a connect timeout is retried`() {
            val r = RetryPolicy.decide(ctx(RequestKind.NON_IDEMPOTENT, FailureClass.CONNECT_TIMEOUT))
            assertIs<RetryVerdict.Retry>(r, "the connection never opened; even a non-idempotent write is safe; got $r")
        }

        @Test
        fun `a 5xx is retried`() {
            assertIs<RetryVerdict.Retry>(RetryPolicy.decide(ctx(RequestKind.NON_IDEMPOTENT, FailureClass.HTTP_5XX)))
        }

        @Test
        fun `a 429 is retried`() {
            assertIs<RetryVerdict.Retry>(RetryPolicy.decide(ctx(RequestKind.IDEMPOTENT, FailureClass.HTTP_429)))
        }

        @Test
        fun `a 4xx is a permanent failure`() {
            val r = RetryPolicy.decide(ctx(RequestKind.IDEMPOTENT, FailureClass.HTTP_4XX))
            assertEquals(RetryVerdict.Fail(FailReason.PERMANENT), r)
        }
    }

    // ------------------------------------------------------------ it may have landed

    @Nested
    inner class MayHaveLanded {

        @Test
        fun `a read timeout on a non-idempotent request reconciles, never retries`() {
            val r = RetryPolicy.decide(ctx(RequestKind.NON_IDEMPOTENT, FailureClass.READ_TIMEOUT))
            assertEquals(RetryVerdict.Reconcile, r, "retrying might dispatch a second car")
        }

        @Test
        fun `a socket death after send on a non-idempotent request reconciles`() {
            val r = RetryPolicy.decide(ctx(RequestKind.NON_IDEMPOTENT, FailureClass.IO_AFTER_SEND))
            assertEquals(RetryVerdict.Reconcile, r)
        }

        @Test
        fun `a read timeout on an idempotent request is retried`() {
            // A batch key (session 4) makes the resend free — the server dedupes it.
            val r = RetryPolicy.decide(ctx(RequestKind.IDEMPOTENT, FailureClass.READ_TIMEOUT))
            assertIs<RetryVerdict.Retry>(r)
        }
    }

    // --------------------------------------------------------- the budget spans retries

    @Nested
    inner class Budget {

        @Test
        fun `running out of attempts fails as exhausted`() {
            val r = RetryPolicy.decide(
                ctx(RequestKind.IDEMPOTENT, FailureClass.CONNECT_TIMEOUT, attemptNumber = RetryPolicy.MAX_ATTEMPTS),
            )
            assertEquals(RetryVerdict.Fail(FailReason.EXHAUSTED), r)
        }

        @Test
        fun `a retry that would overrun the deadline fails as deadline-exceeded`() {
            val r = RetryPolicy.decide(
                ctx(RequestKind.IDEMPOTENT, FailureClass.CONNECT_TIMEOUT, elapsedMs = 59_500, deadlineMs = 60_000),
            )
            assertEquals(RetryVerdict.Fail(FailReason.DEADLINE_EXCEEDED), r)
        }

        @Test
        fun `within budget and attempts, it retries`() {
            val r = RetryPolicy.decide(
                ctx(RequestKind.IDEMPOTENT, FailureClass.HTTP_5XX, attemptNumber = 2, elapsedMs = 1_000),
            )
            assertEquals(RetryVerdict.Retry(2_000), r)
        }
    }

    // ------------------------------------------------------------------- backoff

    @Nested
    inner class Backoff {

        @Test
        fun `backoff is exponential in the attempt number`() {
            assertEquals(1_000, RetryPolicy.backoffMs(1))
            assertEquals(2_000, RetryPolicy.backoffMs(2))
            assertEquals(4_000, RetryPolicy.backoffMs(3))
        }

        @Test
        fun `backoff is capped`() {
            assertEquals(RetryPolicy.MAX_DELAY_MS, RetryPolicy.backoffMs(6))
            assertEquals(RetryPolicy.MAX_DELAY_MS, RetryPolicy.backoffMs(12))
        }
    }

    // -------------------------------------------------------------------- jitter

    @Nested
    inner class Jitter {

        @Test
        fun `full jitter at fraction zero is zero`() {
            assertEquals(0, RetryPolicy.withFullJitter(4_000, 0.0))
        }

        @Test
        fun `full jitter at half is half`() {
            assertEquals(2_000, RetryPolicy.withFullJitter(4_000, 0.5))
        }

        @Test
        fun `full jitter always lands within the delay window`() {
            val delay = 4_000L
            listOf(0.0, 0.25, 0.5, 0.75, 0.99).forEach { f ->
                val j = RetryPolicy.withFullJitter(delay, f)
                assertTrue(j in 0 until delay, "jitter $j for fraction $f escaped [0, $delay)")
            }
        }
    }
}
