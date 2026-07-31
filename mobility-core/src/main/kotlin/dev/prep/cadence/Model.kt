package dev.prep.cadence

/** Where the driver is in the trip lifecycle — the primary driver of how often we sample. */
enum class TripPhase {
    /** Offline. Not taking trips. The one and only place sampling legitimately goes OFF. */
    NO_TRIP,

    /** Online, waiting for an offer. We still need coarse location for dispatch matching. */
    WAITING,

    /** Driving to the pickup. Safety- and ETA-critical. */
    TO_PICKUP,

    /** Rider on board. Fare- and safety-critical. */
    ON_TRIP,
}

/** The power/accuracy tier requested from the location provider. */
enum class AccuracyTier { HIGH, BALANCED, LOW_POWER, PASSIVE }

/**
 * Everything the policy needs to choose a cadence. All of it is a snapshot the caller reads
 * once; the policy is pure and reads no globals.
 */
data class CadenceInputs(
    val phase: TripPhase,
    val speedMps: Double,
    val batteryPct: Int,
    val isCharging: Boolean,
    val isDozing: Boolean,
    val isForeground: Boolean,
)

/**
 * The chosen cadence. Note what it is NOT: it is almost never [Off].
 *
 * The whole spirit of this session is **degraded is not off.** A dying battery on an active
 * trip earns a longer interval and a cheaper accuracy tier — not a black hole in the trip.
 * The only input that yields [Off] is being genuinely offline ([TripPhase.NO_TRIP]).
 */
sealed interface CadencePlan {
    data class Sampling(val intervalMs: Long, val accuracy: AccuracyTier) : CadencePlan
    data object Off : CadencePlan
}
