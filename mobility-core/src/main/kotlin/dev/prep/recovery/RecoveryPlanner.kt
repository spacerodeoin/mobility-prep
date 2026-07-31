package dev.prep.recovery

/**
 * Pure cold-start and dual-device reconciliation. No I/O — the caller loads the snapshot(s)
 * from disk and executes the returned plan.
 *
 * Rules the tests encode:
 *
 *  1. No snapshot → `StartFresh`.
 *  2. A terminal snapshot → `Discard` (already ended).
 *  3. An outstanding `pendingWrite` → `Reconcile` (the effect's fate is unknown; do not
 *     re-run it).
 *  4. A `RECONCILING` snapshot → `Reconcile` (continue what was already in progress).
 *  5. Otherwise → `Resume`.
 *  6. Between two devices on one account, the higher dispatch `lastSeq` wins; ties break on
 *     the later write; identical snapshots are `Consistent`.
 *
 * Keep it pure and total.
 */
object RecoveryPlanner {

    fun plan(snapshot: TripSnapshot?): RecoveryAction {
        TODO("Session 10: implement me — read RecoveryPlannerTest first, it is the spec")
    }

    /** Resolve two snapshots for the *same* trip id from two devices. */
    fun reconcileDevices(local: TripSnapshot, remote: TripSnapshot): DeviceDecision {
        TODO("Session 10: implement me")
    }
}
