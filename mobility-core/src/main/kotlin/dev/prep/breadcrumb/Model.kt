package dev.prep.breadcrumb

/**
 * One buffered location/trip event, waiting to be uploaded.
 *
 * [seq] is a per-device monotonic counter — it is what preserves order and what the batch
 * idempotency key is built from. [priority] decides who gets dropped first when the buffer
 * outgrows what we can hold: a routine ping is expendable, a trip-boundary crumb is not,
 * because the fare is computed off it.
 */
data class Breadcrumb(
    val seq: Long,
    val tripId: String,
    val lat: Double,
    val lng: Double,
    val atEpochMs: Long,
    val priority: Priority,
) {
    enum class Priority {
        /** A routine location ping. Expendable under memory pressure. */
        NORMAL,

        /** Trip start / end / a fare-affecting event. Never dropped. */
        CRITICAL,
    }
}

/**
 * The idempotency token for a batch. The server dedupes on this: a retried upload carrying
 * the same key must be treated as the same batch, not a second one, or a stretch of a trip
 * gets counted twice.
 */
@JvmInline
value class BatchKey(val value: String)

/** An ordered set of crumbs uploaded together under one idempotency key. */
data class Batch(val key: BatchKey, val items: List<Breadcrumb>)

/**
 * The single batch currently being uploaded. At most one is ever in flight — crumbs must
 * land in order, and a second concurrent upload would race the ack.
 */
data class InFlight(val batch: Batch, val status: Status) {
    enum class Status {
        /** Sent, waiting for an ack. */
        SENDING,

        /** The upload timed out. We do NOT know if the server got it, so we keep the batch
         *  and its key and will resend the *same* key rather than dropping the data. */
        NEEDS_RETRY,
    }
}

/**
 * The durable outbox. [pending] is the source of truth, ordered by [Breadcrumb.seq]
 * ascending. [inFlight] references the head batch mid-upload but does not remove it from
 * [pending] until it is acked — a crash mid-upload must not lose the batch.
 */
data class Outbox(
    val pending: List<Breadcrumb> = emptyList(),
    val inFlight: InFlight? = null,
    val quarantined: List<Breadcrumb> = emptyList(),
    val overflowDropped: Int = 0,
)

/** What the executor should do next with the outbox. Both arms carry the updated [outbox]. */
sealed interface UploadDecision {
    val outbox: Outbox

    /** Nothing to send (empty, or a batch already SENDING). */
    data class Idle(override val outbox: Outbox) : UploadDecision

    /** Send [batch]. The [outbox] has already recorded it as in flight. */
    data class Upload(override val outbox: Outbox, val batch: Batch) : UploadDecision
}
