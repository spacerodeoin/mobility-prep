package dev.prep.breadcrumb

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * This suite IS the spec. The theme: **an upload that timed out is not an upload that
 * failed** — you keep the batch and its key and resend, because the server may already have
 * it. And a full buffer drops the expendable crumb, never the one the fare is built on.
 */
class OutboxPlannerTest {

    private fun crumb(
        seq: Long,
        priority: Breadcrumb.Priority = Breadcrumb.Priority.NORMAL,
    ) = Breadcrumb(seq = seq, tripId = "trip_1", lat = 12.97, lng = 77.59, atEpochMs = 1_785_000_000_000L + seq, priority = priority)

    private fun outboxOf(vararg crumbs: Breadcrumb) = Outbox(pending = crumbs.toList())

    // -------------------------------------------------------- ordering & batching

    @Nested
    inner class OrderingAndBatching {

        @Test
        fun `an empty outbox has nothing to upload`() {
            assertIs<UploadDecision.Idle>(OutboxPlanner.nextUpload(Outbox()))
        }

        @Test
        fun `nextUpload batches head crumbs in seq order and records them in flight`() {
            val outbox = outboxOf(crumb(1), crumb(2), crumb(3))
            val d = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox, maxBatch = 2))
            assertEquals(listOf(1L, 2L), d.batch.items.map { it.seq })
            assertEquals(BatchKey("batch-1-2"), d.batch.key)
            assertEquals(d.batch, d.outbox.inFlight?.batch)
            assertEquals(InFlight.Status.SENDING, d.outbox.inFlight?.status)
        }

        @Test
        fun `while a batch is sending, nothing else is uploaded`() {
            val outbox = outboxOf(crumb(1), crumb(2), crumb(3))
            val sending = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox, maxBatch = 2)).outbox
            assertIs<UploadDecision.Idle>(OutboxPlanner.nextUpload(sending, maxBatch = 2))
        }
    }

    // ------------------------------------------------------------------------- ack

    @Nested
    inner class Acknowledgement {

        @Test
        fun `an ack drops exactly the acked crumbs and the rest continue in order`() {
            val outbox = outboxOf(crumb(1), crumb(2), crumb(3))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox, maxBatch = 2))
            val acked = OutboxPlanner.onAck(sent.outbox, sent.batch.key)

            assertEquals(listOf(3L), acked.pending.map { it.seq })
            assertNull(acked.inFlight)

            val next = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(acked))
            assertEquals(listOf(3L), next.batch.items.map { it.seq })
        }

        @Test
        fun `an ack for a key that is not in flight is a no-op`() {
            val outbox = outboxOf(crumb(1), crumb(2))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox)).outbox
            val r = OutboxPlanner.onAck(sent, BatchKey("batch-99-99"))
            assertEquals(sent, r, "a stale ack must change nothing")
        }

        @Test
        fun `acking the same batch twice is a no-op the second time`() {
            val outbox = outboxOf(crumb(1))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox))
            val once = OutboxPlanner.onAck(sent.outbox, sent.batch.key)
            val twice = OutboxPlanner.onAck(once, sent.batch.key)
            assertEquals(once, twice)
        }
    }

    // ------------------------------------------------- a timeout is not a failure

    @Nested
    inner class TimeoutIsNotFailure {

        @Test
        fun `a timeout keeps the batch and flags it for retry`() {
            val outbox = outboxOf(crumb(1), crumb(2))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox))
            val timed = OutboxPlanner.onTimeout(sent.outbox, sent.batch.key)

            assertEquals(InFlight.Status.NEEDS_RETRY, timed.inFlight?.status)
            assertEquals(listOf(1L, 2L), timed.pending.map { it.seq }, "timed-out crumbs must not be lost")
        }

        @Test
        fun `a retry resends under the very same idempotency key`() {
            val outbox = outboxOf(crumb(1), crumb(2))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox))
            val timed = OutboxPlanner.onTimeout(sent.outbox, sent.batch.key)

            val retry = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(timed))
            assertEquals(sent.batch.key, retry.batch.key, "the server dedupes on the key; it must not change")
            assertEquals(InFlight.Status.SENDING, retry.outbox.inFlight?.status)
        }

        @Test
        fun `an ack after a retry clears the batch`() {
            val outbox = outboxOf(crumb(1))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox))
            val timed = OutboxPlanner.onTimeout(sent.outbox, sent.batch.key)
            val retry = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(timed))
            val acked = OutboxPlanner.onAck(retry.outbox, retry.batch.key)
            assertTrue(acked.pending.isEmpty())
            assertNull(acked.inFlight)
        }
    }

    // -------------------------------------------- poison the crumbs, not the queue

    @Nested
    inner class PermanentReject {

        @Test
        fun `a permanent reject quarantines the batch and unblocks the rest`() {
            val outbox = outboxOf(crumb(1), crumb(2), crumb(3))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox, maxBatch = 2))
            val rejected = OutboxPlanner.onReject(sent.outbox, sent.batch.key)

            assertEquals(listOf(1L, 2L), rejected.quarantined.map { it.seq })
            assertEquals(listOf(3L), rejected.pending.map { it.seq }, "the rest of the queue must keep moving")
            assertNull(rejected.inFlight)

            val next = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(rejected))
            assertEquals(listOf(3L), next.batch.items.map { it.seq })
        }

        @Test
        fun `a reject for a key that is not in flight is a no-op`() {
            val outbox = outboxOf(crumb(1))
            val sent = assertIs<UploadDecision.Upload>(OutboxPlanner.nextUpload(outbox)).outbox
            assertEquals(sent, OutboxPlanner.onReject(sent, BatchKey("batch-42-42")))
        }
    }

    // ---------------------------------------------------------------- backpressure

    @Nested
    inner class Backpressure {

        @Test
        fun `at capacity, enqueue drops the oldest NORMAL crumb and counts it`() {
            val full = outboxOf(crumb(1), crumb(2), crumb(3))
            val r = OutboxPlanner.enqueue(full, crumb(4), capacity = 3)
            assertEquals(listOf(2L, 3L, 4L), r.pending.map { it.seq })
            assertEquals(1, r.overflowDropped)
        }

        @Test
        fun `a CRITICAL crumb is never dropped, even past capacity`() {
            val full = outboxOf(
                crumb(1, Breadcrumb.Priority.CRITICAL),
                crumb(2, Breadcrumb.Priority.CRITICAL),
            )
            val r = OutboxPlanner.enqueue(full, crumb(3, Breadcrumb.Priority.CRITICAL), capacity = 2)
            assertEquals(listOf(1L, 2L, 3L), r.pending.map { it.seq }, "we buffer past capacity before we drop a fare crumb")
            assertEquals(0, r.overflowDropped)
        }

        @Test
        fun `backpressure drops the oldest NORMAL crumb while keeping CRITICAL ones`() {
            val full = outboxOf(
                crumb(1, Breadcrumb.Priority.CRITICAL),
                crumb(2, Breadcrumb.Priority.NORMAL),
                crumb(3, Breadcrumb.Priority.NORMAL),
            )
            val r = OutboxPlanner.enqueue(full, crumb(4), capacity = 3)
            assertEquals(listOf(1L, 3L, 4L), r.pending.map { it.seq }, "crumb 2 (oldest NORMAL) goes; the CRITICAL stays")
            assertEquals(1, r.overflowDropped)
        }
    }
}
