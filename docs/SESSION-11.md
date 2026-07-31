# Session 11 — System Design Round

No code. A 45-minute design interview, run against the clock, with scripted interruptions.
Sessions 1–10 were the components; this is whether you can assemble them and defend the seams.

## The prompt

> Design the **driver-side location and trip-lifecycle pipeline** for a ride-hailing app (Ola
> / Uber / Rapido scale) in an Indian metro. A driver goes online, receives and accepts an
> offer, drives to pickup, runs the trip, and drops off. Your client must keep the backend's
> view of the trip and the driver's location correct and fresh, on a ₹8,000 Android phone,
> across dead zones and OEM battery killers, without draining the battery or the data plan.

Start by drawing the pipeline end to end: **fix → filter → cadence control → buffer → upload
→ trip state → UI**. Say out loud, for each stage, which session it is and what it owns.

## Constraints to pin down in the first 5 minutes

Don't design until you've stated these back:

- **Scale**: ~50k drivers online in the city at peak; a location ping every 4 s on-trip. Do
  the arithmetic on writes/sec and say it.
- **Ordering authority**: the dispatch backend stamps a monotonic seq per trip. The client is
  *never* the ordering authority. (Sessions 1, 2, 10.)
- **Connectivity**: minutes-long dead zones are normal, not exceptional. Design for offline as
  the default, online as the lucky case. (Session 4.)
- **Battery / OS**: Doze, App Standby, and OEM reapers (Xiaomi/Oppo/Vivo) will try to kill
  your process. A foreground service is mandatory on-trip; it is not sufficient. (Session 6.)
- **Money**: the trip produces a fare. Estimated ≠ running ≠ finalized. (Session 9.)

## Draw these, and be ready to zoom into any one

1. **The location path** — fused provider → accuracy/jitter filter (S3) → cadence policy
   reacting to phase/speed/battery/Doze (S6) → the breadcrumb outbox (S4). What runs in the
   foreground service, what's pure, what's persisted.
2. **The trip path** — the offer machine (S2) hands off to the trip reducer (S1); both are
   pure reducers fed by dispatch's seq'd events and local events; effects are executed by a
   thin impure shell. Where the write-ahead marker (S10) is persisted.
3. **The reconciliation path** — retry/timeout classification (S5) deciding retry vs the
   `Reconcile` verdict; cold-start recovery (S10); how a killed-mid-write trip gets made whole.
4. **The seams** — geofence arrival (S7) firing trip transitions; route progress (S8) feeding
   the rider's ETA; the fare states (S9) surfacing at completion.

## Scripted interruptions (the interviewer will cut in with these)

Answer each in 2–3 minutes, then return to your diagram.

1. *"The socket dies right after the driver taps Accept. What does each of the two phones show
   — the driver's and the rider's — for the next 30 seconds?"* (S2, S5, S1.)
2. *"A Xiaomi phone kills your foreground service at 2 a.m. mid-trip. Walk me from the kill to
   a correct resumed trip."* (S6, S10, S4.)
3. *"The driver drove through a 20-minute tunnel with no signal. Connectivity returns for 4
   seconds. What uploads, in what order, and how does the server not double-count the fare?"*
   (S4, S5, S9.)
4. *"Two riders on the same route, one on a cheap phone with 40 m GPS. Should their ETAs
   differ?"* (S3, S8.)
5. *"Same driver logs in on a second phone. Both think they own the active trip. Resolve it."*
   (S10.)
6. *"Now 8× this for a festival surge night. What breaks first — the client, the pipe, or the
   backend — and what do you shed?"* (Scale, S4 backpressure, S6 cadence.)

## Rubric (how a staff answer scores)

| Dimension | Senior | Staff |
|---|---|---|
| **Unknown ≠ over** | Handles the happy path and errors | Names the "I don't know" state at every stage and refuses to fabricate a terminal answer (S1/5/10) |
| **Ordering** | Uses timestamps | Separates dispatch seq (global authority) from device counters; explains rank vs seq (S1) |
| **Degraded ≠ off** | Stops tracking to save battery | Degrades cadence/accuracy and keeps a foreground service alive; treats "off" as offline-only (S6) |
| **Idempotency** | Retries on failure | Classifies may-have-landed, reconciles non-idempotent writes, keys batches for dedupe (S4/5) |
| **Money** | Avoids `Double` | Rational surge, stated rounding, estimated/running/finalized states (S9) |
| **Failure as default** | Designs for online, patches offline | Designs for offline; online is the exception; buffers and backpressure are first-class (S4) |
| **Type honesty** | Models the states | Can name, for each component, the one thing its types *can't* express and what he'd add (the planted deficiencies) |

## The through-line to land in your closing

Say it explicitly at the end: **every hard problem in this pipeline is the same problem wearing
a different costume — refusing to turn "I don't know yet" into a false certainty.** A fix you
can't trust, a driver who hasn't answered, an upload you couldn't confirm, a trip you were
killed mid-write on. The client's whole job is to hold that uncertainty honestly until the
authority resolves it — and to keep the signal flowing, degraded but never dark, the whole time.

## How to run this session with me

Give me the opening (constraints + top-level diagram) as your first message. I'll play the
interviewer: cut in with the interruptions above in a deliberately inconvenient order, push on
any hand-wave, and score you against the rubric at the end. Bring the ten components — I'll
know if you skip one.
