package dev.prep.location

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * This suite IS the spec. Coordinates are around one block in Bangalore; the deltas are
 * chosen so each test isolates exactly one reason. The theme: **a fix you can't trust is not
 * a fix you're at — and unknown accuracy is a third thing, not bad accuracy.**
 */
class LocationFilterTest {

    private val baseLat = 12.9716
    private val baseLng = 77.5946
    private val t0 = 1_785_000_000_000L

    private fun fix(
        dLat: Double = 0.0,
        dLng: Double = 0.0,
        accuracyMeters: Double? = 8.0,
        at: Long,
        provider: Fix.Provider = Fix.Provider.GPS,
    ) = Fix(baseLat + dLat, baseLng + dLng, accuracyMeters, at, provider)

    // ------------------------------------------------------------------ first fix

    @Nested
    inner class FirstFix {

        @Test
        fun `a good first fix is accepted`() {
            val f = fix(accuracyMeters = 8.0, at = t0)
            assertEquals(FixVerdict.Accept(f), LocationFilter.accept(previous = null, incoming = f))
        }

        @Test
        fun `a first fix wider than the accuracy ceiling is rejected`() {
            val r = LocationFilter.accept(previous = null, incoming = fix(accuracyMeters = 250.0, at = t0))
            assertEquals(FixVerdict.Reject(RejectReason.POOR_ACCURACY), r)
        }

        @Test
        fun `a first fix with unknown accuracy is Tentative, not accepted and not rejected`() {
            val f = fix(accuracyMeters = null, at = t0)
            val r = LocationFilter.accept(previous = null, incoming = f)
            assertEquals(FixVerdict.Tentative(f, TentativeReason.UNKNOWN_ACCURACY), r)
        }
    }

    // -------------------------------------------------------------------- ordering

    @Nested
    inner class Ordering {

        @Test
        fun `a fix older than the last trusted one is rejected as stale`() {
            val prev = fix(at = t0 + 5_000)
            val r = LocationFilter.accept(prev, fix(dLat = 0.00002, at = t0))
            assertEquals(FixVerdict.Reject(RejectReason.STALE_TIMESTAMP), r)
        }

        @Test
        fun `a fix at the same instant as the last one is rejected as a duplicate`() {
            val prev = fix(at = t0)
            val r = LocationFilter.accept(prev, fix(dLat = 0.00002, at = t0))
            assertEquals(FixVerdict.Reject(RejectReason.DUPLICATE_TIMESTAMP), r)
        }
    }

    // ------------------------------------------------------- physical plausibility

    @Nested
    inner class PhysicalPlausibility {

        @Test
        fun `a fix implying an impossible speed is rejected as a jump`() {
            // ~111 m over 1 s ≈ 111 m/s ≈ 400 km/h. That is multipath, not a car.
            val prev = fix(at = t0)
            val r = LocationFilter.accept(prev, fix(dLat = 0.001, at = t0 + 1_000))
            assertEquals(FixVerdict.Reject(RejectReason.IMPLAUSIBLE_SPEED), r)
        }

        @Test
        fun `a normal city-speed move is accepted`() {
            val prev = fix(accuracyMeters = 8.0, at = t0)
            val next = fix(dLat = 0.00020, accuracyMeters = 6.0, at = t0 + 3_000)
            assertEquals(FixVerdict.Accept(next), LocationFilter.accept(prev, next))
        }
    }

    // --------------------------------------------------------- unknown is not bad

    @Nested
    inner class UnknownIsNotBad {

        @Test
        fun `an unknown-accuracy fix after a trusted one is Tentative, not rejected`() {
            val prev = fix(accuracyMeters = 8.0, at = t0)
            val next = fix(dLat = 0.00002, accuracyMeters = null, at = t0 + 3_000)
            val r = LocationFilter.accept(prev, next)
            assertEquals(FixVerdict.Tentative(next, TentativeReason.UNKNOWN_ACCURACY), r)
        }

        @Test
        fun `a Tentative verdict still carries the fix forward`() {
            val prev = fix(accuracyMeters = 8.0, at = t0)
            val next = fix(dLat = 0.00002, accuracyMeters = null, at = t0 + 3_000)
            val r = assertIs<FixVerdict.Tentative>(LocationFilter.accept(prev, next))
            assertEquals(next, r.fix, "a flagged fix is still a usable fix")
        }
    }

    // ----------------------------------------------------- quality beats recency

    @Nested
    inner class QualityBeatsRecency {

        @Test
        fun `a newer but much worse fix is rejected while the trusted one is still fresh`() {
            val prev = fix(accuracyMeters = 5.0, at = t0)
            val next = fix(dLat = 0.00002, accuracyMeters = 30.0, at = t0 + 2_000)
            assertEquals(FixVerdict.Reject(RejectReason.WORSE_THAN_FRESH), LocationFilter.accept(prev, next))
        }

        @Test
        fun `once the trusted fix is stale, the worse fix is accepted again`() {
            val prev = fix(accuracyMeters = 5.0, at = t0)
            val next = fix(dLat = 0.00002, accuracyMeters = 30.0, at = t0 + 12_000)
            assertEquals(FixVerdict.Accept(next), LocationFilter.accept(prev, next))
        }

        @Test
        fun `an improving fix is always accepted`() {
            val prev = fix(accuracyMeters = 30.0, at = t0)
            val next = fix(dLat = 0.00002, accuracyMeters = 6.0, at = t0 + 2_000)
            assertEquals(FixVerdict.Accept(next), LocationFilter.accept(prev, next))
        }

        @Test
        fun `a poor-accuracy fix after a trusted one is rejected as too coarse`() {
            val prev = fix(accuracyMeters = 8.0, at = t0)
            val next = fix(dLat = 0.00002, accuracyMeters = 250.0, at = t0 + 3_000)
            assertEquals(FixVerdict.Reject(RejectReason.POOR_ACCURACY), LocationFilter.accept(prev, next))
        }
    }

    // ------------------------------------------------------------ stream behaviour

    @Nested
    inner class StreamBehaviour {

        @Test
        fun `feeding a jittery stream keeps accepted fixes strictly time-ordered`() {
            val stream = listOf(
                fix(accuracyMeters = 8.0, at = t0),                          // accept
                fix(dLat = 0.00002, accuracyMeters = 6.0, at = t0 + 2_000),  // accept
                fix(dLat = 0.001, accuracyMeters = 6.0, at = t0 + 2_500),    // reject: jump
                fix(dLat = 0.00004, accuracyMeters = 6.0, at = t0 + 1_000),  // reject: stale
                fix(dLat = 0.00006, accuracyMeters = 6.0, at = t0 + 5_000),  // accept
            )
            var previous: Fix? = null
            val accepted = mutableListOf<Fix>()
            stream.forEach { incoming ->
                when (val v = LocationFilter.accept(previous, incoming)) {
                    is FixVerdict.Accept -> { accepted += v.fix; previous = v.fix }
                    is FixVerdict.Tentative -> { accepted += v.fix; previous = v.fix }
                    is FixVerdict.Reject -> Unit
                }
            }
            assertEquals(listOf(t0, t0 + 2_000, t0 + 5_000), accepted.map { it.atEpochMs })
            assertTrue(accepted.zipWithNext().all { (a, b) -> a.atEpochMs < b.atEpochMs })
        }
    }
}
