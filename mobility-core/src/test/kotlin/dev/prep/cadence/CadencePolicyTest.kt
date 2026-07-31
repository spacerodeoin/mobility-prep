package dev.prep.cadence

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * This suite IS the spec. The headline it keeps proving: **degraded is not off.** Whatever
 * the battery, Doze, or background state, an active trip keeps sampling — worse, but never
 * dark. Only an offline driver goes Off.
 */
class CadencePolicyTest {

    private fun inputs(
        phase: TripPhase,
        speedMps: Double = 8.0,
        batteryPct: Int = 80,
        isCharging: Boolean = false,
        isDozing: Boolean = false,
        isForeground: Boolean = true,
    ) = CadenceInputs(phase, speedMps, batteryPct, isCharging, isDozing, isForeground)

    private fun sampling(p: CadencePlan) = assertIs<CadencePlan.Sampling>(p, "expected Sampling, got $p")

    // -------------------------------------------------------------- off is rare

    @Nested
    inner class OffIsRare {

        @Test
        fun `an offline driver samples nothing`() {
            assertEquals(CadencePlan.Off, CadencePolicy.decide(inputs(TripPhase.NO_TRIP)))
        }

        @Test
        fun `a dying battery on an active trip still samples, never off`() {
            val p = CadencePolicy.decide(inputs(TripPhase.ON_TRIP, batteryPct = 3, isCharging = false))
            sampling(p) // the point: a 3% on-trip phone is degraded, not dark
        }
    }

    // ---------------------------------------------------------------- baselines

    @Nested
    inner class Baselines {

        @Test
        fun `an on-trip phone in good conditions samples fast at high accuracy`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.ON_TRIP)))
            assertEquals(CadencePolicy.ON_TRIP_BASE_MS, p.intervalMs)
            assertEquals(AccuracyTier.HIGH, p.accuracy)
        }

        @Test
        fun `driving to pickup samples at high accuracy`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.TO_PICKUP)))
            assertEquals(AccuracyTier.HIGH, p.accuracy)
        }

        @Test
        fun `a waiting driver samples slower and balanced`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.WAITING)))
            assertEquals(AccuracyTier.BALANCED, p.accuracy)
            assertEquals(CadencePolicy.WAITING_BASE_MS, p.intervalMs)
        }
    }

    // ------------------------------------------------------------------- speed

    @Nested
    inner class Speed {

        @Test
        fun `high speed tightens the interval`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.ON_TRIP, speedMps = 20.0)))
            assertEquals(CadencePolicy.ON_TRIP_BASE_MS / 2, p.intervalMs)
        }

        @Test
        fun `a stop relaxes the interval but stays on trip at high accuracy`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.ON_TRIP, speedMps = 0.4)))
            assertEquals(CadencePolicy.ON_TRIP_BASE_MS * 2, p.intervalMs)
            assertEquals(AccuracyTier.HIGH, p.accuracy)
        }
    }

    // ----------------------------------------------------- degraded is not off

    @Nested
    inner class BatteryDegrades {

        @Test
        fun `low battery not charging on a trip degrades a tier and lengthens, never below balanced`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.ON_TRIP, batteryPct = 10, isCharging = false)))
            assertEquals(AccuracyTier.BALANCED, p.accuracy)
            assertEquals(CadencePolicy.ON_TRIP_BASE_MS * 2, p.intervalMs)
        }

        @Test
        fun `charging cancels the low-battery degradation`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.ON_TRIP, batteryPct = 10, isCharging = true)))
            assertEquals(AccuracyTier.HIGH, p.accuracy)
            assertEquals(CadencePolicy.ON_TRIP_BASE_MS, p.intervalMs)
        }

        @Test
        fun `low battery while waiting drops to low power`() {
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.WAITING, batteryPct = 10, isCharging = false)))
            assertEquals(AccuracyTier.LOW_POWER, p.accuracy)
        }
    }

    // -------------------------------------------------------------------- doze

    @Nested
    inner class Doze {

        @Test
        fun `doze in the background on a trip keeps tracking with a longer interval`() {
            val p = sampling(
                CadencePolicy.decide(inputs(TripPhase.ON_TRIP, isDozing = true, isForeground = false)),
            )
            assertEquals(CadencePolicy.DOZE_MIN_ACTIVE_MS, p.intervalMs)
        }

        @Test
        fun `doze in the background while waiting falls back to a passive trickle, not off`() {
            val p = sampling(
                CadencePolicy.decide(inputs(TripPhase.WAITING, isDozing = true, isForeground = false)),
            )
            assertEquals(AccuracyTier.PASSIVE, p.accuracy)
            assertEquals(CadencePolicy.PASSIVE_INTERVAL_MS, p.intervalMs)
        }
    }

    // ------------------------------------------------------------------- clamp

    @Nested
    inner class Clamp {

        @Test
        fun `the interval never drops below the floor`() {
            // High speed on an already-tight interval must not undercut MIN_INTERVAL_MS.
            val p = sampling(CadencePolicy.decide(inputs(TripPhase.ON_TRIP, speedMps = 40.0)))
            assert(p.intervalMs >= CadencePolicy.MIN_INTERVAL_MS)
        }

        @Test
        fun `the interval never exceeds the ceiling`() {
            val p = sampling(
                CadencePolicy.decide(inputs(TripPhase.WAITING, isDozing = true, isForeground = false)),
            )
            assert(p.intervalMs <= CadencePolicy.MAX_INTERVAL_MS)
        }
    }
}
