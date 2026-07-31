# Session 4 — Location Breadcrumb Outbox

## Your task

Implement the five operations in
`mobility-core/src/main/kotlin/dev/prep/breadcrumb/OutboxPlanner.kt`:
`enqueue`, `nextUpload`, `onAck`, `onTimeout`, `onReject`.

The tests are red. Make them green without editing them.

```bash
cd ~/StudioProjects/mobility-prep && ./gradlew :mobility-core:test --tests "dev.prep.breadcrumb.*"
```

## The one idea

The driver drives through a dead zone for twenty minutes. Location keeps flowing (session 3
told you never to stop it), so it has to go *somewhere* — a durable, ordered buffer that
drains when the link comes back. Two things make this a staff problem, not a queue:

**A timeout is not a failure.** The upload hangs and the socket dies. Did the server get the
batch or not? You don't know. Drop it and you lose a stretch of the trip; blindly re-send a
*new* batch and the server double-counts it into the fare. The answer is at-least-once with an
idempotency key: keep the exact batch, resend it under the *same* `BatchKey`, and let the
server dedupe. `NEEDS_RETRY`, not "gone."

**Backpressure has a priority.** Memory is finite; a buffer that grows without bound is an OOM
on a ₹6,000 phone. So under pressure you drop — but you drop the *expendable* crumb (a routine
ping) and never the `CRITICAL` one (trip start/end, the thing the fare is computed from). A
full buffer of criticals grows past capacity rather than dropping one.

## Rules the tests encode

1. Crumbs upload in seq order, exactly one batch in flight at a time.
2. `onTimeout` → `NEEDS_RETRY`, crumbs retained; `nextUpload` resends the **same** key.
3. `onAck` drops exactly the acked crumbs; a stale ack (wrong key) is a no-op.
4. `onReject` (permanent) quarantines that batch's crumbs and lets the rest of the queue move.
5. `enqueue` at capacity drops the oldest `NORMAL`; `CRITICAL` is never dropped.

## Hints

- `pending` is the source of truth and stays seq-ordered. `inFlight` *references* the head
  batch but does not remove it from `pending` until it's acked — a crash mid-upload must not
  lose it.
- The `BatchKey` is built once, when the batch is formed (`batch-{firstSeq}-{lastSeq}`), and
  reused verbatim on retry. Re-deriving it from a re-batched set is the bug that defeats
  server dedupe.
- `nextUpload` is where the one-at-a-time rule lives: `SENDING` → `Idle`, `NEEDS_RETRY` →
  resend the same batch, otherwise form a fresh one from the head of `pending`.
- Backpressure only drops crumbs that are not currently in flight.

## When you're green

- The app is killed with a batch `SENDING`. On restart you reload the `Outbox` from disk.
  What status is that batch, and what do you do with it?
- The queue is 500 pings and the driver has been offline for an hour. Connectivity returns for
  four seconds, then dies again. What actually gets uploaded, and in what order?
- Two crumbs, same `seq`, because the driver reinstalled mid-shift and the counter reset.
  What does your `BatchKey` do now?

That last question is the **planted model deficiency**. `BatchKey` built from a per-device
`seq` range is not globally unique across a reinstall or a second device (the dual-device
driver of session 10). Two genuinely different batches can collide on one key and the server
dedupes away real trip data. Name what the key is missing. Fourth time asking.
