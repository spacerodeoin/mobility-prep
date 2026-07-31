# Session 3 — Background Location Fusion

## Your task

Implement `LocationFilter.accept(previous, incoming): FixVerdict` in
`mobility-core/src/main/kotlin/dev/prep/location/LocationFilter.kt`.

The tests are red. `haversineMeters(...)` is already written for you — spherical trig is not
the exercise; the filtering policy is.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.location.*"
```

## The one idea

A raw fix stream off a phone is a liar. It jumps across town on a multipath reflection, it
hands you a five-minute-old cached fix as if it were live, it drops its accuracy estimate the
moment you enter a tunnel. Your job is a pure gate: given the last fix you *trusted* and a new
raw one, decide `Accept` / `Tentative` / `Reject`.

The thing most people get wrong is the middle verdict. `accuracyMeters == null` is **not**
bad accuracy — it is *no estimate*. Fold it into `Reject` and a cheap phone in an urban canyon
goes dark constantly. Fold it into `Accept` and you route hard on a fix that could be a block
off. So it gets its own verdict, `Tentative`, and downstream (the geofence in session 7, a
map-snap) decides how much to trust it.

The second thing: **recency is not quality.** A fix that is newer but three times wider than a
fix you still trust, while that trusted fix is still fresh, should lose. Snapping to it jumps
the marker off the road for nothing.

## Rules the tests encode

1. Older-than-trusted → `Reject(STALE_TIMESTAMP)`; same instant → `Reject(DUPLICATE_TIMESTAMP)`.
2. Impossible implied speed from the last fix → `Reject(IMPLAUSIBLE_SPEED)`.
3. Wider than `MAX_ACCURACY_METERS` → `Reject(POOR_ACCURACY)`.
4. Unknown accuracy → `Tentative(fix, UNKNOWN_ACCURACY)` — carry the fix, flag it.
5. Newer but `> WORSE_ACCURACY_FACTOR ×` a still-fresh trusted fix → `Reject(WORSE_THAN_FRESH)`.

## Hints

- Order the checks so each test hits the reason it names: timestamp → speed → unknown →
  poor → worse-than-fresh → accept. The `StreamBehaviour` test pins the interaction.
- The first fix (`previous == null`) has no speed and no fresh-comparison — only the accuracy
  and unknown-accuracy checks apply.
- `WORSE_THAN_FRESH` only makes sense when both fixes have a known accuracy and the trusted one
  is inside `FRESH_WINDOW_MS`. Outside that window, the old fix is no longer a reason to reject.
- The caller owns the state: it feeds each `Accept`/`Tentative` fix back in as `previous`. The
  filter is stateless.

## When you're green

- Your accepted fix was `Tentative` (unknown accuracy). The next fix is 40 m away with a known
  accuracy of 20 m. Accept or reject? Walk me through what your code actually does — and
  whether that's what you *want*.
- The car is genuinely stopped at a light for 90 s. GPS jitters ±15 m the whole time. What does
  your accepted stream look like, and does the driver's marker vibrate on the rider's map?
- A `MAX_SPEED_MPS` of 55 is fine for a car and wrong for the metro-rail airport line some
  Rapido riders take. Where does that constant actually belong?

There's a **planted model deficiency**, and it surfaces exactly in the first question above.
`accept` treats `previous` as fully trustworthy, but a fix that was itself only `Tentative`
isn't — and the type gives you no way to say so. `Fix.accuracyMeters` collapses "measured
20 m" and "no idea" into one nullable number with no memory of whether the fix was ever
trusted. Name the field you'd add and where. Third time asking.
