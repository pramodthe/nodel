# Day 5 — Agent (B4), receipts (B6), policy

Device: realme GT 7 Pro, Gemini Nano 4 Fast (`STABLE`), everything on-device (no Firebase project yet). Fixed "now" = Sun 22 Nov 2026 10:30.
Harness: `app/.../spike/Day5Bench.kt` (lab buttons or `--es spike b4|b6`). Data: `testdata/maya/actions.jsonl`; receipts are drawn on-device (`bench/receipts/*.png` on the phone).

## B4 — agent: exact tool + arguments (10 requests)

| Run | Score | Failures |
|---|---|---|
| 1 | 7/10 (70%) | a02 model dropped "Carol" from the to-do text · a07 Nano refused "I've paid Priya back for the concert" (ErrorCode 11 policy check, 3/3 attempts) · a10 "29th" (no "the") not parsed |
| **2** | **10/10 (100%)** | — |

Fixes (general, not per-case): `DateResolver` accepts bare ordinals; prompt action.v2 "keep every name in text"; deterministic on-device fallback for simple completions ("I've paid/done/sent X", "mark X as done") when Nano refuses — it still goes through validation and the preview.
Caveat: fixes were made while looking at these 10 requests.

Checkpoint walkthrough on the phone: "Remind me to call Daniel Thursday at 6" → preview "Add to-do: Call Daniel · Reminder Thu 26 Nov at 18:00 · Person: Daniel · On-device" → Confirm → action + reminder rows + audit `done` → Undo → action removed, reminder removed, audit `undone`. ✅

## B6 — receipts: merchant / date / total (5 synthetic receipts, OCR + Nano with the image)

| Run | Field accuracy | Notes |
|---|---|---|
| 1 | 11/15 (73%) | all 4 misses were dates copied as printed (30/10/2026, 14 Aug 2026, 12-10-2026, 15.11.2026) |
| **2** | **15/15 (100%)** | dates normalised on-device (`DateResolver.normalizeDate`, UK day-first); 2.0–2.8 s per receipt |

Caveat: receipts are clean, computer-drawn (slight rotation + noise). Real crumpled receipts will score lower.

Checkpoint: a receipt photo becomes a note "📷 Receipt for a desk lamp from Lighthouse Home Store — LIGHTHOUSE HOME STORE, £24.00, 2026-10-30" + a Purchase fact; "Find the desk-lamp receipt" returns it with the photo (find mode skips generation). ✅

## Policy

`PolicyRepository` with bundled defaults (active now) and Remote Config fetch + real-time updates (when `google-services.json` exists); `AiClient` reads the policy per call. **Live-change checkpoint not yet verifiable — no Firebase project.**
