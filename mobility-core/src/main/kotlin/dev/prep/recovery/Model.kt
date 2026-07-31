package dev.prep.recovery

/** A trimmed trip phase — enough to decide recovery without pulling in session 1's reducer. */
enum class Phase {
    SEARCHING,
    EN_ROUTE,
    ON_TRIP,
    RECONCILING,
    COMPLETED,
    CANCELLED,
    ;

    val isTerminal: Boolean get() = this == COMPLETED || this == CANCELLED
}

/**
 * The side effect a transition was about to execute when the process died.
 *
 * This is the write-ahead marker. You persist it *before* running the effect and clear it
 * *after*. If it survives a crash, the effect's fate is unknown — it may have run, or not —
 * and that uncertainty is the whole point: you reconcile, you do not blindly re-run it.
 */
enum class PendingWrite {
    REQUEST_DISPATCH,
    START_LOCATION_TRACKING,
    NOTIFY_TRIP_ENDED,
}

/**
 * What we found on disk at cold start. [lastSeq] is the dispatch high-water mark;
 * [updatedAtEpochMs] is when this snapshot was last written.
 */
data class TripSnapshot(
    val tripId: String,
    val state: Phase,
    val lastSeq: Long?,
    val pendingWrite: PendingWrite?,
    val updatedAtEpochMs: Long,
)

/**
 * The plan for a cold start. The crux is [Reconcile] vs [Resume]: a trip that was mid-write
 * when the process died must reconcile, because re-running the effect could dispatch a second
 * car or double-fire a notification — while a cleanly-persisted trip can just resume.
 */
sealed interface RecoveryAction {
    /** No trip on disk. Boot into the idle state. */
    data object StartFresh : RecoveryAction

    /** Clean active trip, no outstanding write. Pick up where we left off. */
    data class Resume(val snapshot: TripSnapshot) : RecoveryAction

    /** We do not know the true state — go ask dispatch before doing anything. */
    data class Reconcile(val snapshot: TripSnapshot, val reason: String) : RecoveryAction

    /** Already ended. Nothing to resume. */
    data class Discard(val snapshot: TripSnapshot, val reason: String) : RecoveryAction
}

/** Which of two devices' snapshots for the same trip is authoritative. */
sealed interface DeviceDecision {
    data class LocalAuthoritative(val snapshot: TripSnapshot) : DeviceDecision
    data class RemoteAuthoritative(val snapshot: TripSnapshot) : DeviceDecision
    data class Consistent(val snapshot: TripSnapshot) : DeviceDecision
}
