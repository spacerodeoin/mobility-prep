# Session 1 — Trip State Machine

## Your task

Implement `TripReducer.reduce(trip, event): TransitionResult` in
`mobility-core/src/main/kotlin/dev/prep/trip/TripReducer.kt`.

35 tests are red. Make them green without editing the tests.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test
```

## Read the model first

`Model.kt` encodes design decisions I made deliberately. Understand *why* before you start,
because I will ask you to defend or attack each one:

1. **`Seq` is dispatch-stamped and monotonic; it is nullable on locally-originated events.**
   The client (rider taps, connectivity signals, timers) is never the ordering authority.
2. **`TripState.rank` — a total order over states.** A lower rank may never overwrite a
   higher one *through the ordinary path*. The one exception is a local event that
   deliberately steps down (see `Reconciling`), which you handle explicitly.
3. **`Reconciling` carries `lastKnown`.** It is the "I don't know yet" state. Losing the link
   mid-trip degrades *into* it; you never fail *out* into `Cancelled`/`Completed` on a guess.
4. **`TransitionResult` is three-way** — `Valid` / `Ignored` / `Illegal`. Most implementations
   have two. Collapsing a duplicate webhook (`Ignored`) into the same bucket as a genuinely
   impossible transition (`Illegal`) is the bug: one is expected delivery, the other pages.

## The seven invariants

1. Terminal states (`Completed`, `Cancelled`) absorb every subsequent event — `Ignored`.
2. Out-of-order dispatch events are dropped by **sequence**, not arrival time.
3. Duplicates are `Ignored`, never `Illegal`. Dispatch delivery is at-least-once.
4. A lost connection produces `Reconciling`, **never** `Cancelled` or `Completed`.
5. Entering an active state (`DriverEnRoute` and beyond) starts location tracking; reaching
   terminal stops it. Entering an "unknown" state (`Searching`, `Reconciling`) schedules a
   reconcile; leaving it cancels the reconcile. Location keeps running *through* `Reconciling`.
6. Reaching terminal emits exactly one `NotifyTripEnded`.
7. Genuinely impossible transitions return `Illegal` so they can be alarmed on.

## Why rank AND sequence

This trips up most candidates, so here it is explicitly.

`Seq` protects against **stale delivery** — an old event arriving late.
`rank` protects against **semantically regressive** events that are legitimately new.

Concretely: your match-status poll fires while the rider is already `OnTrip`. It was slow,
and it comes back stamped `StillSearching(seq=9)` — a *higher* sequence than anything you've
seen, because the backend stamped it when it replied, but a *semantically older* truth.
Sequence alone says "apply it" and you walk an in-progress trip back to searching. That is
`OutOfOrderDelivery.a still-searching poll never downgrades an already advanced trip`.

Two orthogonal guards. Both required.

## Hints if you get stuck

- Structure the gates in order: sequence gate → advance the high-water mark → terminal
  absorb → `Idle`-with-a-dispatch-event is `Illegal` → `when (event)`.
- The seq gate must not run on events where `seq == null`. The high-water mark advances even
  when the transition is ultimately `Ignored` — a rank-blocked event still tells you where
  the backend's clock is.
- `DriverArrived` / `TripStarted` / `TripCompleted` carry no driver id. Pull it from the
  current state (and, when reconciling, from `lastKnown`). A small `activeDriver(state)`
  helper pays off.
- Location tracking is "running" in any active state *and* in `Reconciling` (because you
  keep it on through a dropout). Start it only when entering active from a non-tracking
  state; stop it only at terminal, and only if it was running. That is what keeps a
  Searching→Cancelled path from emitting a bogus `StopLocationTracking`.
- `Ignored` carries no effects by construction. Lean on that.

## When you're green

Tell me and I'll review it the way a staff interviewer would, then hit you with the
escalation round. A preview of where that goes:

- Dispatch stops stamping sequence numbers on one event type next quarter. Now what?
- Your reducer is pure, but `StartLocationTracking` is executed by something. What happens if
  the process dies between returning `Valid` and starting the foreground service? (This is
  session 10, but I want your instinct now.)
- Two devices, same driver account, same trip, both reducing independently. Reconcile them.
- The rider cancels, you degraded to `Reconciling`, and the reconcile never resolves because
  the app was killed. Where does the cancellation-fee truth live?

There's a **planted model deficiency** in `Model.kt` — a signature that cannot represent
something a correct caller genuinely needs. It shows up the moment a trip ends but its fare
isn't final yet (tolls, surge reconciliation, wait-time all settle *after* dropoff). Find it
before you implement to it, and tell me what you'd change. First time asking — it becomes a
habit.
