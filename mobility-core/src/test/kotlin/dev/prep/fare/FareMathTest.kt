package dev.prep.fare

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * This suite IS the spec. The theme: **surge is an exact rational, rounding is a stated
 * policy, and currency is part of the value — not metadata you can add across.**
 */
class FareMathTest {

    private fun inr(minor: Long) = MonetaryAmount(minor, Currency.INR)
    private fun usd(minor: Long) = MonetaryAmount(minor, Currency.USD)
    private fun jpy(minor: Long) = MonetaryAmount(minor, Currency.JPY)

    private fun surgeOk(base: MonetaryAmount, surge: SurgeMultiplier, rounding: Rounding): MonetaryAmount {
        val r = FareMath.applySurge(base, surge, rounding)
        return assertIs<FareResult.Ok<MonetaryAmount>>(r, "got $r").value
    }

    // ------------------------------------------------------------------- surge

    @Nested
    inner class Surge {

        @Test
        fun `an exact surge is exact under every rounding mode`() {
            // 1.5x of 100.00 = 150.00, no fraction to round.
            Rounding.entries.forEach { mode ->
                assertEquals(inr(150_00), surgeOk(inr(100_00), SurgeMultiplier(3, 2), mode))
            }
        }

        @Test
        fun `an inexact surge rounds toward or away from zero as told`() {
            // 7/3 of 100 minor = 233.33…
            assertEquals(inr(233), surgeOk(inr(100), SurgeMultiplier(7, 3), Rounding.DOWN))
            assertEquals(inr(234), surgeOk(inr(100), SurgeMultiplier(7, 3), Rounding.UP))
        }

        @Test
        fun `a half tie breaks toward the even neighbour under HALF_EVEN`() {
            // 1/2 of 1 minor = 0.5 exactly. Floor 0 is even.
            assertEquals(inr(0), surgeOk(inr(1), SurgeMultiplier(1, 2), Rounding.HALF_EVEN))
            assertEquals(inr(1), surgeOk(inr(1), SurgeMultiplier(1, 2), Rounding.HALF_UP))
            assertEquals(inr(0), surgeOk(inr(1), SurgeMultiplier(1, 2), Rounding.DOWN))
        }

        @Test
        fun `a half tie above an odd neighbour rounds up under HALF_EVEN`() {
            // 1/2 of 3 minor = 1.5. Floor 1 is odd, so HALF_EVEN goes to 2.
            assertEquals(inr(2), surgeOk(inr(3), SurgeMultiplier(1, 2), Rounding.HALF_EVEN))
            assertEquals(inr(1), surgeOk(inr(3), SurgeMultiplier(1, 2), Rounding.DOWN))
        }

        @Test
        fun `surge keeps the currency of the base`() {
            assertEquals(jpy(200), surgeOk(jpy(100), SurgeMultiplier(2, 1), Rounding.HALF_UP))
        }

        @Test
        fun `a zero denominator is an invalid surge, not a crash`() {
            val r = FareMath.applySurge(inr(100_00), SurgeMultiplier(3, 0), Rounding.HALF_UP)
            assertIs<FareResult.Failed>(r)
            assertIs<FareError.InvalidSurge>(r.error)
        }
    }

    // ------------------------------------------------------------------- add

    @Nested
    inner class Add {

        @Test
        fun `adding within one currency sums the minor units`() {
            val r = assertIs<FareResult.Ok<MonetaryAmount>>(FareMath.add(inr(100_00), inr(50_00)))
            assertEquals(inr(150_00), r.value)
        }

        @Test
        fun `adding across currencies is a missing FX conversion, not arithmetic`() {
            val r = FareMath.add(inr(100_00), usd(100_00))
            val failed = assertIs<FareResult.Failed>(r)
            assertEquals(FareError.CurrencyMismatch(Currency.INR, Currency.USD), failed.error)
        }
    }

    // ------------------------------------------------------------------ bounds

    @Nested
    inner class Bounds {

        @Test
        fun `an amount within the range is unchanged`() {
            val r = assertIs<FareResult.Ok<MonetaryAmount>>(FareMath.applyBounds(inr(50_00), inr(10_00), inr(100_00)))
            assertEquals(inr(50_00), r.value)
        }

        @Test
        fun `an amount below the min fare is raised to the min`() {
            val r = assertIs<FareResult.Ok<MonetaryAmount>>(FareMath.applyBounds(inr(5_00), inr(10_00), inr(100_00)))
            assertEquals(inr(10_00), r.value)
        }

        @Test
        fun `an amount above the cap is lowered to the cap`() {
            val r = assertIs<FareResult.Ok<MonetaryAmount>>(FareMath.applyBounds(inr(200_00), inr(10_00), inr(100_00)))
            assertEquals(inr(100_00), r.value)
        }

        @Test
        fun `an inverted range is rejected`() {
            val r = FareMath.applyBounds(inr(50_00), inr(100_00), inr(10_00))
            assertIs<FareError.InvalidBounds>(assertIs<FareResult.Failed>(r).error)
        }
    }

    // -------------------------------------------------------------- fare states

    @Nested
    inner class FareStates {

        @Test
        fun `an estimate range with low above high is rejected at construction`() {
            assertFailsWith<IllegalArgumentException> {
                FareState.Estimated(low = inr(300_00), high = inr(200_00))
            }
        }
    }
}
