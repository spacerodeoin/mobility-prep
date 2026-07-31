package dev.prep.dispatch

/** The offer's identity, stable across retries. */
@JvmInline
value class OfferId(val value: String)

/** The trip this offer would assign the driver to. */
@JvmInline
value class TripRef(val value: String)

/**
 * Monotonic ordering token stamped by dispatch. Local events (driver taps, timers) carry
 * no seq — the driver's phone is not the ordering authority for who won an assignment.
 */
@JvmInline
value class Seq(val value: Long) : Comparable<Seq> {
    override fun compareTo(other: Seq) = value.compareTo(other.value)
}

enum class DeclineReason { TOO_FAR, DESTINATION_MISMATCH, TAKING_A_BREAK, OTHER }

enum class WithdrawReason {
    /** The rider cancelled before the driver committed. */
    RIDER_CANCELLED,
    /** Dispatch gave the trip to a closer driver. */
    REASSIGNED,
    /** The zone was shut down (surge cap, curfew, incident). */
    ZONE_CLOSED,
}

/**
 * A dispatch offer, as reduced on the driver's device.
 *
 * The whole point of this machine is that **an offer that timed out is not an offer that was
 * declined.** They are different facts with different consequences: a decline is a choice
 * that (rightly or wrongly) feeds the driver's acceptance-rate; an expiry might mean the
 * driver never even saw it. Collapsing them is how a fair driver gets a bad score.
 */
sealed interface OfferState {
    val rank: Int
    val isTerminal: Boolean get() = false

    /** The offer is on screen, counting down. */
    data class Offered(val trip: TripRef, val expiresAtEpochMs: Long) : OfferState {
        override val rank = 1
    }

    /**
     * The driver tapped Accept and we are waiting for dispatch to confirm the driver
     * actually won it. Another driver may have accepted the same broadcast first. This is
     * the "I don't know yet" state — the accept is not an assignment until dispatch says so.
     */
    data class AwaitingConfirm(val trip: TripRef, val acceptedAtEpochMs: Long) : OfferState {
        override val rank = 2
    }

    /** Terminal: dispatch confirmed the driver won. Hand off to the trip machine (session 1). */
    data class Accepted(val trip: TripRef) : OfferState {
        override val rank = 100
        override val isTerminal = true
    }

    /** Terminal: the driver declined. Carries the reason; feeds acceptance metrics. */
    data class Declined(val reason: DeclineReason) : OfferState {
        override val rank = 100
        override val isTerminal = true
    }

    /** Terminal: the countdown ran out. NOT a decline. */
    data object Expired : OfferState {
        override val rank = 100
        override val isTerminal = true
    }

    /** Terminal: the driver accepted but another driver won the race. */
    data object Lost : OfferState {
        override val rank = 100
        override val isTerminal = true
    }

    /** Terminal: dispatch pulled the offer. */
    data class Withdrawn(val reason: WithdrawReason) : OfferState {
        override val rank = 100
        override val isTerminal = true
    }
}

sealed interface OfferEvent {
    val seq: Seq?

    // ------------------------------------------------------------- local (seq == null)

    data class DriverAccept(val atEpochMs: Long) : OfferEvent {
        override val seq: Seq? = null
    }

    data class DriverDecline(val reason: DeclineReason, val atEpochMs: Long) : OfferEvent {
        override val seq: Seq? = null
    }

    /** A local timer fired. Its meaning depends on the state it fires in. */
    data class DeadlineElapsed(val atEpochMs: Long) : OfferEvent {
        override val seq: Seq? = null
    }

    // ------------------------------------------------------- dispatch (seq != null)

    /** The driver won the assignment. */
    data class AssignmentConfirmed(override val seq: Seq) : OfferEvent

    /** Another driver won it first. */
    data class AssignmentLost(override val seq: Seq) : OfferEvent

    /** Dispatch pulled the offer out from under the driver. */
    data class OfferWithdrawn(val reason: WithdrawReason, override val seq: Seq) : OfferEvent
}

sealed interface OfferEffect {
    /** Ask dispatch to confirm the accept won the race. */
    data class ConfirmAcceptance(val offerId: OfferId, val trip: TripRef) : OfferEffect

    data class ScheduleConfirmTimeout(val offerId: OfferId, val delayMs: Long) : OfferEffect
    data class CancelConfirmTimeout(val offerId: OfferId) : OfferEffect

    /** Report a decline (with reason) to the driver-metrics pipeline. */
    data class ReportDecline(val offerId: OfferId, val reason: DeclineReason) : OfferEffect

    /** Report an expiry to the driver-metrics pipeline — distinct from a decline. */
    data class ReportExpiry(val offerId: OfferId) : OfferEffect

    /** The driver won: start the trip machine for [trip]. */
    data class HandoffToTrip(val offerId: OfferId, val trip: TripRef) : OfferEffect

    /** The offer is over without a trip: make the driver available for the next broadcast. */
    data class ReturnDriverToPool(val offerId: OfferId) : OfferEffect

    /** The confirm round-trip has been outstanding too long. Escalate. */
    data class RaiseStuckOfferAlert(val offerId: OfferId, val stuckForMs: Long) : OfferEffect

    /** Fired exactly once when the offer reaches a terminal state. */
    data class NotifyOfferSettled(val offerId: OfferId, val state: OfferState) : OfferEffect
}

sealed interface OfferTransition {

    sealed interface Persistable : OfferTransition {
        val offer: Offer
    }

    data class Valid(
        override val offer: Offer,
        val effects: List<OfferEffect> = emptyList(),
    ) : Persistable {
        val newState: OfferState get() = offer.state
    }

    data class Ignored(override val offer: Offer, val reason: String) : Persistable

    data class Illegal(val from: OfferState, val event: OfferEvent) : OfferTransition
}

data class Offer(
    val id: OfferId,
    val state: OfferState,
    val lastSeq: Seq?,
)
