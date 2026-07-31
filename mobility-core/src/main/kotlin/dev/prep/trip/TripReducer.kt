package dev.prep.trip

/**
 * Pure function: (current trip, incoming event) -> outcome.
 *
 * Rules you must satisfy (the tests encode all of them):
 *
 *  1. Terminal states absorb everything. Never transition out of Completed/Cancelled.
 *  2. Out-of-order dispatch events are dropped by sequence, not by arrival time.
 *  3. A duplicate event (same seq, or a lower-ranked state after a higher one) is
 *     Ignored — never Illegal. Dispatch delivery is at-least-once.
 *  4. A lost connection produces Reconciling, never Cancelled or Completed. You do not
 *     know the outcome, so you may not name one.
 *  5. Entering an active driving state (DriverEnRoute and beyond) starts location
 *     tracking; reaching terminal stops it. Entering an "unknown" state (Searching,
 *     Reconciling) schedules a reconcile; leaving it cancels the reconcile.
 *  6. Reaching a terminal state must emit exactly one NotifyTripEnded.
 *  7. Genuinely impossible transitions return Illegal so we can alarm on them.
 *
 * Keep this function free of I/O, clocks, and randomness. Everything time-dependent
 * arrives inside the event.
 */
object TripReducer {

    /** How long a trip may sit unresolved before we escalate to a human. */
    const val STUCK_THRESHOLD_MS: Long = 2 * 60 * 1000

    /** Backoff for the next reconciliation / match poll. */
    const val RECONCILE_DELAY_MS: Long = 3_000

    fun reduce(trip: Trip, event: TripEvent): TransitionResult {
        TODO("Session 1: implement me — read TripReducerTest first, it is the spec")
    }
}
