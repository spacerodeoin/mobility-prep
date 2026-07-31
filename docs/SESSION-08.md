# Session 8 — ETA / Route Progress

## Your task

Implement `RouteProgress.update(state, reading): ProgressState` in
`mobility-core/src/main/kotlin/dev/prep/route/RouteProgress.kt`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.route.*"
```

## The one idea

Distance-remaining is the number the rider watches. It has one job: **only go down.** GPS
noise makes the raw snapped distance wobble ±50 m every fix; if you pass that straight
through, the ETA ticks up, the line jumps, and the rider messages support. So the update is a
ratchet: forward progress applies, small backward wobble is *held*, and only a large,
deliberate backward move counts as a real reroute (and is honest about the lower confidence
that comes with it).

The second half: **a fresh reading is not automatically a better one.** When the car is
stopped, `remaining / speed` is a division by ~zero — an ETA of infinity. The right move is
not to show it; it is to *hold* the last trusted ETA and lower the confidence. Stale-but-sane
beats fresh-but-garbage.

And, once more from session 3: an untrusted fix (unknown or coarse accuracy) doesn't get to
move anything.

## Rules the tests encode

1. Untrusted reading → state returned unchanged.
2. Forward (or equal) → apply, HIGH confidence.
3. Backward `< REROUTE_THRESHOLD_M` → hold the previous distance (noise).
4. Backward `>= REROUTE_THRESHOLD_M` → apply as a reroute, LOW confidence.
5. Speed `>= MIN_PROGRESS_SPEED_MPS` → `eta = remaining / speed`; below it → hold the last
   ETA and cap confidence at MEDIUM.

## Hints

- Decide the new distance first (forward / hold / reroute), then compute the ETA off *that*
  distance — never off the raw reading you may have just rejected.
- The stopped-car branch is where the "hold, don't divide" rule lives; make sure it also
  pulls confidence down.
- `kotlin.math.roundToLong()` on the `Double` ETA keeps the tests exact.

## When you're green

- The car sits in a 20-minute jam. Distance barely changes, speed is ~0 the whole time. What
  does the rider's ETA show, and is "held at the last value" actually the right UX for a jam?
- A reroute drops you to LOW confidence, but the *distance* is now correct and the *old* ETA
  is now a lie. Which one should the UI trust in that moment?
- Two riders, same route, one on a ₹6k phone with 40 m accuracy. Should they see different
  ETAs, or the same one smoothed differently?

The **planted model deficiency** is in the reroute case. `ProgressState` carries a single
distance with no notion of *which route it belongs to*. On a reroute the old ETA is stale
against a route that no longer exists, but the type can only say "LOW confidence" — it
conflates "noisy" with "measuring a route we've abandoned." Name the field that separates
them (a route id / version). Eighth time asking.
