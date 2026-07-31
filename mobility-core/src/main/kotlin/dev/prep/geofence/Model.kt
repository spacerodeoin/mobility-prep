package dev.prep.geofence

/** A circular geofence: the pickup point, the dropoff, a surge zone boundary. */
data class Geofence(
    val centerLat: Double,
    val centerLng: Double,
    val radiusMeters: Double,
)

/** A location sample, trimmed to what the detector needs. `accuracyMeters == null` = unknown. */
data class GeoFix(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Double?,
    val atEpochMs: Long,
)

/**
 * Where we are relative to the fence, with the two intermediate states that stop false
 * fires. You do not fire "arrived" the instant a single fix lands inside — a GPS spike does
 * that from a block away. You require a *dwell*: continuously inside for a while.
 */
sealed interface GeofenceState {
    data object Outside : GeofenceState

    /** Geometrically inside, but the dwell timer has not elapsed yet. No arrival fired. */
    data class Approaching(val enteredAtEpochMs: Long) : GeofenceState

    /** Dwelled inside; arrival has fired. */
    data object Inside : GeofenceState

    /** Past the exit hysteresis radius, waiting out the dwell before firing departure. */
    data class Leaving(val leftAtEpochMs: Long) : GeofenceState
}

/**
 * What crossed. `null` from the detector means "no boundary event this fix" — the common case.
 *
 * Note this is a *binary* signal: `Arrived` or not. Hold that thought for the deficiency.
 */
enum class GeofenceEvent { ARRIVED, DEPARTED }
