package dev.prep.trip

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * This suite IS the spec. Read it top to bottom before writing a line of the reducer.
 * The groups are ordered by how often each one shows up as a real production incident on a
 * ride-hailing trip service.
 */
class TripReducerTest {

    private val id = TripId("trip_local_001")
    private val driver = DriverId("drv_42")
    private val fare = Money(238_00)

    /** A realistic wall clock. Small fake epochs hide absolute-vs-duration bugs. */
    private val now = 1_785_000_000_000L

    private fun trip(state: TripState, lastSeq: Seq? = null) =
        Trip(id = id, state = state, lastSeq = lastSeq)

    private fun reduce(state: TripState, event: TripEvent, lastSeq: Seq? = null) =
        TripReducer.reduce(trip(state, lastSeq), event)

    private fun valid(state: TripState, event: TripEvent, lastSeq: Seq? = null) =
        reduce(state, event, lastSeq).let {
            assertIs<TransitionResult.Valid>(it, "expected Valid but got $it")
            it
        }

    // ---------------------------------------------------------------- happy path

    @Nested
    inner class HappyPath {

        @Test
        fun `request ride moves Idle to Searching and asks dispatch to find a driver`() {
            val r = valid(TripState.Idle, TripEvent.RequestRide(now))

            assertEquals(TripState.Searching, r.newState)
            assertTrue(
                r.effects.contains(TripEffect.RequestDispatch(id)),
                "requesting must hand off to dispatch; effects were ${r.effects}",
            )
            assertTrue(
                r.effects.any { it is TripEffect.ScheduleReconcile },
                "a search nobody polls never times out; effects were ${r.effects}",
            )
        }

        @Test
        fun `a match moves Searching to DriverEnRoute, starts location, stops the match poll`() {
            val r = valid(TripState.Searching, TripEvent.Matched(driver, etaPickupSec = 240, Seq(1)))

            assertEquals(TripState.DriverEnRoute(driver, 240), r.newState)
            assertTrue(
                r.effects.contains(TripEffect.StartLocationTracking(id)),
                "a committed driver means we start tracking; effects were ${r.effects}",
            )
            assertTrue(
                r.effects.contains(TripEffect.CancelReconcile(id)),
                "leaving Searching must stop the match poll; effects were ${r.effects}",
            )
        }

        @Test
        fun `driver arrived carries the driver forward from the en-route state`() {
            val r = valid(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.DriverArrived(Seq(2)),
                lastSeq = Seq(1),
            )
            assertEquals(TripState.ArrivedAtPickup(driver), r.newState)
        }

        @Test
        fun `trip started moves ArrivedAtPickup to OnTrip`() {
            val r = valid(
                TripState.ArrivedAtPickup(driver),
                TripEvent.TripStarted(atEpochMs = now, Seq(3)),
                lastSeq = Seq(2),
            )
            assertEquals(TripState.OnTrip(driver, now), r.newState)
        }

        @Test
        fun `trip completed from OnTrip is terminal success, notifies once, stops tracking`() {
            val r = valid(
                TripState.OnTrip(driver, startedAtEpochMs = now),
                TripEvent.TripCompleted(fare, Seq(5)),
                lastSeq = Seq(4),
            )
            assertEquals(TripState.Completed(driver, fare), r.newState)
            assertEquals(
                1,
                r.effects.count { it is TripEffect.NotifyTripEnded },
                "terminal must notify exactly once; effects were ${r.effects}",
            )
            assertTrue(
                r.effects.contains(TripEffect.StopLocationTracking(id)),
                "a finished trip must stop draining the battery; effects were ${r.effects}",
            )
        }

        @Test
        fun `rider cancel before any driver is committed is a clean terminal cancel`() {
            val r = valid(TripState.Searching, TripEvent.RiderCancel(now))
            assertEquals(TripState.Cancelled(CancelReason.RIDER_CANCELLED, CancelledBy.RIDER), r.newState)
        }
    }

    // ------------------------------------------------------- terminal absorption

    @Nested
    inner class TerminalStatesAbsorbEverything {

        @Test
        fun `a late cancellation after completion is ignored not applied`() {
            // Real incident shape: a completion webhook and a stale cancel race. Apply the
            // cancel and you just told a rider their finished, paid trip never happened.
            val r = reduce(
                TripState.Completed(driver, fare),
                TripEvent.TripCancelled(CancelReason.SYSTEM_CANCELLED, CancelledBy.SYSTEM, Seq(99)),
                lastSeq = Seq(5),
            )
            assertIs<TransitionResult.Ignored>(r, "got $r")
        }

        @Test
        fun `a late completion after cancellation is ignored`() {
            val r = reduce(
                TripState.Cancelled(CancelReason.RIDER_CANCELLED, CancelledBy.RIDER),
                TripEvent.TripCompleted(fare, Seq(99)),
                lastSeq = Seq(5),
            )
            assertIs<TransitionResult.Ignored>(r, "got $r")
        }

        @Test
        fun `replaying the same completion is ignored and emits no second notification`() {
            val r = reduce(
                TripState.Completed(driver, fare),
                TripEvent.TripCompleted(fare, Seq(5)),
                lastSeq = Seq(5),
            )
            assertIs<TransitionResult.Ignored>(r, "duplicate completion webhook must be a no-op; got $r")
        }
    }

    // -------------------------------------------------------- out-of-order events

    @Nested
    inner class OutOfOrderDelivery {

        @Test
        fun `a lower sequence arriving after a higher one is dropped`() {
            val r = reduce(
                TripState.OnTrip(driver, now),
                TripEvent.DriverArrived(Seq(3)),
                lastSeq = Seq(7),
            )
            assertIs<TransitionResult.Ignored>(r, "stale seq must be dropped; got $r")
        }

        @Test
        fun `an equal sequence is dropped as a duplicate`() {
            val r = reduce(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.Matched(driver, 60, Seq(4)),
                lastSeq = Seq(4),
            )
            assertIs<TransitionResult.Ignored>(r, "got $r")
        }

        @Test
        fun `a higher sequence is applied`() {
            val r = valid(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.DriverArrived(Seq(5)),
                lastSeq = Seq(4),
            )
            assertEquals(TripState.ArrivedAtPickup(driver), r.newState)
        }

        @Test
        fun `locally originated events have no sequence and are never seq-filtered`() {
            // Request / cancel / connectivity / timers must work even when lastSeq is ahead.
            val r = valid(TripState.Idle, TripEvent.RequestRide(now), lastSeq = Seq(900))
            assertEquals(TripState.Searching, r.newState)
        }

        @Test
        fun `a still-searching poll never downgrades an already advanced trip`() {
            // A match-poll result raced ahead of the trip: seq is newer, truth is older.
            // Rank must protect us even when sequence says "apply this".
            val r = reduce(
                TripState.OnTrip(driver, now),
                TripEvent.StillSearching(Seq(9)),
                lastSeq = Seq(4),
            )
            assertIs<TransitionResult.Ignored>(
                r,
                "a still-searching poll must not walk an in-progress trip backwards; got $r",
            )
        }
    }

    // ---------------------------------------------------- unknown is not over

    @Nested
    inner class UnknownIsNotOver {

        @Test
        fun `connectivity lost mid-trip produces Reconciling, never Completed or Cancelled`() {
            val r = valid(
                TripState.OnTrip(driver, now),
                TripEvent.ConnectivityLost(atEpochMs = now + 5_000),
            )
            val reconciling = assertIs<TripState.Reconciling>(
                r.newState,
                "a dead link tells you nothing about the trip; got ${r.newState}",
            )
            assertEquals(
                TripState.OnTrip(driver, now),
                reconciling.lastKnown,
                "reconciliation needs to know what it is reconciling against",
            )
        }

        @Test
        fun `entering Reconciling schedules a reconcile poll`() {
            val r = valid(
                TripState.DriverEnRoute(driver, 120),
                TripEvent.ConnectivityLost(now),
            )
            assertTrue(
                r.effects.any { it is TripEffect.ScheduleReconcile },
                "a Reconciling trip nobody polls is a lost trip; effects were ${r.effects}",
            )
        }

        @Test
        fun `losing connectivity does not stop location tracking`() {
            // The trip is still happening; we just can't talk to the backend. Keep the
            // stream running and buffer it (that is session 4's whole job).
            val r = valid(
                TripState.OnTrip(driver, now),
                TripEvent.ConnectivityLost(now),
            )
            assertTrue(
                r.effects.none { it is TripEffect.StopLocationTracking },
                "we must not go blind mid-trip; effects were ${r.effects}",
            )
        }

        @Test
        fun `a reconcile deadline past the threshold escalates without changing state`() {
            val r = valid(
                TripState.Reconciling(TripState.OnTrip(driver, now), sinceEpochMs = now),
                TripEvent.ReconcileDeadlineElapsed(atEpochMs = now + TripReducer.STUCK_THRESHOLD_MS + 1),
            )
            assertIs<TripState.Reconciling>(
                r.newState,
                "we still do not know the outcome, so the state cannot change",
            )
            assertTrue(
                r.effects.any { it is TripEffect.RaiseStuckTripAlert },
                "a trip stuck too long must page a human; effects were ${r.effects}",
            )
        }

        @Test
        fun `a reconcile deadline before the threshold just keeps polling`() {
            val r = valid(
                TripState.Reconciling(TripState.OnTrip(driver, now), sinceEpochMs = now),
                TripEvent.ReconcileDeadlineElapsed(atEpochMs = now + 5_000),
            )
            assertTrue(r.effects.any { it is TripEffect.ScheduleReconcile })
            assertTrue(r.effects.none { it is TripEffect.RaiseStuckTripAlert })
        }

        @Test
        fun `reconciliation resolving to completion ends the trip and stops the poll`() {
            // We lost the link during the ride; the backend now confirms it completed.
            val r = valid(
                TripState.Reconciling(TripState.OnTrip(driver, now), sinceEpochMs = now),
                TripEvent.TripCompleted(fare, Seq(5)),
                lastSeq = Seq(4),
            )
            assertEquals(TripState.Completed(driver, fare), r.newState)
            assertTrue(r.effects.contains(TripEffect.CancelReconcile(id)))
            assertTrue(r.effects.contains(TripEffect.StopLocationTracking(id)))
            assertEquals(1, r.effects.count { it is TripEffect.NotifyTripEnded })
        }

        @Test
        fun `rider cancel while a driver is en route degrades to Reconciling, not Cancelled`() {
            // A driver is committed and may already be moving. Whether a fee applies is the
            // backend's call — declaring Cancelled locally is how you waive a fee you owe
            // or charge one you don't.
            val r = valid(
                TripState.DriverEnRoute(driver, 90),
                TripEvent.RiderCancel(now),
            )
            val reconciling = assertIs<TripState.Reconciling>(r.newState, "got ${r.newState}")
            assertEquals(TripState.DriverEnRoute(driver, 90), reconciling.lastKnown)
        }
    }

    // ------------------------------------------------------------ illegal, be loud

    @Nested
    inner class IllegalTransitions {

        @Test
        fun `rider cancel while on trip is illegal, not ignored`() {
            // The UI should never have offered Cancel here. That is a bug worth alarming on.
            val r = reduce(TripState.OnTrip(driver, now), TripEvent.RiderCancel(now))
            assertIs<TransitionResult.Illegal>(r, "got $r")
        }

        @Test
        fun `a completion arriving before the trip ever started is illegal`() {
            val r = reduce(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.TripCompleted(fare, Seq(2)),
                lastSeq = Seq(1),
            )
            assertIs<TransitionResult.Illegal>(r, "got $r")
        }

        @Test
        fun `driver arrived while still searching has no driver and is illegal`() {
            val r = reduce(
                TripState.Searching,
                TripEvent.DriverArrived(Seq(2)),
                lastSeq = Seq(1),
            )
            assertIs<TransitionResult.Illegal>(r, "got $r")
        }

        @Test
        fun `every dispatch event for a never-requested trip is illegal`() {
            // Write-ahead ordering: Searching is persisted before the dispatch call, so the
            // backend cannot hold a reference to a trip still in Idle. One rule for all
            // dispatch events — not a per-event judgement call.
            val events = listOf(
                TripEvent.Matched(driver, 60, Seq(1)),
                TripEvent.DriverArrived(Seq(1)),
                TripEvent.TripStarted(now, Seq(1)),
                TripEvent.TripCompleted(fare, Seq(1)),
                TripEvent.TripCancelled(CancelReason.SYSTEM_CANCELLED, CancelledBy.SYSTEM, Seq(1)),
                TripEvent.StillSearching(Seq(1)),
            )
            events.forEach { event ->
                assertIs<TransitionResult.Illegal>(
                    reduce(TripState.Idle, event),
                    "dispatch event $event on an Idle trip must be Illegal",
                )
            }
        }
    }

    // ------------------------------------------------- rank & sequence discipline

    @Nested
    inner class RankAndSequenceDiscipline {

        @Test
        fun `connectivity loss records the wall clock so stuck detection measures a duration`() {
            // The bug: sinceEpochMs hardcoded to 0 makes stuckFor == absolute epoch, so
            // every reconciling trip trips the alert on its first poll tick.
            val lost = valid(TripState.OnTrip(driver, now), TripEvent.ConnectivityLost(atEpochMs = now))
            val reconciling = assertIs<TripState.Reconciling>(lost.newState)
            assertEquals(now, reconciling.sinceEpochMs)

            // Feed the reducer its own output — 10s later must NOT be stuck.
            val tick = TripReducer.reduce(
                lost.trip,
                TripEvent.ReconcileDeadlineElapsed(atEpochMs = now + 10_000),
            )
            assertIs<TransitionResult.Valid>(tick)
            assertTrue(
                tick.effects.none { it is TripEffect.RaiseStuckTripAlert },
                "a 10s-old reconcile is not stuck; effects were ${tick.effects}",
            )
        }

        @Test
        fun `a deadline firing after the trip advanced is ignored, not illegal`() {
            // The reconcile timer is best-effort and always races the backend event.
            val r = reduce(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.ReconcileDeadlineElapsed(atEpochMs = now),
            )
            assertIs<TransitionResult.Ignored>(r, "timer races must not page on-call; got $r")
        }

        @Test
        fun `a valid transition advances the sequence high-water mark atomically`() {
            val r = valid(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.DriverArrived(Seq(5)),
                lastSeq = Seq(4),
            )
            assertEquals(Seq(5), r.trip.lastSeq, "state and seq must move together")
            assertEquals(TripState.ArrivedAtPickup(driver), r.trip.state)
        }

        @Test
        fun `a fresher sequence is recorded even when the transition is ignored`() {
            // The rank guard blocked the downgrade, but seq=9 is still the newest thing the
            // backend has told us. Forget it and a later seq=5 sneaks past the gate.
            val ignored = reduce(
                TripState.OnTrip(driver, now),
                TripEvent.StillSearching(Seq(9)),
                lastSeq = Seq(4),
            )
            assertIs<TransitionResult.Ignored>(ignored)
            assertEquals(Seq(9), ignored.trip.lastSeq)

            // Now prove the follow-on: an older event must be rejected by the gate.
            val stale = TripReducer.reduce(
                ignored.trip,
                TripEvent.TripCompleted(fare, Seq(5)),
            )
            assertIs<TransitionResult.Ignored>(
                stale,
                "seq 5 is older than the recorded 9 and must not complete; got $stale",
            )
        }

        @Test
        fun `local events never advance the sequence high-water mark`() {
            val r = valid(
                TripState.OnTrip(driver, now),
                TripEvent.ConnectivityLost(atEpochMs = now + 30_000),
                lastSeq = Seq(4),
            )
            assertEquals(Seq(4), r.trip.lastSeq, "the client is not the ordering authority")
        }

        @Test
        fun `a reassignment to a new driver is applied despite equal rank`() {
            // Same state class, same rank, genuinely new fact. Dropping it strands the rider
            // waiting on a driver who is no longer coming.
            val other = DriverId("drv_99")
            val r = valid(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.Matched(other, etaPickupSec = 300, Seq(2)),
                lastSeq = Seq(1),
            )
            assertEquals(TripState.DriverEnRoute(other, 300), r.newState)
        }

        @Test
        fun `an identical repeated match is a no-op`() {
            val r = reduce(
                TripState.DriverEnRoute(driver, 60),
                TripEvent.Matched(driver, 60, Seq(2)),
                lastSeq = Seq(1),
            )
            assertIs<TransitionResult.Ignored>(r, "same match payload must not re-fire; got $r")
        }
    }

    // --------------------------------------------------------- effect discipline

    @Nested
    inner class EffectDiscipline {

        @Test
        fun `no transition emits both a schedule and a cancel reconcile for the same trip`() {
            val cases = listOf(
                TripState.Idle to TripEvent.RequestRide(now),
                TripState.Searching to TripEvent.Matched(driver, 60, Seq(1)),
                TripState.OnTrip(driver, now) to TripEvent.ConnectivityLost(now),
                TripState.OnTrip(driver, now) to TripEvent.TripCompleted(fare, Seq(1)),
            )
            cases.forEach { (state, event) ->
                val r = valid(state, event)
                val schedules = r.effects.count { it is TripEffect.ScheduleReconcile }
                val cancels = r.effects.count { it is TripEffect.CancelReconcile }
                assertTrue(
                    schedules == 0 || cancels == 0,
                    "$state + $event emitted both schedule and cancel: ${r.effects}",
                )
            }
        }

        @Test
        fun `a terminal reached from a state that never tracked does not stop tracking`() {
            // Rider cancelled during Searching: location was never started, so there is
            // nothing to stop. Emitting a stop for a stream that never ran is a lie the
            // executor has to defend against.
            val r = valid(TripState.Searching, TripEvent.RiderCancel(now))
            assertEquals(TripState.Cancelled(CancelReason.RIDER_CANCELLED, CancelledBy.RIDER), r.newState)
            assertTrue(
                r.effects.none { it is TripEffect.StopLocationTracking },
                "nothing was tracking; effects were ${r.effects}",
            )
        }

        @Test
        fun `ignored transitions never carry effects`() {
            val r = reduce(
                TripState.Completed(driver, fare),
                TripEvent.TripCompleted(fare, Seq(5)),
                lastSeq = Seq(5),
            )
            assertIs<TransitionResult.Ignored>(r)
            // Nothing to assert on effects — Ignored carries none by construction.
            // That is the point: the type makes the bug unrepresentable.
        }
    }
}
