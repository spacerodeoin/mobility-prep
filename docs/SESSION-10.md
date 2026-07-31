# Session 10 — Trip Reconciliation / Crash Recovery

## Your task

Implement `plan` and `reconcileDevices` in
`mobility-core/src/main/kotlin/dev/prep/recovery/RecoveryPlanner.kt`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.recovery.*"
```

## The one idea

This is where every earlier session's "unknown is not over" comes due. The OS killed your
process mid-trip — Doze, an OEM reaper, a crash. On restart you read one thing off disk: the
last snapshot. The question is what you're allowed to *do* with it.

The rule is the **write-ahead marker**. Before you run a side effect (dispatch a car, start
the foreground service, fire the trip-ended notification) you persist an intent marker, and
you clear it only after the effect returns. If that marker survives a crash, you are in the
one state you must never guess about: the effect *may* have run. Re-run it and you double-
dispatch or double-notify; skip it and you strand a trip. So you `Reconcile` — go ask
dispatch — instead of resuming blind. A snapshot with no pending marker is clean and can
`Resume`.

The second half is the dual-device driver: same account signed in on two phones, both holding
a snapshot of the same trip. Exactly one is authoritative, and the tiebreak is the *dispatch*
high-water seq — the global one, not a device-local counter — with the later write breaking a
tie.

## Rules the tests encode

1. No snapshot → `StartFresh`.
2. Outstanding `pendingWrite` → `Reconcile` (even from a terminal phase — an unfinished
   notify must be asked about, not discarded).
3. Terminal + no pending write → `Discard`.
4. `RECONCILING` → `Reconcile`.
5. Otherwise → `Resume`.
6. Higher `lastSeq` wins between devices; equal seq → later `updatedAtEpochMs`; identical →
   `Consistent`; different trip ids → `require` failure.

## Hints

- Order the `plan` checks so `pendingWrite` is evaluated *before* the terminal-discard — that
  ordering is the whole point of case 2.
- `reconcileDevices` treats a null seq as lower than any real seq (`?: -1`).

## When you're green — the running deficiency, cashed in

Every session planted a type that couldn't express a correct answer. This session is where the
thread ties off:

- Session 4's `BatchKey` needed a device id. Here's why: `reconcileDevices` compares
  `lastSeq`, but a *device-local* counter isn't comparable across two phones at all — only the
  *dispatch* seq is. `TripSnapshot` gives you one `lastSeq` and no way to say which kind it is,
  and no `deviceId` to detect the split-brain where both phones think they're authoritative.
- Name the two fields `TripSnapshot` is missing, and show how they also fix session 4's key.

Then the finale (session 11) puts all ten together under one system-design prompt.
