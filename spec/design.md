# Brain2 — Design

> **Note (4 Dec 2026):** this spec was written for the Gemini / Firebase AI Logic version of Brain2. The models are now Qwen3.5-4B on the phone's NPU and an optional Fireworks cloud tier with the user's own key; Firebase is gone. The design otherwise holds. See the README's [The models](../README.md#the-models-what-runs-where-and-why) section.

> Spec set: [requirements.md](requirements.md) (what & why) · **design.md** (how) · [agent-v2.md](agent-v2.md) (how, for v2: R32–R37)
> Version 0.8 · 2026-11-22 (context graph §4.4/§7.4/B10 · second brain §7.7/§7.8/B11 · agent §9.4/B12 · A2UI §14.1 and device actions §9.5, B13). Requirement references look like **R7.4** (Requirement 7, criterion 4).

---

## 1. Overview

Brain2 is a single-module Android app (Kotlin, Jetpack Compose) with a local SQLite knowledge graph, an on-device AI pipeline, and a narrow, consent-gated path to cloud Gemini. Three ideas shape the design:

1. **Graph as memory compression.** Nano's ~4,000-token window can't hold months of notes; a hybrid ranker over an evidence-backed graph selects the ~2,000 tokens that matter (R6, R7).
2. **Redaction as the bridge.** Everything that could reach the cloud passes through a deterministic redactor and blocking leak assertions. This makes `PREFER_ON_DEVICE` safe and limits the cloud to redacted text (R9).
3. **Model proposes, code decides.** Actions come from the model as structured proposals; local code validates, previews, executes, audits and undoes (R12, R21).

---

## 2. Architecture

```mermaid
flowchart TB
  subgraph UI[UI · Jetpack Compose]
    Cap[Capture] --- Ask[Ask] --- Ref[Reflect] --- Mem[Memory + Graph] --- Led[Ledger / Audit / Settings]
  end

  subgraph Domain[Domain use cases]
    CapUC[CaptureNote] ; AskUC[AskQuestion] ; RefUC[Reflect] ; DeepUC[DeepLook] ; ActUC[ProposeAndExecuteAction]
  end

  subgraph Pipeline[Processing pipeline]
    Q[(Job queue)] --> FD[ForegroundDrainer<br/>Nano jobs]
    Q --> WM[WorkManager workers<br/>OCR · embed]
    FD --> EX[Extractor] --> VA[Validator] --> ER[EntityResolver]
    TR[Transcriber] ; OCR[OcrEngine]
  end

  subgraph Retrieval
    QP[QueryParser] --> HR[HybridRanker]
    EMB[Embedder] --> VI[VectorIndex]
    VI --> HR ; FTS[FtsSearch] --> HR ; GX[GraphExpander] --> HR
    HR --> TB[TraceBuilder] --> CA[ContextAssembler]
  end

  subgraph Privacy
    RD[Redactor<br/>pseudonymize + PII] --> LA[LeakAssertions] --> LG[Ledger]
    RH[Rehydrator] ; VF[Verifier]
  end

  subgraph Agent
    TP[ToolCallParser] --> TV[ToolValidator] --> PV[Preview] --> EXE[Executor] --> AU[AuditLog/Undo]
  end

  subgraph AI[AiClient · Firebase AI Logic]
    ON[Gemini Nano 4<br/>on-device] ; CL[Cloud Gemini]
  end

  DB[(Room / SQLite<br/>notes · graph · FTS4 · vectors)]
  RC[Remote Config] ; AC[App Check] ; AUTH[Anonymous Auth]

  UI --> Domain
  Domain --> Pipeline & Retrieval & Privacy & Agent
  Pipeline --> AI
  Retrieval --> AI
  Privacy --> AI
  Agent --> AI
  Pipeline & Retrieval & Agent & Privacy --> DB
  AI --- AC
  Domain --- RC
```

**Layering:** UI → use cases → services (pipeline, retrieval, privacy, agent) → `AiClient` and repositories → Room. Only `AiClient` talks to Firebase AI Logic; only `AiClient` can make a cloud call, and it refuses any cloud call that has not passed `LeakAssertions` and been written to the `Ledger` (R9.4, R10.2).

---

## 3. Components

### 3.1 Module map

| Package | Components | Responsibility | Reqs |
|---|---|---|---|
| `capture` | `ComposeScreen`, `VoiceRecorder`, `CameraCapture`, `ShareReceiverActivity` | Create notes; store media | R1, R2, R13 |
| `pipeline` | `JobQueue`, `ForegroundDrainer`, `OcrWorker`, `EmbedWorker`, `Transcriber`, `OcrEngine` | Durable processing | R3 |
| `extract` | `Extractor`, `Validator`, `FeedbackRules`, `EntityResolver`, `CommitmentParser` | Notes → graph | R4, R5, R14, R16 |
| `retrieval` | `QueryParser`, `Embedder`, `VectorIndex`, `FtsSearch`, `GraphExpander`, `HybridRanker`, `TraceBuilder`, `ContextAssembler`, `Verifier` | Search and answer context | R6, R7 |
| `privacy` | `Redactor`, `PiiScanner`, `LeakAssertions`, `Rehydrator`, `Ledger` | Redaction and transparency | R9, R10, R17 |
| `agent` | `ToolRegistry`, `ToolCallParser`, `ToolValidator`, `PreviewRenderer`, `Executor`, `AuditLog` | Actions | R12, R21 |
| `ai` | `AiClient`, `Prompts`, `Schemas`, `ModelManager` | Firebase AI Logic, routing, model lifecycle | R4, R7, R8, R11 |
| `data` | `Brain2Database`, DAOs, repositories | Persistence | all |
| `config` | `PolicyRepository` | Remote Config + defaults | R18 |
| `ui` | screens, view models, `GraphWebView` | Presentation | R10, R15 |
| `demo` | `DemoMemoryLoader` | Load synthetic Maya memory | R24 |

### 3.2 Key interfaces (sketch)

```kotlin
enum class Route { ONLY_ON_DEVICE, PREFER_ON_DEVICE, ONLY_IN_CLOUD }
enum class Source { ON_DEVICE, IN_CLOUD }

data class AiResult<T>(val value: T, val source: Source, val latencyMs: Long)

interface AiClient {
  suspend fun <T> generateObject(route: Route, schema: GenSchema<T>, prompt: Prompt,
                                 image: Bitmap? = null, cloudPayload: CloudPayload? = null): AiResult<T>
  suspend fun generateText(route: Route, prompt: Prompt, cloudPayload: CloudPayload? = null): AiResult<String>
}

/** Created only by Redactor; carries assertion results and ledger id. AiClient rejects cloud-capable routes without it. */
class CloudPayload internal constructor(val text: String, val consent: ConsentLevel,
                                        val assertions: AssertionReport, val ledgerId: Long)

interface Redactor {
  fun redact(text: String, scope: RedactionScope): Redacted            // text + TokenMap
}
interface LeakAssertions { fun check(payload: String, ctx: LeakContext): AssertionReport }
interface Rehydrator { fun apply(text: String, map: TokenMap): String }

interface Embedder { val modelId: String; val dims: Int; suspend fun embed(text: String): FloatArray }
interface VectorIndex { fun topK(q: FloatArray, k: Int, filter: (Long) -> Boolean = { true }): List<Hit> }

interface HybridRanker { suspend fun rank(q: ParsedQuery, qVec: FloatArray?, k: Int): List<RankedResult> }
data class RankedResult(val ref: SourceRef, val score: Double, val trace: RetrievalTrace)

interface Tool { val name: String; val schema: ToolSchema; val isWrite: Boolean
  fun validate(args: JsonObject, db: ReadOnlyDb): ValidationResult
  fun preview(args: JsonObject): String
  suspend fun execute(args: JsonObject, tx: WriteTx): UndoPayload }
```

*(Implementation note: Kotlin `internal` is module-wide, so the constructor is `private` and the only factory is `CloudPayload.seal()`, which itself runs redaction + assertions.)* The `CloudPayload` constructor is internal to `privacy`, so no other package can build a cloud request without redaction, assertions and a ledger entry. **The privacy invariant is enforced by the type system, not by convention.**

---

## 4. Data model

### 4.1 Tables (Room)

```
Note(id PK, created_at, note_date, kind[text|voice|photo|shared], text, title?, source_app?,
     media_path?, status[captured|queued|processing|processed|failed|pending_model], trashed_at?)
NoteFts(text)                                         -- FTS4, content=Note
Chunk(id PK, note_id FK, idx, text, start, end)
Embedding(id PK, owner_kind[chunk|fact|photo], owner_id, model_id, dims, vector BLOB)

Entity(id PK, type, canonical_name, attributes_json, first_seen, last_seen, user_confirmed)
EntityAlias(id PK, entity_id FK, alias, normalized_alias)       -- index(normalized_alias)
MergeDecision(id PK, alias_a, alias_b, decision[same|different], decided_at)

Fact(id PK, type, summary, fact_date?, date_precision[day|week|month], confidence[high|medium|low],
     state[accepted|review|rejected], source[model|rule|user], producer, prompt_version, created_at)
FactEntity(fact_id FK, entity_id FK, role[subject|object|source|about|with])
FactLink(from_fact_id FK, to_fact_id FK, relation[led_to|follows_up|contradicts|about_same])
Evidence(id PK, fact_id FK, note_id FK, start, end, quote, match[exact|tolerant])
FeedbackRule(id PK, fact_type, normalized_pattern, created_at, active)

Action(id PK, text, due_at?, person_entity_id?, status[open|done], source_fact_id?, created_at)
Reminder(id PK, action_id FK, trigger_at, state)
AuditLog(id PK, at, plan_id, tool, args_json, preview, inference_source, undo_json, state[done|undone])

Job(id PK, note_id FK, kind[transcribe|ocr|extract|embed], state[pending|running|done|failed],
    attempts, next_attempt_at, last_error, dedupe_key UNIQUE, updated_at)
LedgerItem(id PK, at, feature, consent_level[structure|one_item], model, payload_text,
           payload_bytes, response_bytes, assertion_report_json, status[sent|blocked|failed])
```

### 4.2 Integrity rules

- Deleting a note cascades to `Chunk`, `Evidence`, `Embedding(owner=chunk)`, `Job`; then a cleanup pass deletes `source=model` facts without evidence and entities without facts (R1.6).
- `source=user` facts are immutable to the pipeline (R16.2).
- Every fact stores `producer` + `prompt_version`; every embedding stores `model_id` (R4.6, R6.7).

### 4.3 Graph queries

Two-hop expansion from seed entities (recursive CTE):

```sql
WITH RECURSIVE hop(entity_id, depth) AS (
  SELECT id, 0 FROM Entity WHERE id IN (:seeds)
  UNION
  SELECT fe2.entity_id, hop.depth + 1
  FROM hop JOIN FactEntity fe1 ON fe1.entity_id = hop.entity_id
           JOIN Fact f ON f.id = fe1.fact_id AND f.state = 'accepted'
           JOIN FactEntity fe2 ON fe2.fact_id = f.id
  WHERE hop.depth < 2
)
SELECT DISTINCT f.id, MIN(hop.depth) AS depth
FROM hop JOIN FactEntity fe ON fe.entity_id = hop.entity_id
         JOIN Fact f ON f.id = fe.fact_id AND f.state = 'accepted'
GROUP BY f.id;
```

### 4.4 Context graph (R25, R26)

Brain2's graph is a **context graph**, not a co-mention index: it models *who is who*, *what is true now versus what changed*, and *what led to what*, and every model call reads its context from a subgraph of it.

**Model**

```
Nodes:  Person · Organization · Place · Project · HealthItem ·
        Topic · Thing  (one table per ontology class)             — who/what
        Fact   (Event, Decision, Commitment, Instruction,
                Feeling, Observation, Purchase)                   — what happened / was decided
Edges:  FactEntity      fact ── involves(role) ──> entity          — participation (existing)
        Relation        entity ── PREDICATE ──> entity             — typed relationship, one rel table per predicate
        FactLink        fact ── because | led_to | fulfils |
                                 supersedes | contradicts ──> fact — decision traces + change (NEW use)
        Evidence        node/edge ── proven_by ──> note span       — provenance (existing, extended to edges)
Time:   every Fact and Relation has valid_from / valid_to (null = true now)
```

> **Update, 2026-11-28:** LadybugDB has been removed. The context graph is read straight from Room, and long-term memory lives in relate-memory on an embedded Relate file. The text below records the earlier design.
>
> **v2 (2026-11-29):** the context graph becomes a layer on top of agent memory in the same relate-memory graph: documents with chunks, typed records with fields from the ontology, and decision traces. See [agent-v2.md](agent-v2.md) §3.2 and §3.5.

**Engine: LadybugDB** (the maintained successor of Kùzu; MIT; embedded, in-process, Cypher) compiled for Android arm64 with the NDK (`scripts/build-ladybug-android.sh`, JNI via its Java API without Arrow). The graph lives in its own database directory in app-private storage. **Room keeps app records** (notes, jobs, ledger, to-dos, audit log) and the FTS/vector search indexes; **LadybugDB owns the context graph**. Extraction writes to both in one pipeline step; graph questions (paths, subgraphs, current state, decision chains) are Cypher queries.

**Ontology (Brain2 Life Ontology v1).** `graph/Ontology.kt` is the single source of truth for classes, relationships, domain/range, symmetry, inverses, cardinality (functional predicates), family qualifiers, evidence wording, fact roles and LINK kinds, mapped to schema.org / FOAF / PROV-O / OWL-Time. The graph schema, Validator, RelationRules, graph queries and B10 matching are generated from or read from it; a unit test keeps the extraction prompt in step. Full description: [`docs/ontology.md`](../docs/ontology.md). Changing the ontology bumps `Ontology.VERSION`, which rebuilds the graph from Room (≈ 2 s, lossless).

**Graph schema (Cypher DDL, generated by `Ontology.ddl()`)**

```cypher
CREATE NODE TABLE Person(id INT64 PRIMARY KEY, name STRING, aliases STRING, relationship STRING,
                         first_seen DATE, last_seen DATE, self BOOLEAN);   -- same for Organization, Place, Project, HealthItem, Topic, Thing
CREATE NODE TABLE Fact(id INT64 PRIMARY KEY, type STRING, summary STRING, quote STRING, note_id INT64,
                       valid_from DATE, valid_to DATE, due STRING, reason STRING, state STRING, confidence STRING, source STRING, inference_source STRING);
CREATE NODE TABLE Note(id INT64 PRIMARY KEY, date DATE, kind STRING);
-- one REL table per predicate; FROM/TO pairs = domain × range, so the database refuses edges the ontology forbids
CREATE REL TABLE FAMILY_OF(FROM Person TO Person, qualifier STRING, valid_from DATE, valid_to DATE,
                           quote STRING, note_id INT64, confidence STRING, source STRING);
CREATE REL TABLE WORKS_AT(FROM Person TO Organization, FROM Person TO Project, FROM Person TO Thing, FROM Person TO Place, …);
-- … PARTNER_OF, EX_PARTNER_OF, FRIEND_OF, COLLEAGUE_OF, MANAGES, CLIENT_OF, LIVES_IN, OWNS, LOCATED_IN, PART_OF
CREATE REL TABLE INVOLVES(FROM Fact TO Person, FROM Fact TO Organization, …, role STRING);   -- about | at | for
CREATE REL TABLE LINK(FROM Fact TO Fact, kind STRING, quote STRING, source STRING, confidence STRING);  -- because|led_to|fulfils|supersedes|contradicts
CREATE REL TABLE IN_NOTE(FROM Fact TO Note);
// Context-graph agent (R29, not built yet): decisions, actions, precedents and living summaries are graph nodes too
CREATE NODE TABLE AgentDecision(id INT64 PRIMARY KEY, at TIMESTAMP, trigger STRING, rationale STRING, tool STRING,
                                tier STRING, args STRING, response STRING, outcome STRING, prompt_version STRING);
CREATE NODE TABLE Card(entity_id INT64 PRIMARY KEY, text STRING, refreshed_at TIMESTAMP, subgraph_hash STRING);
CREATE REL TABLE BECAUSE(FROM AgentDecision TO Fact);            // facts the decision relied on (cited)
CREATE REL TABLE ABOUT(FROM AgentDecision TO Person, …);
CREATE REL TABLE ACTED_ON(FROM AgentDecision TO Fact, effect STRING);  // e.g. fulfils, created, superseded
CREATE REL TABLE PRECEDENT(FROM AgentDecision TO AgentDecision);  // which past decisions informed this one
CREATE REL TABLE SUMMARISES(FROM Card TO Fact);                  // every card sentence's sources
```

**Example queries**

```cypher
// Daniel's sister's phone number: who is family_of Daniel with qualifier sister, and what do facts about her say?
MATCH (d:Person {name:'Daniel'})<-[r:FAMILY_OF]-(s:Person) WHERE r.qualifier = 'sister' AND r.valid_to IS NULL
MATCH (f:Fact)-[:INVOLVES]->(s) RETURN s.name, f.summary, f.quote;
// How is Tom connected to Rosa? (shortest path over relationships and shared facts, ≤ 4 hops)
MATCH p = (a:Person {name:'Tom'})-[:FAMILY_OF|FRIEND_OF|COLLEAGUE_OF|MANAGES|INVOLVES* SHORTEST 1..10]-(b:Person {name:'Rosa'}) RETURN p;
// What is true now about the flat, and what did it replace?
MATCH (f:Fact)-[:INVOLVES]->(:Place {name:'Kemp Town flat'}) WHERE f.valid_to IS NULL
OPTIONAL MATCH (f)-[:LINK {kind:'supersedes'}]->(old:Fact) RETURN f, old;
// Why did I decline Leeds?
MATCH (d:Fact {type:'Decision'})-[:INVOLVES]->(:Place {name:'Leeds'}) MATCH (d)-[:LINK {kind:'because'}]->(r:Fact) RETURN d, r;
```

**Relationship vocabulary (closed, R25.1)** — defined in `Ontology.kt` (domain → range, symmetric, functional, synonyms, inverse synonyms, evidence cue). Summary: `family_of` (qualified), `partner_of`, `ex_partner_of`, `friend_of`, `colleague_of` (symmetric), `manages` (inverse `reports_to`), `works_at`, `client_of`, `lives_in`, `owns`, `located_in`, `part_of`. Table with standards mapping: [`docs/ontology.md`](../docs/ontology.md). Model edges must pass grounding, evidence wording, domain/range and first-person checks; deterministic rules add high-precision edges (`source = rule`). Pipeline: [`docs/extraction-pipeline.md`](../docs/extraction-pipeline.md).

**Extraction (extract.v4).** The `Extraction` schema gains `relations: [{subject, predicate, qualifier?, object, quote}]` and per-fact `updates?` (free text naming the earlier decision/state this note changes, e.g. "the Kemp Town flat decision"). One on-device call per chunk, as today (Nano's burst rate limit makes a second call per note expensive). The Validator grounds relation quotes exactly like fact quotes; subject/object go through the EntityResolver; the predicate must be in the vocabulary.

**Supersession (R25.3–25.4)** — deterministic first, model only to confirm:
1. Candidates: earlier *accepted* facts of the same type (Decision, Commitment, Observation-of-state) sharing a subject entity, whose summaries are similar (cosine ≥ 0.75 on fact vectors **or** keyword overlap ≥ 0.5), or the earlier fact named by `updates`.
2. Cue rule: the new quote contains a change cue ("changed my mind", "after all", "instead", "no longer", "actually", "decided to … after all", "cancelled", "moved to") → supersede directly.
3. Otherwise ask Nano a yes/no `supersedes.v1` question on the two **summaries only** (≤ 150 tokens, `ONLY_ON_DEVICE`, batched per note).
4. Write: old.valid_to = new.valid_from, old.superseded_by = new.id, FactLink(new, supersedes, old). Relations supersede by (subject, predicate) for single-valued predicates (`lives_in`, `works_at`, `manages`).

**Decision traces (R25.5–25.6).** Within a note: a fact's `reason` text is grounded to another fact of the same note (Observation/Feeling) → `because`; "so / which meant / as a result" cues → `led_to`. Across notes: an Event that matches an open Commitment (same person + overlapping keywords/amount, e.g. "paid Priya back £40" ↔ "pay Priya back £40") → `fulfils`, and the linked to-do is closed (audit-logged, undoable).

**Queries.** `currentRelations(entity)`, `relationHistory(entity)`, `pathBetween(a, b, maxHops=3)` (BFS over Relation ∪ FactEntity, preferring Relation edges), `decisionChain(fact)` (follow because/led_to/supersedes both ways, depth ≤ 3) — recursive CTEs, all on-device.

**Why LadybugDB, and why not the others (v0.5 decision, 2026-11-22).** FalkorDB Lite is a Python/Node wrapper that starts a `redis-server` + FalkorDB module subprocess (SSPL) — no Android/JVM build. CozoDB has an Android build but is unmaintained since 2024. LadybugDB is embedded and in-process (the "SQLite of graphs" in the literal sense), actively maintained, Cypher, MIT; it has no Android release, so Brain2 builds it from source with a two-line patch (drop OpenSSL, used only for downloading extensions over HTTPS — Brain2 never loads extensions from the network). The graph sits behind a `ContextGraph` interface (`subgraph()`, `path()`, `currentState()`, `chain()`).

---

## 5. Processing pipeline and background execution

> **v2 naming:** the `Job` table and `JobQueue` below process notes. The v2 agent jobs are a separate `AgentJob` table ([agent-v2.md](agent-v2.md) §3.3), and the refactor renames `JobQueue` to `ProcessingQueue` (§8 there).

### 5.1 Note state machine

```
captured → queued → processing → processed
                         ↘ failed (retry) 
captured → pending_model (no on-device model; R19)
```

Jobs per kind of note:

| Note kind | Jobs (in order) |
|---|---|
| text / shared | extract → embed |
| voice | transcribe → extract → embed |
| photo | ocr → extract(receipt/doc schema, with bitmap) → embed |

### 5.2 Where each job runs (R3.3–R3.5)

| Job | Engine | Runs in | Why |
|---|---|---|---|
| transcribe | ML Kit GenAI Speech Recognition (AICore-backed) or platform `SpeechRecognizer` | Foreground | AICore features are foreground-only; live dictation needs the UI anyway |
| extract | Gemini Nano via Firebase AI Logic | **Foreground only** (`ForegroundDrainer`) | `BACKGROUND_USE_BLOCKED` otherwise, including foreground services |
| ocr | ML Kit Text Recognition v2 (in-process) | WorkManager | No AICore restriction |
| embed | EmbeddingGemma via MediaPipe (in-process) | WorkManager | No AICore restriction |

### 5.3 ForegroundDrainer

- Observes `ProcessLifecycleOwner` state; runs while `STARTED`, cancels cooperatively on `STOPPED` (job returns to `pending`).
- Processes one Nano job at a time (on-device model is a shared, quota-limited resource).
- **Measured Day 3:** on the reference device `ErrorCode 9` behaves as a *burst rate limit* (runs of successes, then a run of refusals, then success again) while the app is foreground. Policy: per-job backoff 2 s, 4 s, 8 s … capped at 60 s; after **3 consecutive BUSY** across jobs, pause all Nano jobs 2 → 4 → 8 → 15 min (reset on success) with an "On-device AI is resting" banner. Chunk embeddings do not depend on Nano and run at capture, so new notes are searchable by meaning even while Nano rests.
- Backoff on `BUSY`: 2 s, 4 s, 8 s … capped at 60 s. On `PER_APP_BATTERY_USE_QUOTA_EXCEEDED`: pause Nano jobs for 15 minutes and show a banner. Non-transient errors: `failed` with retry button.
- Emits `Flow<DrainerStatus>` for the "Organizing your notes… n left" indicator (R3.7).

### 5.4 Deduplication and resume

`dedupe_key = "$kind:$noteId:${sha256(noteText)}:$promptVersion"` (UNIQUE). On launch, jobs in `running` are reset to `pending` (process death recovery, R3.2). Extraction writes are transactional per note: delete previous model facts for that note's evidence → insert new ones, so retries never duplicate.

---

## 6. AI design

### 6.1 Routing table (R4, R7, R8, R12, R13, R17)

| Task | Input | Route | Output |
|---|---|---|---|
| Extract facts | raw note chunk | `ONLY_ON_DEVICE` | `Extraction` JSON |
| Structure receipt/document | OCR text + bitmap | `ONLY_ON_DEVICE` | `ReceiptFields` / `DocFields` JSON + caption |
| Parse question | raw question | `ONLY_ON_DEVICE` | `ParsedQuery` JSON |
| Propose single action | raw request + small context | `ONLY_ON_DEVICE` | `ToolCall` JSON |
| Answer question | **redacted** numbered context | `PREFER_ON_DEVICE` | text with `[n]` citations |
| Reflect | **redacted** graph outline | `ONLY_IN_CLOUD` | `Reflection` JSON (claims + fact refs) |
| Deep look | **redacted** item text | `ONLY_IN_CLOUD` | text |
| Multi-step agent (P2) | **redacted** context + tools | `ONLY_IN_CLOUD` | function calls |
| No-Nano extraction (R19) | **redacted** note, previewed | `ONLY_IN_CLOUD` | `Extraction` JSON |

Rule: **raw → on-device only; anything cloud-capable → redacted first.**

### 6.2 Firebase AI Logic configuration

```kotlin
@OptIn(PublicPreviewAPI::class)
fun model(route: Route, policy: Policy) = Firebase.ai(backend = GenerativeBackend.googleAI())
  .generativeModel(
    modelName = policy.cloudModelName,                       // Remote Config
    onDeviceConfig = OnDeviceConfig(
      mode = when (route) {
        Route.ONLY_ON_DEVICE   -> InferenceMode.ONLY_ON_DEVICE
        Route.PREFER_ON_DEVICE -> InferenceMode.PREFER_ON_DEVICE
        Route.ONLY_IN_CLOUD    -> InferenceMode.ONLY_IN_CLOUD
      },
      modelOption = policy.onDeviceModelOption               // PREVIEW_FAST | PREVIEW | STABLE
    ))
// response.inferenceSource → Source.ON_DEVICE / IN_CLOUD (shown as badge, R10.1)
```

Structured output uses `@Generable` data classes with `generateObject(...)` (manual JSON schemas are not allowed in hybrid modes).

### 6.3 Token budgets (on-device, ~4,000 tokens per request)

Estimate tokens as `chars / 4` (calibrate on Day 1).

| Call | System + instructions | Input | Output cap |
|---|---|---|---|
| Extract | ≤ 500 | chunk ≤ 2,500 | ≤ 600 (JSON; split call if more) |
| Parse | ≤ 300 | question ≤ 200 | ≤ 150 |
| Answer | ≤ 400 | context ≤ 2,500 (Remote Config) | ≤ 300 |
| Action | ≤ 500 | request + context ≤ 1,000 | ≤ 200 |
| Receipt | ≤ 400 | OCR text ≤ 1,500 + image | ≤ 300; line items in a second call |

> The Android docs discourage on-device output beyond ~256 tokens; extraction is the exception and is verified on Day 1. If unstable, split into an entities call and a facts call.

### 6.4 Schemas

```kotlin
@Generable data class Extraction(val entities: List<XEntity>, val facts: List<XFact>)
@Generable data class XEntity(val name: String, val type: String, val relationship: String?)
@Generable data class XFact(
  val type: String, val summary: String, val entities: List<String>, val quote: String,
  val date: String?, val due: String?, val reason: String?, val confidence: String)

@Generable data class ParsedQuery(val entities: List<String>, val timeStart: String?, val timeEnd: String?,
  val intent: String,          // recall_fact|recall_decision|people|commitments|money|period_summary|action
  val keywords: List<String>)

@Generable data class ToolCall(val tool: String, val argsJson: String, val confidence: String,
  val clarification: String?)

@Generable data class ReceiptFields(val merchant: String?, val date: String?, val total: String?,
  val currency: String?, val category: String?, val caption: String)

@Generable data class Reflection(val claims: List<Claim>)
@Generable data class Claim(val text: String, val factRefs: List<String>)
```

### 6.5 Prompt design rules

- Versioned in `ai/Prompts.kt` (`extract.v1`, `parse.v1`, `answer.v1`, `action.v1`, `receipt.v1`, `reflect.v1`, `deeplook.v1`); active version from Remote Config. *(2026-11-29: each feature now keeps its prompts, with their versions, in its own `*Model.kt`, e.g. `retrieval/AskModel.kt`; see [agent-v2.md](agent-v2.md) §8.)*
- Extraction prompt includes the note date (for relative dates), the fact taxonomy with one example each, and "quote must be copied exactly; if unsure, omit the fact".
- Answer prompt: "Use only the numbered sources. Cite every claim as [n]. If the sources do not answer the question, reply exactly: NOT_FOUND." `NOT_FOUND` maps to the refusal UI (R7.4).
- Reflect prompt: "Reason about patterns across weeks. Refer to people and things only by their tokens. Cite fact ids for every claim."

---

## 7. Retrieval and ranking

### 7.1 Candidate generation

| Signal | Source | Candidates |
|---|---|---|
| Vector | cosine(q, chunk/fact/photo vectors), brute force over in-memory `FloatArray` | top 50 |
| Lexical | FTS4 `MATCH` on keywords + exact phrase bonus | top 50 |
| Graph | facts linked to query entities, two-hop CTE (§4.3) | all, depth-tagged |
| Time | filter if `ParsedQuery` has a range; otherwise recency decay | — |

### 7.2 Fusion

Reciprocal Rank Fusion over signals, then recency:

```
score(d) = Σ_s  w_s / (k + rank_s(d))        k = 60
graph rank: depth-0 facts ranked by date desc; depth-1 weight ×1.0, depth-2 weight ×0.5
final(d) = score(d) × recency(d)              recency = exp(-Δdays / τ), τ = 120 (off when time-filtered)
default weights: w_vector 1.0, w_lexical 1.0, w_graph 1.2   (Remote Config `ranker_weights`)
```

Facts in `review` or `rejected` state, notes in Trash, and facts matching active feedback rules are excluded.

### 7.3 Retrieval trace (R6.4)

```kotlin
data class RetrievalTrace(
  val signals: Map<String, Int>,          // "vector" → rank 3, "lexical" → rank 1, "graph" → depth 1
  val entityPath: List<String>,           // ["Daniel", "Priya", "Event: met at café (Oct 12)"]
  val evidence: Evidence, val noteDate: LocalDate, val confidence: String)
```

### 7.4 Context assembly — the context packet (R7.2, R26)

Retrieval (§7.1–7.2) finds the *seed* nodes; the answer context is then built from the **subgraph** around them, not from a flat snippet list:

```
WHO        [PERSON_2] — sister of [PERSON_1]; lives in [PLACE_1] (since Oct)        ← entity cards: current relations
NOW        (2026-10-27, Decision, current) Took the [PLACE_1] flat with [PERSON_3] [4]
CHANGED    (2026-10-14, Decision, superseded 27 Oct) Declined the flat — too expensive [5]
WHY        [4] because: rent split makes it affordable [6]                          ← decision chain
SOURCES    [4] "Priya and I are going to take it together — £575 each"              ← numbered quotes
           [5] … [6] …
```

Budget split (of the policy context budget): entity cards ≤ 20%, current facts + changes + chains ≤ 50%, numbered quotes ≥ 30%. Current facts come before superseded ones; at most 2 raw chunks per note; "Who is X?" puts X's entity card and introduction first. The whole packet is redacted (§8) and leak-checked before the `PREFER_ON_DEVICE` answer call; citations still refer to the numbered quotes, so the verifier (§7.6) is unchanged. The prompt (answer.v3) tells the model to prefer NOW over CHANGED and to explain changes.

**Implemented (task 42):** relationship edges become numbered sources whose text is a plain sentence plus the exact quote that states the edge (`[1] (2026-10-15, relationship) Rosa is Daniel's sister — "His sister is called Rosa."`), so the citation check and verifier need no change. Connection questions are answered deterministically from the cited path, with no model call: on device, "How is Tom connected to Rosa?" → "Tom is connected to Rosa in 4 steps: you and Tom are colleagues [1]; you and Priya are friends [3]; Daniel and Priya are friends [4]; Rosa is Daniel's sister [2]." The user's own node is excluded from redaction (it identifies no one), so the model reads "You" as the user.

### 7.5 Vector index

All vectors (256-dim, L2-normalized) are loaded into one contiguous `FloatArray` at start-up; search is a dot-product loop (exact, 100% recall). At ≤ 10k items this is estimated at single-digit milliseconds on the reference device (benchmarked in B8). An HNSW store (ObjectBox) can be swapped behind `VectorIndex` if ever needed.


### 7.6 Answer verifier (R7.3, R9.7)

After rehydration, every sentence's numbers, amounts, dates and times must appear in the sources that sentence cites (`retrieval/Verifier.kt`); leftover privacy tokens mean rehydration failed. Unverified values are shown inline ("Couldn't verify £45 against the cited notes"). Answers with no valid citation become refusals.
### 7.7 Resurfacing: daily brief and nudges (R27)

Deterministic candidate queries over the context graph (Cypher on LadybugDB; dates resolved in device time):

| Candidate | Query sketch | Reason line |
|---|---|---|
| Due / overdue promise | `MATCH (c:Fact {type:'Commitment'}) WHERE c.valid_to IS NULL AND c.due <= $today+3 AND NOT (c)<-[:LINK {kind:'fulfils'}]-()` | "You said you'd call Daniel by Thursday [n]" |
| Open promise to a person | commitments `INVOLVES` a person, unfulfilled | "You still owe Priya the book [n]" |
| Quiet relationship | person with ≥ 3 mentions whose last mention exceeds 1.5 × their median gap | "You haven't mentioned Mum in 3 weeks (usually weekly)" |
| Recent change | `LINK {kind:'supersedes'}` created in the last 7 days | "Kemp Town flat: changed from declined → taking it [n]" |
| Reminder today | Room `Reminder` firing today | "Reminder: call Daniel at 18:00" |

Ranking: overdue > due today > due ≤ 3 days > changes > quiet relationships; ties by recency. Top 5. Template text is always available; when the app is in the foreground, Nano may rephrase the list (`brief.v1`, ≤ 120 words, citations preserved). A daily WorkManager job computes candidates (no model call — AICore is foreground-only) and, if enabled, posts one local notification with a name + short phrase. Dismiss / snooze / done are stored (`BriefItemState(key, state, until)`), keyed by the source fact id + its validity so a changed item resurfaces.

### 7.8 "Prepare me for…" briefs (R28)

`PrepBrief(subject)`: resolve the subject to an entity (or an appointment fact) → subgraph: current relations, last 3 interactions (Events involving the entity), open commitments both directions, decisions/changes involving it in the last 90 days, related people (1 hop) → context packet (§7.4) → `prep.v1` on-device prompt: "Write a brief of at most 150 words in second person; one line per item; cite every line [n]; quote the user's own words for health items; no advice." → verifier (§7.6) → screen with citations, "Open on graph", and "Add to-do" on open promises. Entry points: Ask ("Prepare me for…" pattern), entity page button, daily brief item for upcoming promises/reminders naming a person.

---

## 8. Privacy design

### 8.1 Redactor

1. Build the token map from the graph for the entities present in the scope: `[PERSON_n]`, `[PROJECT_n]`, `[ORG_n]`, `[PLACE_n]`, `[HEALTH_n]`, `[RESOURCE_n]`, stable within a request.
2. Replace every alias of each entity, longest first, case-insensitive, on word boundaries.
3. Keep relationship labels by default ("`[PERSON_1]` (best friend)") — Remote Config `reflect_include_relationship_labels`.
4. PII scrub (regex): emails, phone numbers, URLs, street-address patterns, ID-like digit runs (≥ 6 digits), card-like numbers; money amounts optional; exact dates → ISO week for Reflect (`reflect_date_precision`).
5. Unknown capitalized names not in the graph (e.g., a nickname) are flagged in the preview as "possible name — tap to redact" (Deep look).

### 8.2 Leak assertions (R9.4)

| # | Assertion | Reflect | Deep look | Answer (cloud fallback) |
|---|---|---|---|---|
| A1 | No entity alias (≥ 3 chars) appears in payload | ✓ | ✓ | ✓ |
| A2 | No evidence quote and no 8+-word span from any note in scope appears | ✓ | — (content intentionally sent, redacted) | — (quotes are part of answer context, redacted) |
| A3 | No PII-regex match | ✓ | ✓ | ✓ |
| A4 | Payload ≤ size cap | ✓ | ✓ | ✓ |

The answer route is `PREFER_ON_DEVICE`; because a fallback could reach the cloud, its context is always redacted and A1/A3/A4 always run (R9.5). A failure blocks the call, writes a `blocked` ledger item, and shows the reason (R8.8).

### 8.3 Ledger

`AiClient` writes the `LedgerItem` **before** any request whose route can reach the cloud. For `PREFER_ON_DEVICE` calls the item is written as `pending` and finalized after the response with the actual `inferenceSource` (on-device calls are counted but their payload is discarded from the ledger because nothing left the phone). "Unredacted characters sent" = sum of characters flagged by A1/A2/A3 on sent payloads — always 0 unless a bug bypassed blocking, which is exactly what the counter would expose (R10.3).

### 8.4 Threat model

| Threat | Mitigation |
|---|---|
| Cloud provider reads the diary | Only redacted text is sent; raw tasks are `ONLY_ON_DEVICE` |
| Silent cloud fallback of raw data | Raw tasks never use `PREFER_*`; `CloudPayload` type required for cloud-capable routes |
| Developer bug | Blocking assertions; debug-build interceptor logs every outbound model request |
| Unwanted agent action | Allowlist, validation, preview, confirm, audit, undo |
| Quota abuse | App Check |
| Unlocked phone in someone else's hands | Out of scope (OS lock); P2 SQLCipher |

**Claim we make:** only redacted text ever leaves the phone — never your name, never your words — and only after you see it. **Claim we don't make:** anonymity of topic; the cloud can learn that *someone* felt drained by a freelance client.

---

## 9. Agent design (R12, R21)

### 9.1 Tools

| Tool | Args | Write | Undo payload |
|---|---|---|---|
| `create_note` | text | ✓ | created note id |
| `append_to_note` | note_id, text | ✓ | previous text |
| `rename_note` | note_id, title | ✓ | previous title |
| `trash_note` | note_id | ✓ | note id |
| `restore_note` | note_id | ✓ | note id |
| `add_action` | text, due_at?, person? | ✓ | action id |
| `complete_action` | action_id | ✓ | previous status |
| `set_due_date` | action_id, due_at | ✓ | previous due |
| `list_actions` | status?, range? | — | — |
| `search` | query | — | — |
| `read_note` | note_id | — | — |

### 9.2 Flow

```
request → QueryParser (intent=action?) → AiClient ONLY_ON_DEVICE → ToolCall JSON
  → ToolValidator: name ∈ allowlist; args schema; dates resolved locally (device tz) and future;
                   targets exist, not trashed; ambiguity → clarification
  → PreviewRenderer → user Confirm
  → Executor (Room transaction) → AuditLog(plan_id, undo_json) → Reminder scheduling
  → "Undo" snackbar + Audit screen
```

Commitments with explicit due expressions found during extraction are turned into suggestions by `CommitmentParser` (deterministic date parsing; no model call) (R12.7).

### 9.4 Context-graph agent (R29)

> **v2 (2026-11-29):** not built as written. It is replaced by durable jobs woken by Android events, autonomy levels set in code, and decision traces, with the agents on Google ADK. See [agent-v2.md](agent-v2.md) §3.1–§3.5.

```
          ┌──────────── observe (deterministic, any time) ─────────────┐
 triggers │ note processed · commitment due/overdue · supersession ·    │
          │ quiet relationship · reminder/appointment soon · review ·   │
          │ first open of the day                                       │
          └───────────────┬─────────────────────────────────────────────┘
                          ▼
   decide (foreground, ONLY_ON_DEVICE, agent.v1)
     input: context packet (§7.4) for the trigger's subgraph
            + top-3 precedents: AgentDecisions on the same entities/tool, with the user's response
     output (@Generable): [{tool, args, rationale, cites:[fact ids], tier?}]  — ≤ 3 per trigger
                          ▼
   validate (code): tool ∈ allowlist · tier from the tool table (model cannot raise autonomy) ·
                    cites ⊆ packet node ids (else drop) · not a repeat of a rejected decision on unchanged facts ·
                    dates via DateResolver · targets exist
                          ▼
   act:  T0 → execute now (transaction), audit + undo payload
         T1 → queue as a proposal: preview card in the daily brief / Ask / entity page → confirm → execute
         T2 → draft only (never sent)
                          ▼
   record: AgentDecision node + BECAUSE / ABOUT / ACTED_ON / PRECEDENT edges; user response and outcome updated later
```

| Tool | Tier | Effect |
|---|---|---|
| `link_fulfils(event, commitment)` | T0 | `LINK fulfils`; close the commitment (and its to-do) |
| `link_because / link_led_to` | T0 | decision-trace edge with cited quote |
| `refresh_card(entity)` | T0 | re-generate the entity card from its subgraph (cited sentences) |
| `suggest_merge(a, b)` | T0 | creates a review item only |
| `add_action`, `set_due_date`, `complete_action`, `create_note`, `append_to_note` | T1 | existing agent tools (§9.1), now proposed by the agent too |
| `prepare_brief(subject)` | T1 | prep brief shown as a card |
| `draft_message(person, intent)` | T2 | a draft the user can copy; Brain2 never sends |

**Precedent retrieval:** `MATCH (d:AgentDecision)-[:ABOUT]->(e:Entity) WHERE e.id IN $entities AND d.tool = $tool RETURN d ORDER BY d.at DESC LIMIT 3`. Rejections with unchanged cited facts block the same proposal (R29.5). **Background:** the daily WorkManager job runs observation + T0 rules that need no model (e.g. `fulfils` by exact amount + person match); model decisions wait for foreground (R29.8). **Explainability:** every brief item, card sentence and proposal has **Why?** → the AgentDecision with its cited facts and precedents, highlighted on the graph.

### 9.5 Device actions (R31)

| Tool | Android mechanism | Tier | Permission | Undo |
|---|---|---|---|---|
| `add_reminder` | existing Reminder + WorkManager notification | T1 | POST_NOTIFICATIONS | delete |
| `set_alarm` / `set_timer` | `AlarmClock.ACTION_SET_ALARM` / `ACTION_SET_TIMER` (`EXTRA_SKIP_UI`) | T1 | `SET_ALARM` (normal) | `ACTION_DISMISS_ALARM` where supported; else shown in activity log |
| `add_calendar_event` | `CalendarContract.Events` insert into the user's primary calendar | T1 | `WRITE_CALENDAR` (on first use) | delete event by id |
| `calendar_invite` | `Intent.ACTION_INSERT` on `Events.CONTENT_URI` with title/time/location/`EXTRA_EMAIL` attendees — opens the calendar app; the user sends | T2 | none | n/a (user-owned) |
| `call` | `Intent.ACTION_DIAL` with the number (never `ACTION_CALL`) | T2 | `READ_CONTACTS` to resolve the person (optional) | n/a |
| `draft_message` | `ACTION_SENDTO` `smsto:` / `mailto:` with drafted body | T2 | optional `READ_CONTACTS` | n/a |
| `directions` | `geo:`/Maps intent with the place name | T1 | none | n/a |

Arguments come only from the validator: dates via `DateResolver` (device time zone), people via the context graph (+ optional on-device contact match by name), places from graph entities. The preview shows exactly what will be written. Fallback without a permission: open the system app prefilled (T2-style). Every execution writes an `AgentDecision` with `ACTED_ON` to the source fact and stores the provider row id for undo.

### 9.3 Cloud path (P2)

Tool declarations sent to Gemini function calling; context redacted; note/action ids replaced by tokens (`[NOTE_3]`); each returned call is rehydrated → validated → added to a plan; the full plan is previewed; execution and rollback reuse the same executor and audit log.

---

## 10. Key sequences

### 10.1 Capture → graph

```mermaid
sequenceDiagram
  participant U as User
  participant C as Capture
  participant Q as JobQueue
  participant D as ForegroundDrainer
  participant AI as AiClient (Nano)
  participant V as Validator/Resolver
  participant W as EmbedWorker
  participant DB as Room
  U->>C: speak note
  C->>DB: save Note(audio, status=captured)
  C->>Q: enqueue transcribe, extract, embed
  D->>DB: transcript (on-device STT)
  D->>AI: extract(chunk) ONLY_ON_DEVICE
  AI-->>D: Extraction JSON (ON_DEVICE)
  D->>V: validate quotes, cap confidence, resolve entities
  V->>DB: Entity/Fact/Evidence (+ review cards)
  W->>DB: embeddings (background OK)
  D-->>U: facts with green On-device badges
```

### 10.2 Ask

```mermaid
sequenceDiagram
  participant U as User
  participant A as AskUseCase
  participant AI as AiClient
  participant R as HybridRanker
  participant P as Redactor/Assertions/Ledger
  U->>A: "Who is Daniel?"
  A->>AI: parse ONLY_ON_DEVICE
  A->>R: rank(parsed, qVec)
  R-->>A: results + traces
  A->>P: redact numbered context → CloudPayload (pending ledger)
  A->>AI: answer PREFER_ON_DEVICE
  AI-->>A: text [n] + inferenceSource
  A->>A: rehydrate → verify citations
  A-->>U: answer, badge, tappable traces
```

### 10.3 Reflect

```mermaid
sequenceDiagram
  participant U as User
  participant RF as ReflectUseCase
  participant P as Redactor/Assertions
  participant L as Ledger
  participant AI as AiClient (cloud)
  U->>RF: "What's been draining me lately?" + window
  RF->>RF: slice accepted facts by entity × ISO week, aggregates
  RF->>P: redact + A1–A4
  P-->>U: consent preview (exact payload, summary, category toggles)
  U->>RF: Send
  RF->>L: ledger item (structure)
  RF->>AI: ONLY_IN_CLOUD
  AI-->>RF: Reflection{claims, factRefs}
  RF-->>U: claims with real names, linked to facts → notes, badge Cloud · redacted
```

---

## 11. Firebase configuration

| Product | Use | Notes |
|---|---|---|
| Firebase AI Logic | All generation (hybrid) | Gemini Developer API (free tier); `firebase-ai` + `firebase-ai-ondevice` (pinned, not in BoM) |
| App Check | Protect cloud endpoint | Debug provider + registered debug token (accepted by the hackathon); Play Integrity if time permits |
| Remote Config | Policy | Keys below; bundled defaults |
| Anonymous Auth | Install identity for abuse control and RC targeting | No email or profile |
| Firestore | **Not used for personal data** | Optional P2 content-free counters; otherwise unused and stated in README |

Remote Config keys:

| Key | Default |
|---|---|
| `cloud_model_name` | current Gemini Flash model |
| `ondevice_model_option` | `PREVIEW_FAST` |
| `prompt_version_{extract,parse,answer,action,receipt,reflect,deeplook}` | `v1` |
| `reflect_enabled` / `deeplook_enabled` / `cloud_agent_enabled` | `true` / `true` / `false` |
| `reflect_date_precision` | `week` |
| `reflect_include_relationship_labels` | `true` |
| `suggest_reflect_weeks` / `suggest_reflect_facts` | `8` / `40` |
| `ask_context_token_budget` | `2500` |
| `ranker_weights` | `{"vector":1.0,"lexical":1.0,"graph":1.2,"tau_days":120}` |

---

## 12. Benchmarks and testing strategy

### 12.1 Golden benchmark dataset (`testdata/maya/`)

| File | Contents |
|---|---|
| `notes.jsonl` | 40 synthetic notes over ~6 months: id, date, kind (text / voice transcript / photo OCR), text; ≤ 1/6 health |
| `photos/` | 5 synthetic receipt/document images + `photos.jsonl` expected fields |
| `facts_expected.jsonl` | Key facts per note (type, entities, quote) for precision/recall |
| `questions.jsonl` | 25 questions: expected source note ids, expected answer key points, 5 marked unanswerable |
| `actions.jsonl` | 10 requests with expected tool + args |
| `redaction.jsonl` | 5 notes with expected token maps and planted PII (emails, phones, nicknames) |
| `relations_expected.jsonl` | Golden typed relationships (subject, predicate, qualifier, object, note id) for B10.1 |
| `graph_questions.jsonl` | Questions tagged `current_state`, `why`, `multi_hop`, `path` with expected answers/notes for B10.2–B10.4 |

The same data powers the in-app demo memory (labelled synthetic).

### 12.2 Benchmark suite

| ID | Name | Procedure | Metric(s) | Target (R23) |
|---|---|---|---|---|
| B1 | Extraction | Run extraction on all 40 notes on device | JSON validity; exact-quote rate; precision/recall vs `facts_expected` (match on type + entity + overlapping quote) | ≥ 98%; ≥ 90%; ≥ 85% / ≥ 75% |
| B2 | Retrieval | Rank for each answerable question | Recall@5, MRR vs expected source notes; **baselines:** keyword-only (FTS), vector-only, hybrid | Recall@5 ≥ 85%; hybrid ≥ keyword-only + 15 pts |
| B3 | Answers | Full Ask pipeline | key-point coverage (string/keyword match, manual spot check); citation validity (each `[n]` maps to a source containing support); refusal on 5 unanswerable | ≥ 80%; ≥ 90%; 5/5 |
| B4 | Agent | Action proposals for 10 requests | exact tool + normalized args match | ≥ 90% |
| B5 | Redaction | Redact all Reflect payloads for 5 windows + 5 deep-look notes | alias leaks (A1), PII leaks (A3), planted-nickname detection rate | 0; 0; report |
| B6 | Receipts | Photo pipeline on 5 images | merchant/date/total exact match | ≥ 85% |
| B7 | Routing | Scripted demo session | % of AI calls with `ON_DEVICE` source | ≥ 90% |
| B8 | Latency | 20 runs each, cold and warm | p50/p95: extraction per note, Ask end to end, vector search over 10k synthetic vectors, embed one chunk | ≤ 10 s / ≤ 6 s / ≤ 20 ms (p50), report p95 |
| B9 | On-device vs cloud answers (report only) | Same redacted contexts answered `ONLY_ON_DEVICE` vs `ONLY_IN_CLOUD` | key-point coverage delta | report (supports routing story) |
| B13 | Generative UI + device actions | 20 structured questions → surface plan; 12 device-action requests with fixed "now" | layout correct; ungrounded values; action + resolved args + tier; unsent T2 | ≥ 85%; 0; ≥ 90%; 0 |
| B12 | Context-graph agent | 15 scripted scenarios over the Maya memory (payment fulfils promise, due promise, changed decision, quiet relationship, appointment soon, repeated rejected proposal) | correct tool + tier, citation validity, precedent respected, unconfirmed T1/T2 executions | ≥ 80%, 100%, 100%, 0 |
| B11 | Second brain | Scripted "today" dates over the Maya memory → daily brief items vs expected; 6 prep briefs (3 people, 1 project, 1 place, 1 appointment) vs expected key points | brief recall/precision; prep key points, citation validity | ≥ 80%/80%; ≥ 80%, 100% |
| B10 | Context graph | Relations vs `relations_expected`; `graph_questions` answered with context packet vs snippet list at equal budget | relation P/R; current-state, why, multi-hop accuracy; packet − snippets coverage | ≥ 85%/70%; ≥ 90%, ≥ 80%, ≥ 80%; ≥ +10 pts |

### 12.3 Harness

- Implemented as **instrumented tests** (`androidTest/benchmark/…`) run on the reference device via `./gradlew connectedAndroidTest -Pbench=true`, because Nano only runs on the device.
- Each benchmark writes `bench/results/<date>/<id>.json` (raw per-item results) and a summary row to `bench/results/<date>/summary.md`.
- `bench/report.md` (generated) is copied into the README's "Benchmarks" section for judges, including the B2 baseline comparison and B9.
- Benchmarks run on Day 1 (B1 partial, B8 partial — spikes), Day 3 (B2, B3), Day 5 (B4, B6), Day 7 (full suite).

### 12.4 Other tests

| Level | What |
|---|---|
| Unit (JVM) | Validator (substring/tolerant/caps), EntityResolver, CommitmentParser, Redactor, PiiScanner, LeakAssertions, RRF ranker math, Rehydrator, ToolValidator, token budget packer |
| Room tests | Cascades and cleanup (R1.6), two-hop CTE, FTS queries, dedupe keys |
| Instrumented | ForegroundDrainer stop/resume, process-death recovery (R3.2), AiClient routes on device, ledger-before-send ordering |
| Privacy tests | Seeded leak (alias in payload) must be blocked; `CloudPayload` cannot be constructed outside `privacy` |
| Manual | Demo script rehearsal in airplane mode |

---

## 13. Error handling

| Condition | Detection | Behavior |
|---|---|---|
| On-device model not downloaded | `checkStatus()` | Onboarding download with progress; jobs wait (R11) |
| On-device unavailable (device/bootloader) | status / error 606 | No-Nano mode (R19) |
| `BUSY` | error code | Backoff 2→60 s; retry |
| `PER_APP_BATTERY_USE_QUOTA_EXCEEDED` | error code | Pause Nano jobs 15 min; banner |
| `BACKGROUND_USE_BLOCKED` | error code | Should never occur by design; job back to `pending`; log |
| Malformed JSON | parse failure | Retry once with stricter prompt; then `failed` + retry button (R4.5) |
| Quote not found | Validator | Cap or discard (R5.2) |
| Cloud network failure | exception | Ledger item `failed`; keep question; retry when online (R8.7) |
| App Check token failure | exception | Show "Cloud temporarily unavailable"; on-device features unaffected |
| Leak assertion failure | AssertionReport | Block; ledger `blocked`; explain to user (R8.8) |
| STT unavailable | `checkStatus()` | Fallback engine; then text-only capture |
| Embedder unavailable | load failure | Keyword + graph mode (R6.5) |
| Remote Config fetch failure | callback | Bundled defaults (R18.3) |

---

## 14. UI design

### 14.1 Generative UI with A2UI (R30)

**GenUI pipeline (implemented, `genui/`)** — the model writes the screen; the phone owns the data. Modelled on the OpenUI Sports "writer" design (data gathered first, the model writes statements that only *reference* data, a compiler gates them):

1. **Gather (on-device):** `Gatherer` turns the parsed request into a `Dataset` `d` of typed records from the context graph and Room — `person` (with nested `stats`, `relations`, `facts`, `series`, `quotes`), `path`, `promises`, `money` (with `stats`, `series`, `purchases`), `people`, `facts` (timeline) and editable drafts `draft.reminder | draft.event | draft.note | draft.expense` pre-filled from the request (the agent's validated preview when there is one).
2. **Write (cloud, `genui.v1`):** the writer sees the fixed rules, the catalog (name, accepted kinds, when to use), the **redacted** request and `d.shape()` — paths, kinds, subjects and counts, **never values or note text**. It answers with statements: `who = PersonCard(d.person)`, `plan = EventForm(d.draft.event, "Dinner")`. Sealed through `CloudPayload.seal(STRUCTURE)`, ledgered as `genui`. Because the payload carries no personal content, the writer runs `ONLY_IN_CLOUD` for quality and speed (~2–3 s); Nano stays free for parse and answers.
3. **Gate (on-device, `Gate`):** each statement must parse, name a catalog component, and reference an existing path whose kind the component accepts; literals are only short titles. Rejected statements go back once for repair; a request that asked for an action but got no form gets its default form (coverage); if the writer fails twice or the cloud is unavailable, a deterministic default screen is used.
4. **Render:** parts + `d` compile to A2UI v0.9 (`createSurface` → `updateDataModel` → `updateComponents`; data before components avoids a dropped-update race seen ~1 in 10) and render with the native catalog (`ui/a2ui/Brain2A2ui.kt`, 19 components incl. forms with native date/time pickers).

**Forms are T1 previews the user edits.** Submit sends one event; the app validates on-device: reminder → `Agent.execute(ADD_ACTION)` (notification scheduled), event → `ACTION_INSERT` into the user's calendar app (the user saves it there; Brain2 never sends invites), note / expense → saved as a note and processed by the pipeline. Buttons lock after one tap.

Measured on the reference phone (cloud writer, flash-lite): "Who is Daniel?" → `PersonCard` (2.6 s); "Prepare me for Priya" → `PersonCard + PromiseList` (2.8 s); "What did I spend…" → `MoneySummary` (2.4 s); "Plan dinner with Priya next Friday at Bond Street café" → `PersonHeader + EventForm` pre-filled Fri 27 Nov 7 pm, Bond Street café, Priya (2.4 s); "Remind me to call Daniel tomorrow at 6pm" → `PersonHeader + ReminderForm` (2.1 s).

**Implementation notes (alpha02, verified on device).** `androidx.a2ui.compose:compose-ui` provides the message processor, data binding and a basic-catalog *schema*, but no Material widgets: every component is an `A2uiComponent` the app implements. Brain2 therefore ships its own catalog (`https://kept.app/a2ui/catalogs/brain2/v1`, `ui/a2ui/Brain2A2ui.kt`). Wire format is A2UI v0.9: `createSurface {surfaceId, catalogId}`, `updateComponents {surfaceId, components:[{id, component, …props}]}` (children by id, values literal or `{"path": "/x"}`), `updateDataModel {surfaceId, value}`; button actions are `{"event": {"name", "context"}}` and arrive as `A2uiClientEventMessage` on `outboundEvents`.

```
question / trigger
   └─> agent (Nano, ONLY_ON_DEVICE, ui.v1): SurfacePlan { intent, components:[{type, query, params}] }   ← ≤ ~120 tokens out
          └─> SurfaceCompiler (code): validate types ∈ catalog, run each query on the context graph (Cypher),
                                       build the A2UI JSON (component tree + data model), attach citations
                 └─> androidx.a2ui Compose renderer (catalog → Brain2 Compose components)
                        └─> user events (button tap) ─> agent validator (R29.3) ─> preview / execute by tier
```

| Catalog component | Bound data (Cypher on the context graph) | Actions |
|---|---|---|
| `PersonCard` | entity card, current relationships, last interaction, open promises both ways | Prepare, Call (T2), Remind (T1) |
| `PromiseList` | open commitments (+ due, person, source fact) | Mark done, Remind, Add to calendar |
| `FactList` | facts with quotes, dates, `[n]` citations | Open note, Show on graph |
| `PathView` | `pathBetween(a, b)` steps with evidence | Show on graph |
| `MoneySummary` | purchases/payments by person and month, owed/owing | Open receipt |
| `LifeAreaCard` | per area: open promises, recent changes, money, next appointment | Open area |
| `ActionPreview` | resolved tool args from the validator | Confirm / Cancel |
| `Timeline` | facts ordered by valid_from with supersessions | Open note |
| `AnswerText` | cited text answer (R7) | Open citation |

Rules: the model never emits literal values — only component types and named queries with entity/date parameters; the compiler fills all values from query results, so B13.2 ("values not in bound data") is 0 by construction. Unknown component or query → fallback to `AnswerText`. Library: `androidx.a2ui.compose` (alpha; pinned), spec version as supported by the renderer. Life-area cards on the home screen are a fixed surface (no model call) refreshed from graph queries.

### 14.0 Screens

**Navigation:** bottom bar **Capture · Ask · Reflect · Memory**; top bar Actions (badge) and Settings (Ledger, Audit log, Models, Developer).

| Screen | Key elements | Reqs |
|---|---|---|
| Onboarding | Promise → Nano status/download/warm-up → embedder download → optional demo memory | R11 |
| Capture (home) | Timeline; kind icons; extracted chips; processing indicator; FAB text/voice/photo | R1–R3 |
| Note detail | Content/transcript+player/image+OCR; highlighted evidence; facts with badges; reminder chips; menu: edit, trash, Deep look | R5, R12, R17 |
| Ask | Input + suggestions; answer card with `[n]`; trace sheet; action preview for requests | R7, R12 |
| Action preview | Effect, target, time; Confirm / Edit / Cancel; Undo snackbar | R12 |
| Reflect | Starters; window picker; consent preview sheet; claims linked to facts | R8 |
| Redaction preview | Redacted text, tokens highlighted, tap-to-redact, "possible name" flags, size, Send | R17 |
| Memory | Tabs; entity page; Graph (WebView + Cytoscape.js, local assets, JS bridge to Compose sheet) | R15 |
| Review | "Same person?" and low-confidence cards | R5, R14 |
| Ledger / Audit | Counters; payloads; executed actions; Undo | R10, R12 |
| Settings | Models & engines status; delete everything; developer panel | R11, R18, R20 |

**Visual language:** calm, paper-like, dark mode. **Green = on-device, blue = cloud (redacted), amber = needs review.** AI output visually distinct from the user's own words.

---

## 15. Technology decisions (research, 2026-11-21)

### 15.1 Decisions

| Capability | Choice | Alternatives rejected (why) |
|---|---|---|
| Generation | Firebase AI Logic hybrid (Nano 4 + cloud Gemini) | — (required) |
| Context graph | **LadybugDB** (embedded Cypher graph DB, Kùzu successor, MIT) built for Android arm64 with the NDK (§4.4) | FalkorDB Lite (Redis subprocess, Python/Node only, SSPL module); CozoDB (unmaintained); Kùzu (archived); SQLite-as-graph (rejected v0.5: wrong abstraction for paths/time/causality) |
| App records + search | Room/SQLite: notes, jobs, ledger, to-dos, audit; FTS4 index | — | CozoDB (abandoned since 2023/24; 4 KB-aligned `.so`); FalkorDB Lite (Python/Node + Redis subprocess, no Android); Kuzu (archived Oct 2025, ~320 MB lib); LadybugDB (no Android build); ObjectBox (optional later; closed core, no FTS) |
| Vector search | Brute-force cosine in Kotlin (**verified:** 10k×256 p50 2.2 ms) | Qdrant Edge (beta, Python/Rust only, Android needs Rust/UniFFI build); sqlite-vec (alpha, no Android build); Couchbase Lite (vectors Enterprise-only); LanceDB/USearch/FAISS (self-builds) |
| Embeddings | **Verified Day 1:** EmbeddingGemma 300M (`embedding_gemma.task`, int4/int8, 184 MB) via MediaPipe `TextEmbedder` (`tasks-text:1.2.3`), 768→**256 dims** Matryoshka + L2 norm; top-1 8/8 on the spike probes, p50 490 ms/embed. EmbeddingGemma 2 (`.litertlm`, same API via LiteRT-LM) = optional upgrade | Firebase AI Logic (no embeddings); ML Kit GenAI Embedding (needs AICore Developer Preview enrollment, 256-token cap); USE/MobileNet (weak, no shared space); MobileCLIP/SigLIP via ONNX (custom pipeline) |
| Speech-to-text | **Verified Day 1:** platform on-device `SpeechRecognizer` (API 33 `EXTRA_AUDIO_SOURCE` for files, mic for live) — 605 ms per 14 s, WER 15%; ML Kit GenAI Speech Recognition used only if `checkStatus()==AVAILABLE` and a probe succeeds (Advanced is gated off on the reference device: `AICORE_NOT_ENABLED_RUNTIME_LIMITS`); entity-alias snapping post-pass for names | Firebase audio (cloud only — media never leave); Whisper via whisper.cpp/sherpa-onnx (75 MB+, NDK; last resort) |
| OCR | ML Kit Text Recognition v2 (bundled) → Nano structuring | ML Kit GenAI Image Description (caption only, not OCR) |
| TTS (P2) | Android `TextToSpeech` | Gemini TTS (cloud, preview); ML Kit GenAI TTS (realme not supported) |
| Graph view | **Changed Day 6:** native Compose `Canvas` with a per-component Fruchterman–Reingold layout (`ui/GraphLayout.kt`) — smoother touch, no WebView/JS bundle; originally WebView + Cytoscape.js | Native Compose (no mature lib); `@falkordb/canvas` (viable alternative, force-graph based) |
| Background | WorkManager + Room job table + ForegroundDrainer | Running Nano in WorkManager/foreground service (blocked by platform) |

### 15.2 Versions (verified Day 1 — builds and installs)

AGP 9.5.2 (built-in Kotlin) · Kotlin 2.4.21 · KSP 2.3.14 · Gradle 9.7.1 · JDK 21 · compileSdk 37.2 / targetSdk 37 / minSdk 31 · Compose BOM 2026.11.01 · `firebase-ai:18.2.0` · `firebase-ai-ondevice:16.0.0-beta08` · `firebase-ai-ksp-processor:17.0.0` · `firebase-appcheck-debug:20.1.0` · google-services 4.6.0 · kotlinx-serialization-json 1.13.0 · `com.google.mlkit:genai-speech-recognition:1.0.0-alpha2` · `com.google.mediapipe:tasks-text:1.2.3`.

API facts confirmed from the SDK binaries: status/download/warm-up are on `model.onDeviceExtension` (`checkStatus()`, `download(): Flow<DownloadStatus>`, `warmUp()`, `getModelName()`), types in `com.google.firebase.ai`; `response.inferenceSource` ∈ {`ON_DEVICE`, `IN_CLOUD`}; `generateObject(schema, prompt).getObject()`; KSP generates `X.Companion.firebaseAISchema()`; opt-in `com.google.firebase.ai.type.PublicPreviewAPI`. **On the realme GT 7 Pro, `OnDeviceModelOption.STABLE` = `nano-v4-fast`** (no Developer Preview needed).

Originally planned:

`firebase-ai:18.2.0`, `firebase-ai-ondevice:16.0.0-beta08`, `firebase-ai-ksp-processor:17.0.0`, `firebase-appcheck-debug:20.1.0`, `com.google.mlkit:genai-speech-recognition:1.0.0-alpha2`, `com.google.mlkit:text-recognition:16.0.1`, MediaPipe `tasks-retrieval` / `tasks-text` (pin what resolves), Cytoscape.js 3.35.x.

---

## 16. Platform constraints

| Constraint | Design response |
|---|---|
| ~4,000 tokens/request on-device (Android); output > ~256 tokens discouraged | Ranker + budgets (§6.3); chunking; split calls |
| On-device input: text, or text + one bitmap | STT/OCR by ML Kit; one image per receipt call |
| No on-device chat, function calling, grounding (no auto-fallback for these) | Single-turn Ask; JSON tool calls on-device; function calling cloud-only (P2) |
| On-device only when app is top foreground (WorkManager and foreground services blocked) | ForegroundDrainer (§5.3) |
| `BUSY`, battery quota | Backoff, pause, Bypass quota on demo device |
| SDK never downloads model; first inference slow | Explicit `download()`; `warmUp()` |
| English (and Korean) validated only | English-only |
| Experimental/alpha APIs | Pinned versions; interfaces; Day-1 spikes; fallbacks |
| Unlocked bootloader unsupported | Check Day 1 |
| Embedder 165–390 MB | Download to `filesDir` at onboarding; never in APK |
| Console doesn't monitor on-device calls | Own ledger and counters |

---

## 17. Demo plan (3-minute video)

Ratio rule: about one medical beat in six.

| Time | Scene | Area | Proves |
|---|---|---|---|
| 0:00–0:20 | Hook (requirements.md Story); title card *Brain2 — Remembers for you. Tells no one.* | Why | Real problem, real stakes |
| 0:20–0:40 | Voice note: "Daniel's sister has a flat in Kemp Town, call him Thursday; paid Priya back forty quid" + receipt photo → "Organizing…" → facts with green badges | Everyday | On-device pipeline |
| 0:40–1:05 | **Airplane mode.** "Who is Daniel?" → cited answer; expand trace; graph Daniel ↔ Priya ↔ café | People | Offline, traceable, graph |
| 1:05–1:25 | "What did I promise people this week?" → "Remind me to call Daniel Thursday at 6" → preview → confirm → Undo | Promises | Model proposes, code decides |
| 1:25–1:40 | "Did I pay Priya back?" → £40 Nov 2 [4]; "Find the desk-lamp receipt" | Money & things | Cross-capture recall |
| 1:40–1:55 | "Summarize what changed since my last appointment" → late doses + short sleep before 2 of 3 seizure days, cited | Health (only beat) | Stakes, handled privately |
| 1:55–2:30 | **Airplane off.** Reflect "What's been draining me lately?" → consent preview (`[PERSON_1]`, `[PROJECT_1]`, weeks) → insight with names restored, **Cloud · redacted** | Self | Purposeful hybrid |
| 2:30–2:45 | Ledger: "Unredacted text sent: 0 characters"; open payload; benchmark card (B2 hybrid vs keyword, B7 on-device share) | Proof | Verifiable promise, evidence |
| 2:45–3:00 | Architecture slide; close: *"Maya stopped guessing. Brain2 remembers for her — and tells no one."* | Close | Clarity, emotion |

Record on the reference phone with models pre-downloaded and quota bypass enabled.

---

## 18. Risks

| Risk | L | I | Mitigation |
|---|---|---|---|
| Nano extraction quality too low | M | H | Day-1 spike (B1); split calls; narrower taxonomy; review queue |
| Scope exceeds 8 days | H | H | Tiers; P2 only after video; Day-6 freeze |
| EmbeddingGemma 2 tooling immature | M | M | 3-hour timebox → EmbeddingGemma 1 → keyword+graph mode |
| STT unavailable on device | M | M | Platform recognizer; Whisper last resort |
| Preview Nano 4 unstable | M | M | `STABLE` via Remote Config |
| Redaction misses a nickname | M | H | Graph aliases + regex + "possible name" flags + preview + blocking assertions; honest claim |
| Agent wrong action | L | H | Allowlist, validation, preview, undo |
| Judges can't run on-device | H | M | No-Nano mode; video on real device; testing notes |
| "Journaling app" seen as overdone | M | M | Lead with the three insights, traces, ledger and benchmarks |

---

## 19. Open questions

1. Solo or team? (affects P1 scope)
2. Relationship labels in Reflect payloads — keep by default?
3. Firestore — build content-free counters (P2) or deliberately skip?
4. EmbeddingGemma model hosting — download at onboarding vs `adb push` for the demo; license gating?
5. Name collision check for "Brain2" (Play Store / Devpost / GitHub) by Day 5.
6. Cloud agent (R21) worth P2 effort vs polish? Decide Day 6.

---

## 20. References

- Firebase AI Logic hybrid (Android): https://firebase.google.com/docs/ai-logic/hybrid/android/get-started · configuration: …/configuration-options · models: https://firebase.google.com/docs/ai-logic/models
- ML Kit GenAI (device support, foreground rule): https://developers.google.com/ml-kit/genai · AICore Developer Preview: …/aicore-dev-preview · Speech recognition: …/speech-recognition/android · Embedding: …/embedding/android
- ML Kit Text Recognition v2: https://developers.google.com/ml-kit/vision/text-recognition/v2/android
- MediaPipe Universal Embedder: https://developers.google.com/edge/mediapipe/solutions/retrieval/universal_embedder/android · Text Embedder: https://developers.google.com/edge/mediapipe/solutions/text/text_embedder/android
- EmbeddingGemma 2: https://developers.googleblog.com/en/google-ai-edge-with-embeddinggemma-2/
- Gemma 4 / Nano 4 in AICore: https://developer.android.com/blog/posts/announcing-gemma-4-in-the-ai-core-developer-preview
- Android hybrid inference (Apr 2026): https://android-developers.googleblog.com/2026/04/Hybrid-inference-and-new-AI-models-are-coming-to-Android.html
- CozoDB: https://github.com/cozodb/cozo · FalkorDB Lite: https://github.com/FalkorDB/falkordblite · Kuzu: https://github.com/kuzudb/kuzu · LadybugDB: https://github.com/LadybugDB/ladybug · ObjectBox vectors: https://docs.objectbox.io/on-device-vector-search · Qdrant Edge: https://qdrant.tech/documentation/edge/ · sqlite-vec: https://github.com/asg017/sqlite-vec
