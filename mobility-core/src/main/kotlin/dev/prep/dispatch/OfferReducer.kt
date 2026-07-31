package dev.prep.dispatch

/**
 * Pure function: (current offer, incoming event) -> outcome.
 *
 * Rules the tests encode:
 *
 *  1. Terminal states absorb everything. A late confirm after a withdrawal does not
 *     resurrect the offer.
 *  2. Dispatch events are ordered by sequence, not arrival time.
 *  3. A duplicate accept while already awaiting confirm is Ignored, never Illegal.
 *  4. An expiry is its own terminal state, distinct from a decline. Never one dressed
 *     as the other.
 *  5. Accepting does not assign — it moves to AwaitingConfirm and asks dispatch. You never
 *     start the trip off a local accept alone; another driver may have won the race.
 *  6. Reaching terminal emits exactly one NotifyOfferSettled.
 *  7. Genuinely impossible transitions return Illegal.
 *
 * Keep this pure. Every timestamp arrives inside the event.
 */
object OfferReducer {

    /** How long the confirm round-trip may hang before we escalate. */
    const val CONFIRM_STUCK_THRESHOLD_MS: Long = 15 * 1000

    /** Backoff for the next confirm-timeout poll. */
    const val CONFIRM_POLL_DELAY_MS: Long = 2_000

    fun reduce(offer: Offer, event: OfferEvent): OfferTransition {
        TODO("Session 2: implement me — read OfferReducerTest first, it is the spec")
    }
}
