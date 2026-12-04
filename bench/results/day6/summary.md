# Day 6 — extract.v3, verifier, Firebase live

## B2 / B3 after extract.v3 (second-person summaries, introductions as facts) + answer verifier

| | Day 3 final | **Day 6** | Target |
|---|---|---|---|
| B2 hybrid Recall@5 / MRR | 95% / 0.743 | **95% / 0.693** | ≥ 75%, > keyword (90%) ✅ |
| B3 key-point coverage | 59.4% | **71.9%** | ≥ 80% ❌ |
| B3 citation validity | 85.0% | **90.0%** | ≥ 90% ✅ |
| B3 refusals (unanswerable) | 4/5 | **5/5** | 5/5 ✅ |
| B3 p50 (on-device, end to end) | 5.4 s | **5.4 s** | ≤ 6 s ✅ |

Remaining B3 errors are Nano synthesis errors (e.g. "Aunt Carol is the sister of Rosa" — two facts wrongly joined), not retrieval.

## Firebase (project `brain2-hybrid-ai`)

- Cloud hello: `gemini-3.8-flash` → "This model is currently experiencing high demand" (free tier), `gemini-3.5-flash-lite` → 2.3 s. Policy: primary from Remote Config, automatic fallback on overload.
- **Remote Config live update verified:** publishing `cloud_model_name=gemini-3.5-flash-lite` was picked up by the running app (`policy from remote config (live)`) without restart.
- **Reflect end to end:** first attempt **blocked by A2** (fact summaries repeated 8+ words of the note) → fix: such summaries become "details withheld (involves …)". Second attempt passed A1–A4, was sent (4,065 chars), names restored on the phone. Independent scan of the ledger payload for every known alias: **0 found**.
- Ledger at the time: 102 on-device, 1 sent, 3 blocked, 1 failed.
