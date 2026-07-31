# Mobility Android — Staff/Senior Prep Track

Target companies: Ola, Uber, Rapido.
Format: build → break → interrogate. I write a spec plus a failing test suite; you
implement; I review as a staff interviewer, then escalate.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test
```

Pure Kotlin/JVM — the whole suite runs in seconds, no emulator, no `Location`, no
`FusedLocationProviderClient`. Every physical-world concern (a GPS fix, a Doze window, a
dead socket, a killed process) is modelled as data so the logic that reacts to it is
testable without a device. Each session lives on its own branch, `session-NN`, chained so
each contains everything before it.

## Status

| # | Session | Branch | State |
|---|---|---|---|
| 1 | Trip state machine | `session-01` | 🔴 scaffolded |
| 2 | Dispatch / offer state machine | `session-02` | 🔴 scaffolded |
| 3 | Background location fusion | `session-03` | 🔴 scaffolded |
| 4 | Location breadcrumb outbox | `session-04` | 🔴 scaffolded |
| 5 | Retry / timeout handling | `session-05` | 🔴 scaffolded |
| 6 | Battery-adaptive location cadence | `session-06` | 🔴 scaffolded |
| 7 | Geofencing (pickup / dropoff) | `session-07` | 🔴 scaffolded |
| 8 | ETA / route progress | `session-08` | 🔴 scaffolded |
| 9 | Fare & surge correctness | `session-09` | 🔴 scaffolded |
| 10 | Trip reconciliation / crash recovery | `session-10` | 🔴 scaffolded |
| 11 | System design round | `session-11` | 📄 prompt + rubric |

Every session is red on purpose. You build them in order; I review each when it's green.

## The through-line

One idea recurs in every session, in a different costume. **"Unknown" is not "over."**

A location you can't trust is not a location you're at. A driver who hasn't answered has not
declined. A trip whose completion you couldn't confirm has not ended. A socket that died
told you nothing about the world on the other side of it. Every session has a state that
means *I don't know yet*, and the whole game is refusing to fold it into a terminal answer.

| Session | The unknown | Cost of folding it into a terminal answer |
|---|---|---|
| 1 | `TripState.Reconciling` | Fabricate "completed" (or "cancelled") for a trip you couldn't confirm |
| 2 | `OfferState.Offered` past its clock | Report a driver who never answered as one who declined |
| 3 | A fix with unknown accuracy | Snap the car to a lie and route the rider to the wrong block |
| 4 | An un-acked breadcrumb batch | Drop trip history, or double-count a stretch of a fare |
| 5 | `RetryVerdict.Reconcile` | Retry a ride request that already dispatched — two cars, one rider |
| 6 | A doze / low-battery window | Kill tracking outright instead of degrading it |
| 7 | A dwell that hasn't cleared hysteresis | Fire "arrived" on a GPS spike a block from pickup |
| 8 | A stale / low-confidence ETA | Let progress run backwards and the map jump |
| 9 | A fare not yet finalized | Charge the estimate, or charge before tolls/surge settle |
| 10 | Which trip is active after a kill | Resume the wrong trip, or start a duplicate |

A second theme runs alongside it, the one worth more than any single session: **can this
type express every correct answer?** Each session has one deliberately planted model
deficiency — a signature that cannot represent something the caller genuinely needs. Finding
it *before* you implement to it is the habit interviewers are actually testing for. I plant
one every time and tell you to go find it.

A third, quieter theme, specific to this domain: **degraded is not off.** Low battery, Doze,
a weak fix, a backgrounded app — the naive move is to stop. The staff move is to keep a
worse version of the signal flowing and tell the truth about how bad it is.

## Sessions

**1 — Trip state machine.** A pure reducer over the ride lifecycle
(`Searching → DriverEnRoute → ArrivedAtPickup → OnTrip → Completed/Cancelled`), with a
three-way transition result (`Valid`/`Ignored`/`Illegal`), sequence-gated against stale
dispatch delivery and rank-gated against semantically regressive events. A `Reconciling`
state that a lost connection degrades *into* rather than failing out of.

**2 — Dispatch / offer state machine.** The driver-side offer: `Offered → Accepted /
Declined / Expired`, with the timeout as a first-class outcome, not an error. "Didn't
answer" and "said no" are different facts with different consequences (acceptance-rate,
reassignment), and the type must keep them apart.

**3 — Background location fusion.** Accuracy-gated filtering of a raw fix stream: reject
jitter, reject implausible speed, prefer the fix you can trust over the fix that's newest,
and carry *unknown accuracy* as its own thing rather than treating it as either good or bad.

**4 — Location breadcrumb outbox.** A durable, ordered buffer of location + trip events with
batching, backpressure when the queue outgrows memory, at-least-once upload keyed on a batch
idempotency token, and a clean answer to "the upload timed out — did the server get it?"

**5 — Retry / timeout handling.** Request classification on whether the call *may have
landed*, a deadline budget that spans retries instead of resetting per attempt, backoff with
jitter, and the `Reconcile` verdict that stops a retry loop which could otherwise dispatch a
second car.

**6 — Battery-adaptive location cadence.** A pure policy mapping (trip state, speed, battery,
charging, Doze, foreground) to a sampling interval and accuracy tier. The whole point is that
"off" is a last resort the policy almost never reaches — it degrades cadence long before it
surrenders the signal.

**7 — Geofencing (pickup / dropoff).** Enter/exit detection with hysteresis and a dwell
requirement, radius sized against the fix's own accuracy, so a single GPS spike can't fire a
false "driver arrived" and a car idling on the boundary doesn't flap.

**8 — ETA / route progress.** Monotonic progress along a route: distance-remaining that never
increases on noise, an ETA carrying its own confidence, and a rule for when a fresh-but-worse
estimate should yield to a stale-but-trusted one.

**9 — Fare & surge correctness.** Money in minor units, surge as a rational multiplier rather
than a `Double`, rounding as a stated policy, and a fare that can be *estimated*, *running*,
or *finalized* — three different truths the UI must never conflate.

**10 — Trip reconciliation / crash recovery.** Cold start after a process kill: which trip
was active, was the last local transition ever persisted, and a recovery planner that checks
the write-ahead invariant instead of guessing an outcome. Two devices on one driver account,
reconciled.

**11 — System design round.** A 45-minute prompt with scripted interruptions and a rubric:
design the driver-side location + trip-lifecycle pipeline for a city fleet, under Doze and
OEM battery killers, flaky rural connectivity, and a dispatch backend that is the ordering
authority. Ties all ten together.

## Not covered, worth knowing exists

Map-matching / road snapping as a service dependency; driver-online session integrity and
multi-account abuse; cancellation-fee and no-show fraud signals; foreground-service
lifecycle and OEM allowlist survival (Xiaomi/Oppo/Vivo killers); silent push as a trip-resync
trigger; surge-zone geofencing at city scale; H3 / geohash indexing for supply-demand; trip
replay and dashcam/event upload under metered networks.
