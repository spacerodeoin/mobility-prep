package dev.prep.dispatch

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * This suite IS the spec. The offer starts life in [OfferState.Offered]; there is no
 * "create" step. The theme running through every group: **an expiry is not a decline, and a
 * local accept is not an assignment.**
 */
class OfferReducerTest {

    private val id = OfferId("offer_001")
    private val trip = TripRef("trip_777")
    private val now = 1_785_000_000_000L
    private val expiresAt = now + 15_000

    private fun offer(state: OfferState, lastSeq: Seq? = null) =
        Offer(id = id, state = state, lastSeq = lastSeq)

    private fun reduce(state: OfferState, event: OfferEvent, lastSeq: Seq? = null) =
        OfferReducer.reduce(offer(state, lastSeq), event)

    private fun valid(state: OfferState, event: OfferEvent, lastSeq: Seq? = null) =
        reduce(state, event, lastSeq).let {
            assertIs<OfferTransition.Valid>(it, "expected Valid but got $it")
            it
        }

    private fun offered() = OfferState.Offered(trip, expiresAt)
    private fun awaiting(acceptedAt: Long = now) = OfferState.AwaitingConfirm(trip, acceptedAt)

    // ---------------------------------------------------------------- happy path

    @Nested
    inner class HappyPath {

        @Test
        fun `accept moves Offered to AwaitingConfirm and asks dispatch to confirm`() {
            val r = valid(offered(), OfferEvent.DriverAccept(now + 1_000))
            assertEquals(OfferState.AwaitingConfirm(trip, now + 1_000), r.newState)
            assertTrue(
                r.effects.contains(OfferEffect.ConfirmAcceptance(id, trip)),
                "an accept must be confirmed with dispatch, not trusted locally; got ${r.effects}",
            )
        }

        @Test
        fun `confirmation moves AwaitingConfirm to Accepted and hands off to the trip`() {
            val r = valid(awaiting(), OfferEvent.AssignmentConfirmed(Seq(1)))
            assertEquals(OfferState.Accepted(trip), r.newState)
            assertTrue(r.effects.contains(OfferEffect.HandoffToTrip(id, trip)))
            assertTrue(r.effects.contains(OfferEffect.CancelConfirmTimeout(id)))
        }

        @Test
        fun `decline moves Offered to Declined with the reason and returns the driver to pool`() {
            val r = valid(offered(), OfferEvent.DriverDecline(DeclineReason.TOO_FAR, now))
            assertEquals(OfferState.Declined(DeclineReason.TOO_FAR), r.newState)
            assertTrue(r.effects.contains(OfferEffect.ReturnDriverToPool(id)))
        }
    }

    // -------------------------------------------------- an expiry is not a decline

    @Nested
    inner class TimeoutIsNotDecline {

        @Test
        fun `a deadline past expiry yields Expired, never Declined`() {
            val r = valid(offered(), OfferEvent.DeadlineElapsed(atEpochMs = expiresAt + 1))
            assertEquals(OfferState.Expired, r.newState)
        }

        @Test
        fun `an expiry reports an expiry and never a decline`() {
            val r = valid(offered(), OfferEvent.DeadlineElapsed(atEpochMs = expiresAt + 1))
            assertTrue(
                r.effects.any { it is OfferEffect.ReportExpiry },
                "an ignored offer is not a declined one; effects were ${r.effects}",
            )
            assertTrue(r.effects.none { it is OfferEffect.ReportDecline })
        }

        @Test
        fun `a decline reports a decline and never an expiry`() {
            val r = valid(offered(), OfferEvent.DriverDecline(DeclineReason.DESTINATION_MISMATCH, now))
            assertTrue(r.effects.any { it is OfferEffect.ReportDecline })
            assertTrue(r.effects.none { it is OfferEffect.ReportExpiry })
        }

        @Test
        fun `a deadline firing before expiry is ignored`() {
            val r = reduce(offered(), OfferEvent.DeadlineElapsed(atEpochMs = now + 1_000))
            assertIs<OfferTransition.Ignored>(r, "a timer that fired early must not expire the offer; got $r")
        }
    }

    // ------------------------------------------------ a local accept is not an assignment

    @Nested
    inner class AcceptDoesNotAssign {

        @Test
        fun `accept alone does not start the trip`() {
            val r = valid(offered(), OfferEvent.DriverAccept(now))
            assertIs<OfferState.AwaitingConfirm>(r.newState)
            assertTrue(
                r.effects.none { it is OfferEffect.HandoffToTrip },
                "another driver may have won the same broadcast; effects were ${r.effects}",
            )
        }

        @Test
        fun `losing the race moves AwaitingConfirm to Lost and returns the driver to pool`() {
            val r = valid(awaiting(), OfferEvent.AssignmentLost(Seq(1)))
            assertEquals(OfferState.Lost, r.newState)
            assertTrue(r.effects.contains(OfferEffect.ReturnDriverToPool(id)))
        }

        @Test
        fun `a confirm round-trip stuck past the threshold escalates without changing state`() {
            val r = valid(
                awaiting(acceptedAt = now),
                OfferEvent.DeadlineElapsed(atEpochMs = now + OfferReducer.CONFIRM_STUCK_THRESHOLD_MS + 1),
            )
            assertIs<OfferState.AwaitingConfirm>(r.newState, "we still don't know if we won; got ${r.newState}")
            assertTrue(r.effects.any { it is OfferEffect.RaiseStuckOfferAlert })
        }

        @Test
        fun `a confirm poll before the threshold just reschedules`() {
            val r = valid(
                awaiting(acceptedAt = now),
                OfferEvent.DeadlineElapsed(atEpochMs = now + 3_000),
            )
            assertTrue(r.effects.any { it is OfferEffect.ScheduleConfirmTimeout })
            assertTrue(r.effects.none { it is OfferEffect.RaiseStuckOfferAlert })
        }
    }

    // ------------------------------------------------------- terminal absorption

    @Nested
    inner class TerminalStatesAbsorbEverything {

        @Test
        fun `a late confirm after a withdrawal does not resurrect the offer`() {
            val r = reduce(
                OfferState.Withdrawn(WithdrawReason.RIDER_CANCELLED),
                OfferEvent.AssignmentConfirmed(Seq(9)),
                lastSeq = Seq(5),
            )
            assertIs<OfferTransition.Ignored>(r, "a settled offer stays settled; got $r")
        }

        @Test
        fun `a late withdrawal after acceptance is ignored`() {
            val r = reduce(
                OfferState.Accepted(trip),
                OfferEvent.OfferWithdrawn(WithdrawReason.REASSIGNED, Seq(9)),
                lastSeq = Seq(5),
            )
            assertIs<OfferTransition.Ignored>(r, "got $r")
        }

        @Test
        fun `replaying a confirmation is ignored and emits no second settle`() {
            val r = reduce(
                OfferState.Accepted(trip),
                OfferEvent.AssignmentConfirmed(Seq(5)),
                lastSeq = Seq(5),
            )
            assertIs<OfferTransition.Ignored>(r, "got $r")
        }
    }

    // -------------------------------------------------------- out-of-order events

    @Nested
    inner class OutOfOrderDelivery {

        @Test
        fun `a stale sequence confirmation is dropped`() {
            val r = reduce(awaiting(), OfferEvent.AssignmentConfirmed(Seq(3)), lastSeq = Seq(7))
            assertIs<OfferTransition.Ignored>(r, "got $r")
        }

        @Test
        fun `an equal sequence is dropped as a duplicate`() {
            val r = reduce(awaiting(), OfferEvent.AssignmentConfirmed(Seq(4)), lastSeq = Seq(4))
            assertIs<OfferTransition.Ignored>(r, "got $r")
        }

        @Test
        fun `a higher sequence is applied`() {
            val r = valid(awaiting(), OfferEvent.AssignmentConfirmed(Seq(5)), lastSeq = Seq(4))
            assertEquals(OfferState.Accepted(trip), r.newState)
        }

        @Test
        fun `local events carry no sequence and are never seq-filtered`() {
            val r = valid(offered(), OfferEvent.DriverAccept(now), lastSeq = Seq(900))
            assertIs<OfferState.AwaitingConfirm>(r.newState)
        }
    }

    // ------------------------------------------------------------ illegal, be loud

    @Nested
    inner class IllegalTransitions {

        @Test
        fun `declining after already accepting is illegal`() {
            // The UI should not offer Decline once the accept is in flight.
            val r = reduce(awaiting(), OfferEvent.DriverDecline(DeclineReason.OTHER, now))
            assertIs<OfferTransition.Illegal>(r, "got $r")
        }

        @Test
        fun `a confirmation for an offer we never accepted is illegal`() {
            val r = reduce(offered(), OfferEvent.AssignmentConfirmed(Seq(1)))
            assertIs<OfferTransition.Illegal>(r, "got $r")
        }

        @Test
        fun `an assignment-lost before any accept is illegal`() {
            // Dispatch pulling an un-accepted offer is a Withdrawal, not a Lost race.
            val r = reduce(offered(), OfferEvent.AssignmentLost(Seq(1)))
            assertIs<OfferTransition.Illegal>(r, "got $r")
        }
    }

    // ------------------------------------------------- rank & sequence discipline

    @Nested
    inner class RankAndSequenceDiscipline {

        @Test
        fun `accept records the wall clock so stuck detection measures a duration`() {
            val accepted = valid(offered(), OfferEvent.DriverAccept(atEpochMs = now))
            val awaiting = assertIs<OfferState.AwaitingConfirm>(accepted.newState)
            assertEquals(now, awaiting.acceptedAtEpochMs)

            val tick = OfferReducer.reduce(
                accepted.offer,
                OfferEvent.DeadlineElapsed(atEpochMs = now + 3_000),
            )
            assertIs<OfferTransition.Valid>(tick)
            assertTrue(
                tick.effects.none { it is OfferEffect.RaiseStuckOfferAlert },
                "a 3s-old confirm is not stuck; effects were ${tick.effects}",
            )
        }

        @Test
        fun `a valid dispatch transition advances the sequence high-water mark atomically`() {
            val r = valid(awaiting(), OfferEvent.AssignmentConfirmed(Seq(5)), lastSeq = Seq(4))
            assertEquals(Seq(5), r.offer.lastSeq)
            assertEquals(OfferState.Accepted(trip), r.offer.state)
        }

        @Test
        fun `local events never advance the sequence high-water mark`() {
            val r = valid(offered(), OfferEvent.DriverAccept(now), lastSeq = Seq(4))
            assertEquals(Seq(4), r.offer.lastSeq)
        }

        @Test
        fun `a deadline firing after the offer settled is ignored, not illegal`() {
            val r = reduce(OfferState.Accepted(trip), OfferEvent.DeadlineElapsed(atEpochMs = now))
            assertIs<OfferTransition.Ignored>(r, "timer races must not page on-call; got $r")
        }
    }

    // --------------------------------------------------------- effect discipline

    @Nested
    inner class EffectDiscipline {

        @Test
        fun `reaching a terminal state emits exactly one settle notification`() {
            listOf(
                offered() to OfferEvent.DriverDecline(DeclineReason.TOO_FAR, now),
                offered() to OfferEvent.DeadlineElapsed(expiresAt + 1),
                awaiting() to OfferEvent.AssignmentConfirmed(Seq(1)),
                awaiting() to OfferEvent.AssignmentLost(Seq(1)),
                offered() to OfferEvent.OfferWithdrawn(WithdrawReason.ZONE_CLOSED, Seq(1)),
            ).forEach { (state, event) ->
                val r = valid(state, event)
                assertEquals(
                    1,
                    r.effects.count { it is OfferEffect.NotifyOfferSettled },
                    "$state + $event must settle exactly once; effects were ${r.effects}",
                )
            }
        }

        @Test
        fun `a withdrawal while awaiting confirm cancels the confirm timeout`() {
            val r = valid(awaiting(), OfferEvent.OfferWithdrawn(WithdrawReason.RIDER_CANCELLED, Seq(1)))
            assertEquals(OfferState.Withdrawn(WithdrawReason.RIDER_CANCELLED), r.newState)
            assertTrue(r.effects.contains(OfferEffect.CancelConfirmTimeout(id)))
        }

        @Test
        fun `ignored transitions never carry effects`() {
            val r = reduce(awaiting(), OfferEvent.DriverAccept(now))
            assertIs<OfferTransition.Ignored>(r, "a duplicate accept is a no-op; got $r")
        }
    }
}
