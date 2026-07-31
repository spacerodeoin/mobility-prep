package dev.prep.route

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * This suite IS the spec. The theme: **progress only moves forward, and a fresh-but-worse
 * reading does not get to overwrite a stale-but-trusted one.**
 */
class RouteProgressTest {

    private val t0 = 1_785_000_000_000L

    private fun state(
        remaining: Double = 4_000.0,
        eta: Long = 400,
        confidence: Confidence = Confidence.HIGH,
        at: Long = t0,
    ) = ProgressState(remaining, at, eta, confidence)

    private fun reading(
        raw: Double,
        speed: Double = 10.0,
        accuracy: Double? = 10.0,
        at: Long = t0 + 5_000,
    ) = ProgressReading(raw, speed, accuracy, at)

    // ---------------------------------------------------------------- monotonic

    @Nested
    inner class Monotonic {

        @Test
        fun `forward progress reduces the distance remaining`() {
            val r = RouteProgress.update(state(remaining = 4_000.0), reading(raw = 3_200.0))
            assertEquals(3_200.0, r.distanceRemainingMeters)
        }

        @Test
        fun `a small backward jump is held, not applied`() {
            // 50 m of GPS noise must not make the ETA tick backwards.
            val r = RouteProgress.update(state(remaining = 4_000.0), reading(raw = 4_050.0))
            assertEquals(4_000.0, r.distanceRemainingMeters, "distance may not increase on noise")
        }

        @Test
        fun `a large backward jump is accepted as a reroute`() {
            val r = RouteProgress.update(state(remaining = 4_000.0), reading(raw = 4_600.0))
            assertEquals(4_600.0, r.distanceRemainingMeters)
            assertEquals(Confidence.LOW, r.confidence, "a reroute is a low-confidence moment")
        }
    }

    // ------------------------------------------------------------------ accuracy

    @Nested
    inner class AccuracyGate {

        @Test
        fun `an untrusted reading leaves the state unchanged`() {
            val before = state(remaining = 4_000.0)
            assertEquals(before, RouteProgress.update(before, reading(raw = 1_000.0, accuracy = 120.0)))
        }

        @Test
        fun `an unknown-accuracy reading leaves the state unchanged`() {
            val before = state(remaining = 4_000.0)
            assertEquals(before, RouteProgress.update(before, reading(raw = 1_000.0, accuracy = null)))
        }
    }

    // ----------------------------------------------------------------------- ETA

    @Nested
    inner class Eta {

        @Test
        fun `eta is computed from remaining distance and speed`() {
            val r = RouteProgress.update(state(remaining = 4_000.0), reading(raw = 3_000.0, speed = 10.0))
            assertEquals(300, r.etaSeconds, "3000 m at 10 m/s = 300 s")
        }

        @Test
        fun `when stopped, the eta holds its last value and confidence is not high`() {
            val r = RouteProgress.update(
                state(remaining = 4_000.0, eta = 400, confidence = Confidence.HIGH),
                reading(raw = 3_900.0, speed = 0.2),
            )
            assertEquals(3_900.0, r.distanceRemainingMeters, "we still moved forward a little")
            assertEquals(400, r.etaSeconds, "a stopped car has no finite division; hold the trusted ETA")
            assertTrue(r.confidence != Confidence.HIGH, "a held ETA is not high-confidence")
        }
    }

    // ----------------------------------------------------------------- confidence

    @Nested
    inner class ConfidenceLevel {

        @Test
        fun `clean forward progress is high confidence`() {
            val r = RouteProgress.update(state(), reading(raw = 3_000.0, speed = 12.0, accuracy = 8.0))
            assertEquals(Confidence.HIGH, r.confidence)
        }
    }
}
