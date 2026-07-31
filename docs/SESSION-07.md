# Session 7 — Geofencing (Pickup / Dropoff)

## Your task

Implement `GeofenceDetector.step(state, fence, fix): Pair<GeofenceState, GeofenceEvent?>` in
`mobility-core/src/main/kotlin/dev/prep/geofence/GeofenceDetector.kt`.

The tests are red. `distanceMeters(...)` is provided.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.geofence.*"
```

## The one idea

"Driver arrived at pickup" is a notification that starts a timer, may start charging waiting
time, and tells a rider to walk out. Fire it wrong and someone stands on the wrong corner or
gets billed for a wait that never happened. Two failure modes, two defenses:

**False arrival on a spike.** A single GPS fix lands inside the fence from a reflection a block
away. Defense: a *dwell* — you must be continuously inside for `DWELL_MS` before `ARRIVED`
fires. `Approaching` is the state that holds that pending crossing; if the next fix bounces
back out, you drop to `Outside` and nothing fired.

**Flapping on the boundary.** A car idles right on the fence edge and GPS jitter walks it in
and out, firing arrive/depart/arrive. Defense: *hysteresis* — the exit radius is wider than
the enter radius, so leaving takes a bigger, more confident move than entering did.

And underneath both: **a fix you can't trust can't cross a boundary.** A fix wider than the
fence (or with unknown accuracy) moves the machine not at all.

## Rules the tests encode

1. Accuracy gate: `null` or `> MAX_USABLE_ACCURACY_M` → state unchanged, no event.
2. `Outside` → inside the enter radius → `Approaching(now)`; dwell `DWELL_MS` → `Inside` +
   `ARRIVED`.
3. `Approaching` → back outside the enter radius → `Outside` (no event).
4. `Inside` → past `radius × EXIT_HYSTERESIS` → `Leaving(now)`; dwell → `Outside` + `DEPARTED`.
5. `Leaving` → back within the exit radius → `Inside` (no event).
6. Each event fires once, on the transition.

## Hints

- Compute distance once, then compare against `radius` (enter) and `radius × EXIT_HYSTERESIS`
  (exit) depending on the current state.
- The dwell check is `fix.atEpochMs - stateSince >= DWELL_MS`. Carry the "since" timestamp in
  `Approaching` / `Leaving`.
- The accuracy gate is the very first thing — an untrusted fix returns `(state, null)` before
  any geometry.

## When you're green

- The pickup is inside a mall with 80 m GPS error. Your fence is 60 m. Walk me through what
  your detector does all day, and what you'd change so "arrived" ever fires there.
- Waiting-time charges start on `ARRIVED`. The driver games it by triggering arrival 200 m out.
  Which knob here did they exploit, and how do you harden it without breaking the mall case?
- The rider's pickup is on a divided highway; the driver is on the far carriageway, 25 m away
  as the crow flies but a 4-minute U-turn. Is a circular geofence even the right model?

The **planted model deficiency** is in that first question. The detector gates a fix as
usable-or-not, then treats a usable fix as a *point* — but a 45 m-accurate fix inside a 60 m
fence is a *probable* arrival, not a confirmed one. `GeofenceEvent` is binary; it cannot carry
that confidence, so the mall can only ever be "no arrival" or a false one. Name what you'd add
to the event (compare it to session 3's `Tentative`). Seventh time asking.
