package dev.prep.route

/** How much we trust the current progress/ETA. Rides show this as a subtle UI signal. */
enum class Confidence { HIGH, MEDIUM, LOW }

/**
 * The running progress toward the destination.
 *
 * [distanceRemainingMeters] is the value the whole session protects: it must be **monotonic
 * non-increasing** except on a genuine reroute. Let it wander up on GPS noise and the rider's
 * ETA ticks backwards and the route line jumps — the single most complained-about bug in any
 * navigation UI.
 */
data class ProgressState(
    val distanceRemainingMeters: Double,
    val updatedAtEpochMs: Long,
    val etaSeconds: Long,
    val confidence: Confidence,
)

/**
 * A fresh reading of progress: a snapped distance-to-destination, the current speed, and how
 * good the underlying fix was. `accuracyMeters == null` = unknown.
 */
data class ProgressReading(
    val rawRemainingMeters: Double,
    val speedMps: Double,
    val accuracyMeters: Double?,
    val atEpochMs: Long,
)
