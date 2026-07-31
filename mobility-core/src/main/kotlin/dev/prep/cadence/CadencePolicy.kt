package dev.prep.cadence

/**
 * Pure policy: a snapshot of the world -> a sampling cadence. No timers, no sensors.
 *
 * Rules the tests encode:
 *
 *  1. Only [TripPhase.NO_TRIP] yields [CadencePlan.Off]. Everything else samples.
 *  2. Active phases (TO_PICKUP, ON_TRIP) start at HIGH accuracy and a tight interval.
 *  3. Faster speed tightens the interval; a stop relaxes it.
 *  4. Low battery while NOT charging degrades a tier and lengthens the interval — but on an
 *     active phase it never drops below BALANCED and never goes Off. Charging cancels the
 *     degradation.
 *  5. Doze in the background lengthens the interval (active phases keep tracking via the
 *     foreground service); a waiting driver falls back to a PASSIVE trickle, still not Off.
 *  6. The interval is clamped to [MIN_INTERVAL_MS, MAX_INTERVAL_MS].
 *
 * Keep it pure and total.
 */
object CadencePolicy {

    const val LOW_BATTERY_PCT: Int = 15
    const val HIGH_SPEED_MPS: Double = 15.0
    const val STOPPED_MPS: Double = 1.0

    const val MIN_INTERVAL_MS: Long = 2_000
    const val MAX_INTERVAL_MS: Long = 300_000
    const val DOZE_MIN_ACTIVE_MS: Long = 10_000
    const val PASSIVE_INTERVAL_MS: Long = 300_000

    const val WAITING_BASE_MS: Long = 20_000
    const val TO_PICKUP_BASE_MS: Long = 6_000
    const val ON_TRIP_BASE_MS: Long = 4_000

    fun decide(inputs: CadenceInputs): CadencePlan {
        TODO("Session 6: implement me — read CadencePolicyTest first, it is the spec")
    }
}
