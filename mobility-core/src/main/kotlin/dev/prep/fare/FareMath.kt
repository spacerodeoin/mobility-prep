package dev.prep.fare

/**
 * The fare operations that actually go wrong in production.
 *
 * Rules the tests encode:
 *
 *  1. Surge is applied as an exact rational with a *stated* rounding mode — no default. An
 *     exact surge (3/2 of a round amount) is exact under every mode; an inexact one rounds
 *     the way the caller chose, and HALF_EVEN is unbiased where HALF_UP favours the platform.
 *  2. A zero (or negative) surge denominator is `InvalidSurge`, not a divide-by-zero.
 *  3. Adding across currencies is not arithmetic — it is a missing FX conversion —
 *     and returns `CurrencyMismatch`.
 *  4. `applyBounds` clamps to a min fare and a cap, and rejects an inverted range.
 *
 * Keep it pure.
 */
object FareMath {

    /** Apply [surge] to [base], rounding per [rounding]. No default rounding, on purpose. */
    fun applySurge(
        base: MonetaryAmount,
        surge: SurgeMultiplier,
        rounding: Rounding,
    ): FareResult<MonetaryAmount> {
        TODO("Session 9: implement me — read FareMathTest first, it is the spec")
    }

    /** Add two amounts, refusing to pretend two currencies are one. */
    fun add(left: MonetaryAmount, right: MonetaryAmount): FareResult<MonetaryAmount> {
        TODO("Session 9: implement me")
    }

    /** Clamp [amount] into `[min, max]` (a min fare and a surge cap). */
    fun applyBounds(
        amount: MonetaryAmount,
        min: MonetaryAmount,
        max: MonetaryAmount,
    ): FareResult<MonetaryAmount> {
        TODO("Session 9: implement me")
    }
}
