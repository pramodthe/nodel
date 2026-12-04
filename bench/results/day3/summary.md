# Day 3 — Retrieval (B2) and answers (B3)

Device: realme GT 7 Pro (SM8750), Gemini Nano 4 Fast (`STABLE`), EmbeddingGemma 300M @256d, all on-device (no Firebase project yet).
Data: `testdata/maya` — 40 synthetic notes, 25 questions (20 answerable, 5 unanswerable). Fixed "today" = 2026-11-22.
Raw JSON: `raw/` (gitignored). Harness: `app/.../spike/RetrievalBench.kt` (lab buttons or `--es spike bench`).

## B2 — retrieval (Recall@5 / MRR over expected notes)

| Config | Run 1 (initial) | **Final** |
|---|---|---|
| keyword-only (FTS4 + Kotlin scoring) | 85.0% / 0.619 | 90.0% / 0.765 |
| vector-only (EmbeddingGemma) | 65.0% / 0.510 | 80.0% / 0.686 |
| graph-only (two-hop CTE + mentions) | 65.0% / 0.413 | 75.0% / 0.455 |
| keyword + graph (no embedder mode) | 80.0% / 0.571 | 90.0% / 0.706 |
| **hybrid (RRF)** | 70.0% / 0.549 | **95.0% / 0.743** |

Checkpoint 2 bar: Recall@5 ≥ 75% ✅ and hybrid > keyword-only ✅ (+5 pts; the design.md B2 stretch target of +15 pts is not met). Hybrid MRR is slightly below keyword-only.
**Caveat:** fixes were made while looking at these 20 questions. They are general (below), not per-question, but treat the final number as optimistic until a held-out set is added.

What changed between runs (all general mechanisms):
1. **Parser keywords are stopword-filtered** ("who", "is" were polluting lexical scores).
2. **Gentle recency:** `floor 0.5 + 0.5·exp(-Δ/365d)` instead of `exp(-Δ/120d)` — a March decision was scored ×0.12 and sank.
3. **Entity mentions in the graph signal:** chunks of notes whose text names a seed entity are depth-0 hits; entities one hop away contribute depth-1 mentions ("Daniel's sister" → Rosa → the note with her number). For "Who is X?" questions the oldest mention ranks first (introductions).
4. **Vector list capped at 15** so a weak signal (names) cannot swamp RRF.

## B3 — answers (full Ask pipeline, on-device)

| Metric | Run 1 | Run 2 | **Final** | Target |
|---|---|---|---|---|
| Key-point coverage (answerable) | 59.4% | 59.4% | **59.4%** | ≥ 80% ❌ |
| Citation validity (cites an expected note) | 88.2% | 84.2% | **85.0%** | ≥ 90% ❌ |
| Refusals on unanswerable | 4/5 | 4/5 | **4/5** (q20 prose refusal — fixed after the run) | 5/5 |
| Answers computed on-device | 17/17 | 20/20 | **21/21** | — |
| Latency p50 (parse + retrieve + answer) | 5.0 s | 5.3 s | **5.4 s** | ≤ 6 s ✅ |

Bugs found and fixed by B3 (each now has a unit test where applicable):
- **Privacy leak caught by our own assertion (q14, q19, q20 blocked):** relationship labels were inserted *after* alias replacement, so a label like "task covered by Jonah" leaked a name. A1 blocked the call (nothing was sent). Fix: labels are redacted too, and only people get labels. Test: `relationshipLabelsAreRedactedToo`.
- **PII made answers impossible (q06, q21):** phone numbers and addresses were scrubbed to a bare `[PHONE]`, so even the on-device answer could not give Rosa's number. Fix: numbered reversible PII tokens (`[PHONE_1]`) restored on-device; prompt answer.v2 explains tokens. q06 now: "The phone number for Rosa is 07700 900123 [11]" — the number never appears in the payload.
- Citation formats like `[1, 7]` normalised; answers with no valid citation become refusals (R7.3); prose refusals detected.

Remaining quality gaps (Nano answer quality, not retrieval — the right note is in the top 5 for 19/20):
- **People questions** (q02–q04): answers describe recent interactions instead of who the person is; relationships sometimes inverted ("aunt of Mum"). Introductions like "my contact there is Gemma" are not extracted as facts.
- **"The writer"** leaks into answers from fact summaries → extract.v3 should write summaries in second person.
- **Multi-note synthesis** (q14, q18, q22, q23): Nano picks one source and misses the second key point or confuses near-identical facts (two Halcyon invoices).
- Scoring is strict substring matching; some misses are paraphrases ("payday" vs "28th").

Next levers (Day 6 hardening): extract.v3 (second-person summaries, `Relationship` facts for introductions), a people "entity card" source in the context, and a cloud answer comparison (B9) once Firebase is configured.
