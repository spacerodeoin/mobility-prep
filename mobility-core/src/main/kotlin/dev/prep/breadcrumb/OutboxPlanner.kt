package dev.prep.breadcrumb

/**
 * Pure operations over a durable location outbox. No I/O — the caller persists [Outbox] and
 * performs the actual uploads; this decides *what* happens, deterministically.
 *
 * Rules the tests encode:
 *
 *  1. Crumbs upload in seq order, one batch in flight at a time.
 *  2. A timed-out batch is NOT dropped: its status becomes NEEDS_RETRY and it resends under
 *     the *same* [BatchKey], because a timeout tells you nothing about what the server got.
 *  3. An ack removes exactly the acked crumbs; a stale ack for another key is a no-op.
 *  4. A permanent reject quarantines the poison batch and lets the rest of the queue move —
 *     you poison the crumbs, never the queue.
 *  5. Under capacity pressure, the oldest NORMAL crumb is dropped first; CRITICAL crumbs are
 *     never dropped, even if that means exceeding capacity.
 *
 * Keep it pure and total: every function returns a new [Outbox]/[UploadDecision].
 */
object OutboxPlanner {

    /** Soft cap on buffered crumbs before backpressure kicks in. */
    const val CAPACITY: Int = 500

    /** Largest number of crumbs in one upload. */
    const val MAX_BATCH: Int = 100

    /** Add a crumb, applying backpressure if the buffer is full. */
    fun enqueue(outbox: Outbox, crumb: Breadcrumb, capacity: Int = CAPACITY): Outbox {
        TODO("Session 4: implement me — read OutboxPlannerTest first, it is the spec")
    }

    /** Decide the next upload. Records the chosen batch as in flight. */
    fun nextUpload(outbox: Outbox, maxBatch: Int = MAX_BATCH): UploadDecision {
        TODO("Session 4: implement me")
    }

    /** The server acked [key]: the batch landed. Drop those crumbs. */
    fun onAck(outbox: Outbox, key: BatchKey): Outbox {
        TODO("Session 4: implement me")
    }

    /** The upload of [key] timed out. Keep the batch for retry under the same key. */
    fun onTimeout(outbox: Outbox, key: BatchKey): Outbox {
        TODO("Session 4: implement me")
    }

    /** The server permanently rejected [key] (malformed/poison). Quarantine those crumbs. */
    fun onReject(outbox: Outbox, key: BatchKey): Outbox {
        TODO("Session 4: implement me")
    }
}
