package dev.prep.fare

/**
 * ISO-4217 with the exponent that matters: how many minor units make a major one. Assuming
 * two is a bug you ship to one market and find in another — JPY has none, KWD has three, so
 * any hard-coded `/ 100` is wrong somewhere.
 */
enum class Currency(val code: String, val minorUnitDigits: Int) {
    INR("INR", 2),
    USD("USD", 2),
    JPY("JPY", 0),
    KWD("KWD", 3),
}

/** An exact amount. `Long` minor units, never `Double` — a fare is money, and money is exact. */
data class MonetaryAmount(val minorUnits: Long, val currency: Currency) {
    init {
        require(minorUnits >= 0) { "fare amounts are non-negative: $minorUnits" }
    }
}

/**
 * Surge as an exact rational, not a `Double`. Writing 1.5× as `1.5` reintroduces the very
 * representation error minor units exist to avoid; `SurgeMultiplier(3, 2)` is exact.
 */
data class SurgeMultiplier(val numerator: Long, val denominator: Long) {
    companion object {
        val NONE = SurgeMultiplier(1, 1)
    }
}

/**
 * Rounding is a *policy*, never a default. Which mode you pick decides who absorbs the
 * fraction of a paise — round every surge HALF_UP and it quietly always favours the platform.
 */
enum class Rounding { DOWN, UP, HALF_UP, HALF_EVEN }

sealed interface FareError {
    data class CurrencyMismatch(val left: Currency, val right: Currency) : FareError
    data class InvalidSurge(val multiplier: SurgeMultiplier) : FareError
    data class InvalidBounds(val min: MonetaryAmount, val max: MonetaryAmount) : FareError
}

sealed interface FareResult<out T> {
    data class Ok<T>(val value: T) : FareResult<T>
    data class Failed(val error: FareError) : FareResult<Nothing>
}

/**
 * The three truths of a fare, which the UI must never conflate — and which session 1's
 * `Completed(fare)` could not express.
 *
 *  - [Estimated] is a *range* shown before the trip; it is not a promise of a single number.
 *  - [Running] is what the meter has accrued *so far*; it only goes up.
 *  - [Finalized] is the charged total, known only after tolls, surge reconciliation, and
 *    wait-time settle — which is *after* dropoff.
 */
sealed interface FareState {
    data class Estimated(val low: MonetaryAmount, val high: MonetaryAmount) : FareState {
        init {
            require(low.currency == high.currency) { "estimate range must be one currency" }
            require(low.minorUnits <= high.minorUnits) { "estimate low must not exceed high" }
        }
    }

    data class Running(val accrued: MonetaryAmount) : FareState

    data class Finalized(val total: MonetaryAmount) : FareState
}
