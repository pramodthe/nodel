# A model Android won't start in the background is "blocked", not a failure

The first step toward work Nodel does by itself (check-ins it plans, a nightly tidy). Nodel's models run in engines
that are foreground services; with Nodel in the background (the phone locked, Nodel closed) Android refuses to start
one. Nodel had a failure class for this, `AiFailure.BACKGROUND_BLOCKED`, but nothing produced it: the refusal reached
every caller as an ordinary error. realme GT 7 Pro, 10 December 2026.

## What the refusal did

- **Learning** (`SourceSync`) counted it as a failed try: after 6, a note was skipped until Nodel's process started
  again, which can be long after Nodel is next opened (the process often survives).
- **Reading photos and PDFs** (`OcrWorker`) failed the job after 3 tries and marked the note FAILED.
- **Embedding** (`EmbedWorker`) failed the job after 3 tries.
- **The Plans and Finance graph rebuilds** counted every sentence d1 couldn't read and tried again a minute later, 6
  times, then stopped until the notes next changed.

## The check

`--ei model_bg_check 45` (debug builds, `spike/BackgroundModelCheck`) closes LFM3 while Nodel is open, sends nothing
anywhere, and 45 s later, with Nodel sent to the background and the screen off, a background job asks LFM3 one word.

| | Run 1 | Run 2 | Run 3 |
|---|---|---|---|
| Before | `ForegroundServiceStartNotAllowedException`, not an `AiException` | the same | the same |
| After | `AiException BACKGROUND_BLOCKED`, 3 ms | 16 ms | 10 ms |

Each run: Nodel in the background (lifecycle CREATED), phone locked, LFM3's engine not running. Android's own log
says why: `Background started FGS: Disallowed … BFGS denied: true; tempAllowListReason: <null>`.

## The change

- `Engine.start` turns Android's `ServiceStartNotAllowedException` into `AiException(BACKGROUND_BLOCKED)` (no other
  unit is tried); `Engine.stop` leaves an engine running if Android won't let Nodel ask.
- Learning: a blocked part counts no try and sets no rest (a rest would hold up to 15 minutes after Nodel opens); the
  background job stops instead of rescheduling, and the foreground drainer carries on when Nodel is opened
  (`SourceSync.afterFailure`, tested in `SourceRulesTest`).
- Reading and embedding: a blocked job goes back untried (`JobDao.release`), the worker stops, and both workers are
  started again whenever Nodel comes to the foreground.
- The Plans, Finance and Actions graph rebuilds wait for Nodel to be opened instead of using up their 6 tries
  (`AppGraph.syncUntilDone`).

## Limits

- The phone's data held nothing for the chain to work on (one document, nothing waiting to be learned, no reading or
  embedding jobs, no Plans or Finance records), so the steps after the refusal are covered by the unit test and the
  code, not seen on the phone. `am kill` didn't end Nodel's process, so a cold start by a background job wasn't seen
  either.
- Nothing here makes a model run in the background; it only stops the refusal from being counted as a failure. Whether
  a model can run at night is the next step (the spike).
- The planned gate on when engines may start (`ModelWindow`) waits for the spike: it is only needed if Nodel gets a
  battery exemption, and it could block a start that works today.
