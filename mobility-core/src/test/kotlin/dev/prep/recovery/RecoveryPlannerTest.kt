package dev.prep.recovery

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * This suite IS the spec. Cold start is where every earlier session's "unknown is not over"
 * comes due: a trip caught mid-write when the process died is not a trip you may guess about.
 */
class RecoveryPlannerTest {

    private val t0 = 1_785_000_000_000L

    private fun snap(
        state: Phase,
        lastSeq: Long? = 5,
        pendingWrite: PendingWrite? = null,
        at: Long = t0,
        tripId: String = "trip_1",
    ) = TripSnapshot(tripId, state, lastSeq, pendingWrite, at)

    // ---------------------------------------------------------------- cold start

    @Nested
    inner class ColdStart {

        @Test
        fun `no snapshot on disk starts fresh`() {
            assertEquals(RecoveryAction.StartFresh, RecoveryPlanner.plan(null))
        }

        @Test
        fun `a clean active trip resumes`() {
            val s = snap(Phase.EN_ROUTE, pendingWrite = null)
            assertEquals(RecoveryAction.Resume(s), RecoveryPlanner.plan(s))
        }

        @Test
        fun `a terminal trip is discarded`() {
            val r = RecoveryPlanner.plan(snap(Phase.COMPLETED, pendingWrite = null))
            assertIs<RecoveryAction.Discard>(r)
        }

        @Test
        fun `a trip caught mid-write reconciles rather than re-running the effect`() {
            val r = RecoveryPlanner.plan(snap(Phase.ON_TRIP, pendingWrite = PendingWrite.START_LOCATION_TRACKING))
            assertIs<RecoveryAction.Reconcile>(r)
        }

        @Test
        fun `a terminal trip with an unfinished notify reconciles, it does not silently discard`() {
            // We reached terminal but may not have fired NotifyTripEnded. Blindly discarding
            // loses the notification; blindly re-firing double-notifies. Ask.
            val r = RecoveryPlanner.plan(snap(Phase.COMPLETED, pendingWrite = PendingWrite.NOTIFY_TRIP_ENDED))
            assertIs<RecoveryAction.Reconcile>(r)
        }

        @Test
        fun `a reconciling trip keeps reconciling`() {
            val r = RecoveryPlanner.plan(snap(Phase.RECONCILING, pendingWrite = null))
            assertIs<RecoveryAction.Reconcile>(r)
        }
    }

    // --------------------------------------------------------------- dual device

    @Nested
    inner class DualDevice {

        @Test
        fun `the device with the higher dispatch seq is authoritative`() {
            val local = snap(Phase.ON_TRIP, lastSeq = 9)
            val remote = snap(Phase.EN_ROUTE, lastSeq = 4)
            assertEquals(DeviceDecision.LocalAuthoritative(local), RecoveryPlanner.reconcileDevices(local, remote))
        }

        @Test
        fun `a higher remote seq wins over the local device`() {
            val local = snap(Phase.EN_ROUTE, lastSeq = 4)
            val remote = snap(Phase.ON_TRIP, lastSeq = 9)
            assertEquals(DeviceDecision.RemoteAuthoritative(remote), RecoveryPlanner.reconcileDevices(local, remote))
        }

        @Test
        fun `a device that has a seq beats one that never got one`() {
            val local = snap(Phase.SEARCHING, lastSeq = null)
            val remote = snap(Phase.EN_ROUTE, lastSeq = 0)
            assertEquals(DeviceDecision.RemoteAuthoritative(remote), RecoveryPlanner.reconcileDevices(local, remote))
        }

        @Test
        fun `at equal seq, the later write wins the tie`() {
            val local = snap(Phase.ON_TRIP, lastSeq = 7, at = t0 + 1_000)
            val remote = snap(Phase.ON_TRIP, lastSeq = 7, at = t0)
            assertEquals(DeviceDecision.LocalAuthoritative(local), RecoveryPlanner.reconcileDevices(local, remote))
        }

        @Test
        fun `identical snapshots are consistent`() {
            val s = snap(Phase.ON_TRIP, lastSeq = 7, at = t0)
            assertEquals(DeviceDecision.Consistent(s), RecoveryPlanner.reconcileDevices(s, s))
        }

        @Test
        fun `reconciling two different trips is a programming error`() {
            assertFailsWith<IllegalArgumentException> {
                RecoveryPlanner.reconcileDevices(snap(Phase.ON_TRIP, tripId = "trip_1"), snap(Phase.ON_TRIP, tripId = "trip_2"))
            }
        }
    }
}
