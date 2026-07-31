package dev.prep.trip

/**
 * Money as minor units (paise). Never Double for money — session 9 takes this apart
 * properly; here it is just enough to carry a fare without lying about it.
 */
@JvmInline
value class Money(val minorUnits: Long) {
    init {
        require(minorUnits >= 0) { "Money cannot be negative: $minorUnits" }
    }

    override fun toString() = "₹${minorUnits / 100}.${(minorUnits % 100).toString().padStart(2, '0')}"
}

/** Client-generated, stable across retries and process death. The trip's identity. */
@JvmInline
value class TripId(val value: String)

@JvmInline
value class DriverId(val value: String)

/**
 * Monotonic ordering token stamped by the dispatch backend on every trip notification.
 *
 * The backend is the ordering authority — never wall-clock arrival order. In the real world
 * this is a Kafka offset, a `version` column, or a webhook `event_id`. Two events can be
 * delivered out of order over an unreliable mobile link; [Seq] is how you put them back.
 */
@JvmInline
value class Seq(val value: Long) : Comparable<Seq> {
    override fun compareTo(other: Seq) = value.compareTo(other.value)
}

/** Who ended the trip early, and therefore who (if anyone) owes a fee. */
enum class CancelledBy { RIDER, DRIVER, SYSTEM }

enum class CancelReason {
    NO_DRIVERS_FOUND,
    RIDER_CANCELLED,
    DRIVER_CANCELLED,
    RIDER_NO_SHOW,
    /** Dispatch pulled the trip: fraud hold, payment failure, zone shutdown. */
    SYSTEM_CANCELLED,
}

/**
 * The ride lifecycle, as reduced by the trip orchestrator reconciling local intent (rider
 * taps, connectivity, timers) against dispatch-stamped events.
 *
 * INVARIANT: [isTerminal] states never transition again. A re-request is a *new* [TripId],
 * not a transition on this one.
 *
 * [rank] is a total order over states so out-of-order dispatch notifications can be resolved
 * without trusting arrival order. A lower-ranked state may never overwrite a higher-ranked
 * one via the ordinary path — the one exception is a *local* event that deliberately steps
 * down (losing connectivity mid-trip), which the reducer must handle explicitly.
 */
sealed interface TripState {
    val rank: Int
    val isTerminal: Boolean get() = false

    /** Local intent only. Nothing has been sent to dispatch. */
    data object Idle : TripState {
        override val rank = 0
    }

    /**
     * We attempted something and do NOT know how it landed: a lost connection mid-trip, a
     * cancel whose fate dispatch hasn't confirmed. The most important state in the machine
     * — it is NOT a failure and NOT a completion, and nothing may render it as either.
     *
     * [lastKnown] is the state we were in when the world went dark, so reconciliation has
     * something to compare the backend's answer against. [sinceEpochMs] starts the stuck
     * clock.
     */
    data class Reconciling(val lastKnown: TripState, val sinceEpochMs: Long) : TripState {
        override val rank = 1
    }

    /** Request sent to dispatch; matching in progress. No driver committed yet. */
    data object Searching : TripState {
        override val rank = 2
    }

    /** A driver accepted and is driving to the pickup. */
    data class DriverEnRoute(val driver: DriverId, val etaPickupSec: Int) : TripState {
        override val rank = 3
    }

    /** Driver is at the pickup, waiting for the rider to board. */
    data class ArrivedAtPickup(val driver: DriverId) : TripState {
        override val rank = 4
    }

    /** Rider is on board. The trip is physically underway. */
    data class OnTrip(val driver: DriverId, val startedAtEpochMs: Long) : TripState {
        override val rank = 5
    }

    /** Terminal success. Rider was dropped off. */
    data class Completed(val driver: DriverId, val fare: Money) : TripState {
        override val rank = 100
        override val isTerminal = true
    }

    /** Terminal, ended early. No ride was delivered (or it was aborted). */
    data class Cancelled(val reason: CancelReason, val by: CancelledBy) : TripState {
        override val rank = 100
        override val isTerminal = true
    }
}

/**
 * Inputs to the machine.
 *
 * [seq] is null for locally-originated events (rider taps, connectivity signals, timers)
 * because the client is never the ordering authority. Dispatch-originated events always
 * carry one.
 */
sealed interface TripEvent {
    val seq: Seq?

    // ------------------------------------------------------------- local (seq == null)

    /**
     * Rider confirmed the request. Hand off to dispatch.
     *
     * Carries the wall clock because the reducer is pure: it owns no clock, and any
     * [TripState.Reconciling] it later produces needs a real origin timestamp for stuck
     * detection to be a *duration* rather than an absolute epoch.
     */
    data class RequestRide(val atEpochMs: Long) : TripEvent {
        override val seq: Seq? = null
    }

    /** Rider tapped cancel. Whether that is even allowed depends on the current state. */
    data class RiderCancel(val atEpochMs: Long) : TripEvent {
        override val seq: Seq? = null
    }

    /** The link to dispatch dropped. Tells us nothing about the trip on the other side. */
    data class ConnectivityLost(val atEpochMs: Long) : TripEvent {
        override val seq: Seq? = null
    }

    /** Local reconcile timer fired. Does NOT mean anything failed. */
    data class ReconcileDeadlineElapsed(val atEpochMs: Long) : TripEvent {
        override val seq: Seq? = null
    }

    // ------------------------------------------------------- dispatch (seq != null)

    data class Matched(
        val driver: DriverId,
        val etaPickupSec: Int,
        override val seq: Seq,
    ) : TripEvent

    data class DriverArrived(override val seq: Seq) : TripEvent

    data class TripStarted(val atEpochMs: Long, override val seq: Seq) : TripEvent

    data class TripCompleted(val fare: Money, override val seq: Seq) : TripEvent

    data class TripCancelled(
        val reason: CancelReason,
        val by: CancelledBy,
        override val seq: Seq,
    ) : TripEvent

    /** Reconciliation / match poll came back saying "still working on it". */
    data class StillSearching(override val seq: Seq) : TripEvent
}

/**
 * Side effects the machine *requests*. The reducer stays pure; an executor performs these.
 * Effects-as-data is what makes the whole lifecycle unit-testable without mocks.
 */
sealed interface TripEffect {
    /** Ask dispatch to find a driver. */
    data class RequestDispatch(val tripId: TripId) : TripEffect

    /** Begin/end the location stream. Entering an active state starts it; terminal stops it. */
    data class StartLocationTracking(val tripId: TripId) : TripEffect
    data class StopLocationTracking(val tripId: TripId) : TripEffect

    /** Reconciliation polling, mirrored on the "unknown" states (Searching, Reconciling). */
    data class ScheduleReconcile(val tripId: TripId, val delayMs: Long) : TripEffect
    data class CancelReconcile(val tripId: TripId) : TripEffect

    /** Fired exactly once when the trip reaches a terminal state. */
    data class NotifyTripEnded(val tripId: TripId, val state: TripState) : TripEffect

    /** Escalate to a human / on-call: a trip has been unresolved too long. */
    data class RaiseStuckTripAlert(val tripId: TripId, val stuckForMs: Long) : TripEffect
}

/**
 * The three-way outcome. Most implementations have two (valid / invalid), and that
 * conflation is a real production bug: a duplicate dispatch webhook is *expected* and must
 * be silently absorbed, whereas a genuinely impossible transition is a code defect that
 * must be alarmed on. `Ignored` and `Illegal` are not the same event.
 */
sealed interface TransitionResult {

    /**
     * Both non-[Illegal] outcomes carry the snapshot to persist.
     *
     * Deliberate: the sequence high-water mark must advance atomically with the state, and
     * an *ignored* event can still be the freshest thing dispatch has told us. Returning a
     * bare state would push that coupling onto every call site, where a crash between the
     * two writes silently disables replay protection.
     */
    sealed interface Persistable : TransitionResult {
        val trip: Trip
    }

    data class Valid(
        override val trip: Trip,
        val effects: List<TripEffect> = emptyList(),
    ) : Persistable {
        val newState: TripState get() = trip.state
    }

    /** Expected no-op: duplicate delivery, stale sequence, replay after terminal. */
    data class Ignored(
        override val trip: Trip,
        val reason: String,
    ) : Persistable

    /** Impossible given the current state. A bug. Must be loud. */
    data class Illegal(val from: TripState, val event: TripEvent) : TransitionResult
}

/** Snapshot persisted to disk. [lastSeq] is what makes replay safe across process death. */
data class Trip(
    val id: TripId,
    val state: TripState,
    val lastSeq: Seq?,
)
