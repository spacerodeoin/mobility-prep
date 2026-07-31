package dev.prep.location

/**
 * A single raw location fix off the fused provider.
 *
 * [accuracyMeters] is nullable on purpose. `null` does not mean "perfect" and it does not
 * mean "garbage" — it means *the provider gave us no horizontal-accuracy estimate*. A cell /
 * wifi fix with no error radius, a fix restored from a stale cache, a coarse-location grant.
 * The entire session turns on refusing to fold that third thing into either of the first two.
 */
data class Fix(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Double?,
    val atEpochMs: Long,
    val provider: Provider,
) {
    enum class Provider { GPS, FUSED, NETWORK, CACHED }
}

enum class RejectReason {
    /** Arrived out of order — older than the fix we already trust. */
    STALE_TIMESTAMP,

    /** Same instant as the last fix. A duplicate delivery, not new information. */
    DUPLICATE_TIMESTAMP,

    /** The implied speed between fixes is physically impossible. A GPS jump / multipath. */
    IMPLAUSIBLE_SPEED,

    /** The error radius is wider than we will ever route on. */
    POOR_ACCURACY,

    /**
     * Newer, but markedly worse than a fix we still trust and that is still fresh. Recency
     * is not quality: snapping to this would jump the marker off the road for no reason.
     */
    WORSE_THAN_FRESH,
}

enum class TentativeReason {
    /** The provider reported no accuracy estimate. Usable, but nobody should route hard on it. */
    UNKNOWN_ACCURACY,
}

/**
 * The verdict on a single fix. Three outcomes, not two.
 *
 * [Tentative] is the whole point: a fix we will pass downstream but flag as low-trust, so a
 * geofence (session 7) or a map-snap can treat it more cautiously than an [Accept]. Squash it
 * into `Accept` and you route on a lie; squash it into `Reject` and you go dark every time
 * the provider drops its accuracy estimate — which on a cheap phone in a tunnel is constantly.
 */
sealed interface FixVerdict {
    data class Accept(val fix: Fix) : FixVerdict
    data class Tentative(val fix: Fix, val reason: TentativeReason) : FixVerdict
    data class Reject(val reason: RejectReason) : FixVerdict
}
