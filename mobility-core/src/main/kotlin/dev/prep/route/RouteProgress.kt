package dev.prep.route

/**
 * Pure update: (current progress, fresh reading) -> new progress.
 *
 * Rules the tests encode:
 *
 *  1. An untrusted reading (unknown accuracy, or wider than [MAX_ACCURACY_M]) leaves the
 *     state exactly as it was.
 *  2. Distance remaining never increases on noise: a backward move smaller than
 *     [REROUTE_THRESHOLD_M] is held at the previous value.
 *  3. A backward move of at least [REROUTE_THRESHOLD_M] is accepted as a reroute and drops
 *     confidence to LOW.
 *  4. Forward progress is accepted at HIGH confidence.
 *  5. When the car is stopped (speed below [MIN_PROGRESS_SPEED_MPS]) the ETA is held at its
 *     last trusted value — never recomputed to infinity — and confidence is no better than
 *     MEDIUM.
 *
 * Keep it pure.
 */
object RouteProgress {

    const val MAX_ACCURACY_M: Double = 60.0
    const val REROUTE_THRESHOLD_M: Double = 200.0
    const val MIN_PROGRESS_SPEED_MPS: Double = 1.0

    fun update(state: ProgressState, reading: ProgressReading): ProgressState {
        TODO("Session 8: implement me — read RouteProgressTest first, it is the spec")
    }
}
