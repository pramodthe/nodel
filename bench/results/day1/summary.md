# Day 1 — Extraction spike (B1 partial, B8 partial)

Device: realme GT 7 Pro (RMX5011, SM8750), Android 17 · On-device model: `OnDeviceModelOption.STABLE` → **nano-v4-fast** · Mode: `ONLY_ON_DEVICE` · 10 Maya notes (`testdata/maya/notes.jsonl`)

| Metric | extract.v1 | **extract.v2** | Checkpoint-0 bar |
|---|---|---|---|
| Structured-output validity | 90% (1 policy-check error) | **100%** | ≥ 90% ✅ |
| Quotes exact substring | 86.7% (+13.3% tolerant) | **96.3%** (all locatable) | ≥ 75% ✅ |
| Facts per note | 1.7 | **2.7** | — |
| Ungrounded entities (not in note) | several (copied from prompt examples) | **0** | 0 ✅ |
| Latency p50 / max | 9.1 s / 13.9 s | **7.7 s / 10.4 s** | ≤ 10 s p50 ✅ |
| On-device calls | 9/9 | **10/10** | — |
| Hello (on-device, 1 word) | 190 ms | — | — |
| Warm-up | 698 ms | — | — |

**v1 → v2 changes:** placeholder examples (the model copied persona names from examples into unrelated notes), "most notes contain 2–6 facts", explicit Event/Observation guidance for health and habits, split payment + to-do, entities must appear in the note; retry on ErrorCode 9 (busy/quota) and 11 (policy check); guard against duplicate runs on activity recreation.

**Remaining issues (for extract.v3 / Validator):**
- Type confusion: "took medication late" → Instruction (should be Observation); "messaged Tom" → Commitment; "Tom requested an answer" → Decision.
- Misses: Tom in n10 ("Tom asked for the Leeds deck"), merchant name on receipt (n08), "sister has a flat in Kemp Town" (n07).
- Amounts dropped from Purchase summaries (£24, £40) → add "include amounts".
- Entity noise: "sleep", "seizures", "Sunday" as entities → filter by type/stoplist in Validator.

**Decision: GO.** Raw results: `raw/extraction-stable-20261122-001936.json` (v2), `raw/bench/*` (v1).

---

## Spikes 5.2–5.4 (Nov 22)

### 5.2 Speech-to-text

| Engine | Result |
|---|---|
| ML Kit GenAI Speech Recognition, **Advanced** (Gemini Nano) | Model downloaded (46 MB), but recognition fails with `ERROR_TYPE_AICORE_NOT_ENABLED_RUNTIME_LIMITS`. AICore log: "aicore config disabled / AiCore not enabled due to system runtime limits" — server-side gating on this device, not our code. Also needs `RECORD_AUDIO` even for file input. |
| ML Kit GenAI Speech Recognition, **Basic** | Download queued ("will be retried automatically"); not yet testable. |
| **Platform on-device `SpeechRecognizer`** (API 33 `EXTRA_AUDIO_SOURCE`, segmented session) | ✅ **605 ms for 14.1 s of audio, WER 15.2%** (en-AU pack; en-US pack is a 62 MB system download). Most errors are formatting ("Dr"/"Doctor", "10 30"/"ten thirty", "3"/"third"); one real miss: "Priya" → "pre of". |

**Decision:** platform on-device `SpeechRecognizer` is the primary engine; ML Kit GenAI is re-checked at start-up and used if it reports `AVAILABLE` *and* a recognition succeeds. Add a post-pass that snaps near-miss tokens to known entity aliases (fixes names like Priya).

### 5.3 Embedder — EmbeddingGemma 300M (MediaPipe TextEmbedder `tasks-text:1.2.3`, int4/int8 `.task`, 184 MB)

| Metric | Result |
|---|---|
| Load from `filesDir` | 277 ms, +151 MB native heap |
| Embed one note (CPU) | cold 421 ms, warm p50 490 ms, p95 921 ms |
| Retrieval sanity (8 questions over 10 Maya notes) | 768d: top-1 6/8, top-3 8/8 · **256d: top-1 8/8**, top-3 8/8 · 128d: top-1 8/8 |

**Decision:** EmbeddingGemma 300M, Matryoshka-truncated to **256 dims** + L2 normalised, with the RETRIEVAL_QUERY / RETRIEVAL_DOCUMENT format contexts. Embedding runs in WorkManager (no AICore restriction); the query embed adds ~0.5 s to Ask. EmbeddingGemma 2 (`.litertlm`) is supported by the same `TextEmbedder` via LiteRT-LM — optional upgrade later, not needed.

### 5.4 Vector search — brute force, 10k × 256 float32

p50 **2.23 ms**, p95 2.28 ms, 10 MB RAM (target ≤ 20 ms ✅). No ANN index needed.
