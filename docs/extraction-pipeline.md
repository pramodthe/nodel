# Entity and relationship extraction pipeline

How a note becomes nodes and edges in the context graph. Raw note text never leaves the phone: every model call here runs on the device (Qwen3.5-4B on the Snapdragon NPU through Qualcomm GenieX).

```mermaid
flowchart TD
  N[Note saved<br/>text · voice · share · photo OCR] --> J[(Durable job queue<br/>Room)]
  J --> D[ForegroundDrainer<br/>runs while Brain2 is open · heat-aware]
  D --> C[Chunker<br/>paragraphs, ≤ ~2,500 tokens]
  C --> X[Qwen on the NPU · extract.v4<br/>grammar from the @Generable schema:<br/>facts · entities · relations]
  X --> V[Validator]
  V --> RR[RelationRules<br/>deterministic patterns]
  RR --> ER[EntityResolver<br/>aliases · nicknames · You]
  ER --> W[ExtractionWriter<br/>one Room transaction]
  W --> S[ContextGraph.syncNote<br/>Relate · one transaction]
  W --> EM[EmbedWorker<br/>EmbeddingGemma 256-d]
  M[RelationMaintenance<br/>re-check stored edges when rules improve] --> W
```

| Step | Code | What it does |
|---|---|---|
| Capture and queue | `pipeline/`, `data/Job` | The note is saved first. A job with a dedupe key survives process death. |
| Foreground drain | `pipeline/ForegroundDrainer.kt` | Extraction runs while the app is open, one note at a time. Before each job it reads Android's thermal status and headroom: it pauses when the phone is warm and leaves a short gap when it is slightly warm. |
| Chunking | `extract/Extractor.kt` (`Chunker`) | Splits on paragraph boundaries within the on-device token budget. |
| Model call | `ai/Prompts.kt` (`extract.v4`), `ai/Extraction.kt` | One grammar-constrained call per chunk (`ai/Schema.kt` builds the GBNF from the schema). The model returns `facts[]`, `entities[]` and `relations[{subject, predicate, qualifier, obj, quote}]`, with "me" for the writer. Placeholder examples (`[PERSON_n]`) keep it from copying example names. |
| Validation | `extract/Validator.kt` | Facts and relations need an **exact quote** found in the note. Types and dates are normalised. Predicates are mapped through the ontology's synonyms and inverses. Stop-list entities are dropped. |
| Evidence check | `extract/RelationRules.kt` (`supported`) | A model edge is accepted only if the quote contains the predicate's cue words, endpoint classes fit the ontology's domain and range, and edges to "You" use first-person wording. |
| Rules | `extract/RelationRules.kt` (`extract`) | High-precision patterns add edges the model missed, with `source = rule`: Mum/Dad, Aunt/Uncle X, "X's sister is called Y", "my friend X", "X, my manager". |
| Entity resolution | `extract/EntityResolver.kt` | Aliases and nicknames (Pri → Priya), merge decisions, and the protected self entity "You". Fuzzy matches go to review. |
| Write | `extract/Extractor.kt` (`ExtractionWriter`) | One transaction replaces the note's model facts and relations (user edits are never touched), stores evidence spans, and removes orphans. |
| Graph sync | `graph/ContextGraph.kt` | Mirrors the note into Relate in one transaction: each entity gets its class label plus `Entity`, facts link by `INVOLVES` with a role, relations become typed edges. `Ontology.guard` refuses edges outside the ontology before they are written. |
| Maintenance | `extract/RelationMaintenance.kt` | When `RelationRules.VERSION` changes, stored edges are re-checked and rule edges added. No model calls are needed. |

**Design principle: the model proposes, code verifies.** An on-device model proposes relationships freely, and many of them are wrong. Every proposed edge has to pass grounding (an exact quote), the ontology (domain × range) and the evidence check (cue words) before it is stored, and high-precision rules add the edges the model misses.

**Measuring it.** The gold set is `testdata/maya/relations_expected.jsonl` (23 relationships). Run on the phone with `adb shell am start -n app.brain2/.MainActivity --es spike b10`.

**Known gaps.** Relationships that need reasoning across sentences are still missed: "her house in Hove" (whose?), or "my contact there is Gemma" when the company was named in the previous sentence. Fixing them needs coreference rules or a redacted cloud pass.

See also: [ontology.md](ontology.md).
