# Session 6 — Battery-Adaptive Location Cadence

## Your task

Implement `CadencePolicy.decide(inputs): CadencePlan` in
`mobility-core/src/main/kotlin/dev/prep/cadence/CadencePolicy.kt`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.cadence.*"
```

## The one idea

**Degraded is not off.** The lazy battery optimization is a switch: low battery → stop
tracking. On a ride app that is a safety and fare defect — you go dark on an active trip
exactly when the rider most needs to see the car move. The staff version is a *dial*: the
policy trades interval and accuracy tier against battery, speed, Doze, and foreground state,
and the only input that ever reaches `Off` is being genuinely offline (`NO_TRIP`).

Everything else is a controlled degradation:
- **Phase sets the floor.** An active trip starts HIGH and tight; a waiting driver is
  BALANCED and slow.
- **Speed modulates.** Fast on a highway → tighter (you move between samples); stopped at a
  light → relax.
- **Battery degrades, charging cancels it.** Below the threshold and unplugged, drop a tier
  and lengthen — but an active trip never falls below BALANCED, and never Off.
- **Doze lengthens, never kills.** An active trip holds a foreground service and keeps
  sampling on a longer interval; a backgrounded waiting driver drops to a PASSIVE trickle.

## Rules the tests encode

1. Only `NO_TRIP` → `Off`.
2. `TO_PICKUP` / `ON_TRIP` baseline is HIGH accuracy, tight interval; `WAITING` is BALANCED,
   slow.
3. `speed >= HIGH_SPEED_MPS` halves the interval; `speed < STOPPED_MPS` doubles it.
4. Low battery + not charging degrades one tier and doubles the interval (triples for
   `WAITING`); on-trip floors at BALANCED; charging cancels it entirely.
5. Doze + background: active → interval `DOZE_MIN_ACTIVE_MS`; waiting → PASSIVE at
   `PASSIVE_INTERVAL_MS`.
6. Clamp the final interval to `[MIN_INTERVAL_MS, MAX_INTERVAL_MS]`.

## Hints

- Order matters: phase base → speed → battery → Doze → clamp. Pick a precedence and let the
  tests pin it; the doze-waiting case is effectively an override.
- Keep the accuracy floor logic separate from the interval math — the on-trip "never below
  BALANCED" rule is a clamp on the tier, mirroring the clamp on the interval.

## When you're green

- A Xiaomi phone kills your foreground service at 2 a.m. despite everything here being
  perfect. Which of these inputs saw that coming? (None. Hold that thought.)
- Battery percent is a lagging signal — a phone can read 60% and drop to 20% in ten minutes
  under a hot dashboard mount. What would you sample instead, and where does it enter this
  function?
- The rider's map shows the car jumping every 10 s in Doze. Product hates it. Whose problem is
  that — this policy's, or the interpolation on the rider side?

The **planted model deficiency** is in that first question. `CadencePlan` can only choose a
cadence; it cannot *demand the foreground service or wakelock it needs to survive*. On an OEM
battery-killer the perfect interval is moot because the process is dead. The output type can
express "how often" but not "keep me alive." Name what the plan is missing. Sixth time asking.
