package dev.prep.location

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure function: (last trusted fix, incoming raw fix) -> verdict.
 *
 * Rules the tests encode:
 *
 *  1. Out-of-order and duplicate fixes are rejected by timestamp.
 *  2. A fix whose implied speed from the last one is impossible is rejected as a jump.
 *  3. A fix wider than [MAX_ACCURACY_METERS] is rejected as too coarse to route on.
 *  4. A fix with *unknown* accuracy is Tentative — never silently accepted, never rejected.
 *  5. A newer-but-much-worse fix, while the last trusted one is still fresh, is rejected:
 *     recency does not beat quality.
 *
 * Keep it pure. The caller feeds the previously accepted fix back in as [previous]; the
 * filter itself holds no state.
 */
object LocationFilter {

    /** Widest error radius we will route on. Beyond this, the fix is noise. */
    const val MAX_ACCURACY_METERS: Double = 100.0

    /** ~200 km/h. Anything faster between two fixes is a GPS jump, not a car. */
    const val MAX_SPEED_MPS: Double = 55.0

    /** How long the last trusted fix stays "fresh" enough to out-rank a worse newer one. */
    const val FRESH_WINDOW_MS: Long = 10_000

    /** How much worse a newer fix must be, relative to a fresh trusted one, to be dropped. */
    const val WORSE_ACCURACY_FACTOR: Double = 3.0

    fun accept(previous: Fix?, incoming: Fix): FixVerdict {
        TODO("Session 3: implement me — read LocationFilterTest first, it is the spec")
    }
}

/** Great-circle distance in metres. Provided — spherical trig is not the exercise. */
internal fun haversineMeters(
    lat1: Double,
    lng1: Double,
    lat2: Double,
    lng2: Double,
): Double {
    val earthRadius = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLng / 2) * sin(dLng / 2)
    return earthRadius * 2 * atan2(sqrt(a), sqrt(1 - a))
}
