# Session 2 — Dispatch / Offer State Machine

## Your task

Implement `OfferReducer.reduce(offer, event): OfferTransition` in
`mobility-core/src/main/kotlin/dev/prep/dispatch/OfferReducer.kt`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.dispatch.*"
```

## The one idea

**An offer that timed out is not an offer that was declined, and a local accept is not an
assignment.** Both halves of that sentence are the whole session.

The first half is a fairness problem. A decline is a choice and feeds the driver's
acceptance-rate; an expiry might mean the driver was mid-turn, or the notification never
rendered, or the app was in Doze. Collapse the two and you punish a driver for a phone that
failed them. `Expired` and `Declined` are different terminal states with different effects
(`ReportExpiry` vs `ReportDecline`) for exactly this reason.

The second half is a correctness problem. When the driver taps Accept, you do **not** own the
trip yet — dispatch broadcast that offer to several drivers and only one wins. So Accept moves
to `AwaitingConfirm` (the "I don't know yet" state) and emits `ConfirmAcceptance`. You start
the trip only when dispatch sends `AssignmentConfirmed`. Trust the local tap and two drivers
show up for one rider.

## The states

`Offered` → the driver acts (`AwaitingConfirm`, `Declined`) or the clock does (`Expired`).
From `AwaitingConfirm`, dispatch decides: `Accepted`, `Lost`, or `Withdrawn`. Every terminal
absorbs everything after it — a late confirm after a withdrawal must not resurrect the offer.

## Rules the tests encode

1. Terminal states absorb everything (`Ignored`).
2. Dispatch events ordered by `seq`, not arrival.
3. A duplicate accept while `AwaitingConfirm` is `Ignored`, never `Illegal`.
4. `Expired` ≠ `Declined`. Never emit one's effect for the other.
5. Accept → `AwaitingConfirm` + `ConfirmAcceptance`. Never straight to `Accepted`.
6. Reaching terminal emits exactly one `NotifyOfferSettled`.
7. Impossible transitions (`Illegal`): decline after accept, confirm before accept,
   assignment-lost before any accept.

## Hints

- Same gate skeleton as session 1: seq gate → advance high-water mark → terminal absorb →
  `when (event)`. There is no `Idle` here; the offer is born `Offered`.
- `DeadlineElapsed` is one event with two meanings. In `Offered` it is the countdown (compare
  against `expiresAtEpochMs`). In `AwaitingConfirm` it is the confirm-poll timer (compare the
  elapsed against `CONFIRM_STUCK_THRESHOLD_MS`). The state tells you which.
- `AwaitingConfirm.acceptedAtEpochMs` is the origin for stuck detection — carry the real
  wall clock in, or every confirm looks stuck on its first tick.

## When you're green

- Dispatch broadcasts one offer to five drivers. Three accept within the same 200ms. Walk me
  through what each of the five phones is showing, and when.
- The confirm never comes back — the driver's link died right after Accept. The app is killed.
  On cold start, what state do you restore, and what do you ask dispatch?
- Product wants a "you were too slow" nudge distinct from "you passed." Which states already
  carry that, and which one is lying to you?

There's a **planted model deficiency**. Look hard at `Expired` and the acceptance-rate story
above: the type cannot express the one distinction that makes the metric fair. Name it, and
tell me what field on what type fixes it. Second time asking.
