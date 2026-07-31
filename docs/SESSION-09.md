# Session 9 — Fare & Surge Correctness

## Your task

Implement `applySurge`, `add`, and `applyBounds` in
`mobility-core/src/main/kotlin/dev/prep/fare/FareMath.kt`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.fare.*"
```

## The one idea

Money is exact, and a fare is money. `Double` for a fare is an instant no-hire — everyone
knows that. Staff level is the three things underneath it:

**Surge is a rational, not a decimal.** `1.5×` written as `1.5` reintroduces the exact binary
representation error minor units exist to eliminate. `SurgeMultiplier(3, 2)` is exact; you
multiply then divide in integer space.

**Rounding is a policy the caller states.** When the surge doesn't divide evenly, *someone*
absorbs the fraction of a paise. `applySurge` has no default rounding argument on purpose:
HALF_UP quietly favours the platform on every trip, HALF_EVEN is unbiased across a population,
and the caller must own that choice out loud.

**Currency is part of the value.** Adding INR to USD isn't arithmetic, it's a forgotten FX
conversion — and the number it would produce looks entirely plausible, which is what makes it
dangerous. `add` refuses it.

The `FareState` type in `Model.kt` is the other half of this session, and it is the resolution
of session 1's planted deficiency: a fare is `Estimated` (a range), then `Running` (accrues,
only upward), then `Finalized` (known only after tolls and surge settle — *after* dropoff).
Three different truths the UI must never conflate.

## Rules the tests encode

1. Exact surge → exact under every rounding mode.
2. Inexact surge → rounds per the stated mode (`DOWN`/`UP` differ; HALF_EVEN breaks ties to
   the even neighbour).
3. Zero denominator → `Failed(InvalidSurge)`, never a divide-by-zero.
4. `add` across currencies → `Failed(CurrencyMismatch)`.
5. `applyBounds` clamps to `[min, max]`; an inverted range → `Failed(InvalidBounds)`.

## Hints

- `applySurge`: `numerator = base.minorUnits * surge.numerator`, then divide by the
  denominator with the remainder in hand. HALF_EVEN needs both the remainder and the parity
  of the quotient (`2 * remainder` vs the denominator).
- Non-negative amounts make `DOWN` = floor and `UP` = ceiling.
- Guard the surge (`denominator <= 0`) before you divide.

## When you're green

- Your surge is 1.8× with a ₹2 minimum and a 3× cap, composed from `applySurge` + `applyBounds`.
  Where does a rounding bias sneak in across those two steps, and how do you kill it?
- The trip ends but tolls haven't posted for 40 seconds. Which `FareState` is the rider
  looking at, and what does session 1's `Completed` need to become to model it?
- You settle in USD with the PSP but ledger in INR, and the FX moves between estimate and
  finalize. Where does that difference live, and who owns it?

This session *resolves* the running planted deficiency rather than adding a new one — carry
the `FareState` distinction back to session 1's `TripState.Completed` and tell me the exact
signature change. Ninth time, and this time you get to fix it.
