package dev.prep.geofence

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure step function: (current state, fence, next fix) -> (new state, event?).
 *
 * Rules the tests encode:
 *
 *  1. A fix too coarse to trust (unknown accuracy, or wider than [MAX_USABLE_ACCURACY_M])
 *     moves nothing — it is not a crossing.
 *  2. Arrival requires a *dwell*: continuously inside the enter radius for [DWELL_MS]. A
 *     single inside fix that bounces back out fires nothing.
 *  3. Departure requires crossing an *exit* radius wider than the enter radius (hysteresis),
 *     then dwelling outside — so a car idling on the boundary does not flap.
 *  4. `ARRIVED` / `DEPARTED` each fire once, on the transition, not on every fix after.
 *
 * Keep it pure. The caller threads the returned state back in.
 */
object GeofenceDetector {

    /** Continuous time inside/outside required before firing. */
    const val DWELL_MS: Long = 15_000

    /** Exit radius = enter radius × this. Wider, so leaving takes more than entering. */
    const val EXIT_HYSTERESIS: Double = 1.3

    /** A fix wider than this cannot confirm a crossing. */
    const val MAX_USABLE_ACCURACY_M: Double = 50.0

    fun step(
        state: GeofenceState,
        fence: Geofence,
        fix: GeoFix,
    ): Pair<GeofenceState, GeofenceEvent?> {
        TODO("Session 7: implement me — read GeofenceDetectorTest first, it is the spec")
    }
}

/** Great-circle distance in metres. Provided. */
internal fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val earthRadius = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLng / 2) * sin(dLng / 2)
    return earthRadius * 2 * atan2(sqrt(a), sqrt(1 - a))
}
