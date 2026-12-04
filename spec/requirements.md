# Brain2 — Requirements

> **Note (4 Dec 2026):** this spec was written for the Gemini / Firebase AI Logic version of Brain2. The models are now Qwen3.5-4B on the phone's NPU and an optional Fireworks cloud tier with the user's own key; Firebase is gone. The design otherwise holds. See the README's [The models](../README.md#the-models-what-runs-where-and-why) section.

> **Brain2 — Remembers for you. Tells no one.**
>
> Spec set: **requirements.md** (what & why) · [design.md](design.md) (how) · [agent-v2.md](agent-v2.md) (how, for R32–R39)
> Version 0.12 · 2026-11-30 (v0.5: **context graph** R25–R26, B10 · v0.6: **second brain**, R27–R28, B11 · v0.7: **context-graph agent** R29 · v0.8: **generative UI via A2UI** R30 and **device actions** R31, B13 · v0.9: **agent v2**: ADK runtime, context graph from data, durable jobs, autonomy levels, health and safety watches, decision traces, R32–R37, B15 · v0.10: **always-on loop** R38, B15.7–B15.8 · v0.11: **think ahead** R39 · v0.12: **connect the dots** R40) · Target: #BuildHybridAI 2026 (Devpost), deadline **Nov 30, 2026, 2:00 PM PT** (internal: Nov 29)
> Platform: Android · Reference device: realme GT 7 Pro (Snapdragon 8 Elite; on the Gemini Nano 4 device list)

---

## Introduction

### Product

**Brain2 is a private second brain**: a trusted external memory that captures everything, organises itself, brings the right things back at the right time, and helps you act — so your own brain can think instead of trying to hold everything. It follows the second-brain loop (Capture → Organise → Distil → Express) with one difference from every other second-brain tool: **it does the organising for you, on your phone**.

Brain2 is a private Android app that acts as a digital memory and personal assistant. The user captures anything — a diary entry, a voice note, shared text, a photo of a receipt — with no title, folder or tag. Gemini Nano 4, running on the phone through Firebase AI Logic, extracts the people, promises, decisions, instructions, purchases and feelings inside it into a **context graph stored only on the device**: who is who (typed relationships), what is true *now* versus what changed (time and supersession), and what led to what (decision traces) — every node and edge backed by an exact quote. Questions and actions are answered from the relevant **subgraph**, not from loose text snippets. The user asks questions about their own life and gets answers with citations whose trace shows the quote, the note, the date, the confidence and why it matched. The user asks Brain2 to do things, and it shows exactly what it will do before doing it.

When a question is too big for the phone, Brain2 escalates to cloud Gemini **only after a preview and explicit consent, and only ever with redacted text**: by default a pseudonymized outline of the relevant part of the graph, or — if the user chooses — one specific item with every name and identifier replaced. Every AI call shows where it ran.

- **Tagline:** *Remembers for you. Tells no one.*
- **Positioning:** *Brain2 is your private second brain. It isn't a health app — it's a memory.*
- **Second-brain loop:** **Capture** (talk, type, share, snap — no titles or folders) → **Organise** (Gemini Nano builds the context graph on the phone) → **Distil** and **Express** — both done by one **context-graph agent** that observes the graph, decides with traceable reasons, acts through allowlisted tools, and writes its own decisions back into the graph (living summaries, daily brief, "Prepare me for…", reminders, links).
- **Short description:** Brain2 is a private memory for your life. Speak, type or snap anything; Brain2 understands it on your phone with Gemini Nano, answers questions with the exact note it came from, and only ever sends the cloud redacted text — never your name, never your words.

### Problem

| # | Problem | Why existing tools fail |
|---|---|---|
| P1 | Life is recorded but not findable. | Notes and diary apps search by exact words. |
| P2 | Memory is relational; documents are not. | Folders and tags hold no links between a decision, its people and its week. |
| P3 | Capture is scattered: receipts in the camera roll, advice in voice memos, decisions in a diary. | Nothing connects them. |
| P4 | Written commitments don't become actions. | Task apps require re-entering everything by hand. |
| P5 | The AI that could make sense of it requires uploading it. | Cloud assistants need raw text; local tools can't reason across months. |

### Story (video hook)

> **Meet Maya. She's 31, a graphic designer in Brighton, and she has epilepsy.**
> After a seizure, Maya loses time — sometimes minutes, sometimes a whole morning. A man at the café says "good to see you again," and she has no idea who he is. A friend asks if she paid her back. Her manager asks what she decided about the Leeds project. Every three months her neurologist asks what changed — and Maya guesses.
> She's tried the AI apps. But her diary holds her diagnosis, her friends' secrets, her money, her work — and the wrong person knowing about her epilepsy could cost her her driving licence and her job. So she won't upload it. And the gaps stay gaps.
> **Brain2 remembers for her — and tells no one.**

**Story rules:** Maya is a persona, presented as such; demo data is synthetic and disclosed. Epilepsy is the *why*; the demo is everyday life with about one medical beat in six. Brain2 makes no medical claims. The privacy claim is always "never your name, never your words" — never "nothing about you".

### Persona — Maya (synthetic demo memory, ~6 months)

| Thread | Examples |
|---|---|
| People | Priya (best friend); Daniel (Priya's friend, met at the café Oct 12; his sister has a flat in Kemp Town); Tom (manager); Mum |
| Promises | Call Daniel Thursday about the flat; send Tom the Leeds deck; return Priya's book |
| Money & things | Paid Priya back £40 (Nov 2); desk-lamp receipt (Oct 30); freelance invoice |
| Decisions | Turned down the Leeds relocation in March (commute, friends, health) |
| Feelings | A draining September; what lifted it |
| Health (one thread) | Seizure days, late doses, short sleep; questions for the neurologist |

### Scope and priorities

**P0** must ship (demo depends on it) · **P1** should ship · **P2** stretch (only after the video is recorded).

| Req | Title | Priority |
|---|---|---|
| 1 | Text and shared-text capture | P0 |
| 2 | Voice capture | P0 |
| 3 | Durable processing | P0 |
| 4 | On-device extraction | P0 |
| 5 | Evidence validation and review | P0 |
| 6 | Hybrid retrieval with traces | P0 |
| 7 | Ask: cited answers | P0 |
| 8 | Reflect: redacted cloud reflection | P0 |
| 9 | Redaction and leak protection | P0 |
| 10 | Transparency: badges and ledger | P0 |
| 11 | Model setup and status | P0 |
| 12 | Agent actions (on-device) | P1 |
| 13 | Photo capture and receipts | P1 |
| 14 | Entity resolution review | P1 |
| 15 | Memory browser and graph view | P1 |
| 16 | Corrections and feedback rules | P1 |
| 17 | Deep look at one item (redacted) | P1 |
| 18 | Remote policy configuration | P1 |
| 19 | No-Nano fallback | P1 |
| 20 | Delete everything | P1 |
| 21 | Multi-step agent (cloud) | P2 |
| 22 | Stretch features | P2 |
| 23 | Quality and performance benchmarks | P0 |
| 25 | Context graph: typed relationships, time and supersession, decision traces | P0 |
| 26 | Graph-grounded context for answers, actions and Reflect | P0 |
| 27 | Resurfacing: daily brief and nudges | P0 |
| 28 | "Prepare me for…" briefs | P0 |
| 29 | Context-graph agent: observe → decide → act → record decision traces | P0 |
| 30 | Generative UI via A2UI (answers, life areas, briefs as native components) | P0 |
| 31 | Device actions on Android (calendar, alarms, reminders, call/message drafts, maps) | P0 |
| 24 | Hackathon compliance | P0 |
| 32 | Agent runtime on Google ADK, with relate-memory as its memory | v2 |
| 33 | Context graph from data: documents, typed records, imports | v2 |
| 34 | Triggers and durable jobs | v2 |
| 35 | Autonomy levels and scheduled actions | v2 |
| 36 | Health and safety watches (medicines, appointments, lab flags, falls) | v2 |
| 37 | Decision traces for automatic actions | v2 |

**v2** = agent v2 ([agent-v2.md](agent-v2.md)), proposed 2026-11-29. It isn't sized to the hackathon deadline; priorities are set when it is planned.

### Non-goals

Cloud sync, multi-device or backup of personal data · importing email/calendar/other apps · multi-turn chat on-device · languages other than English · iOS and Web · medical, legal or mental-health advice · seizure detection.

> **Update for v2 (2026-11-29):** reading the calendar, contacts and Health Connect **on the phone** becomes a goal (R33). Importing email stays a non-goal. Medical advice stays a non-goal: health flags state facts and suggest asking a doctor (R36.4), and the fall watch is a safety alert, not a medical device.

### Glossary

| Term | Meaning |
|---|---|
| Note | Any captured item: text, shared text, voice (audio + transcript) or photo (image + OCR) |
| Fact | A typed claim extracted from a note (Event, Decision, Commitment, Instruction, Feeling, Observation, Purchase) |
| Evidence | The exact quote and offsets in a note that support a fact |
| Accepted fact | A fact that passed validation and is not awaiting review |
| Hybrid ranker | Fusion of vector, keyword, graph and recency signals |
| Retrieval trace | Why a result matched: signals, ranks, entity path, evidence |
| Redaction | Pseudonymization (names → typed tokens) plus PII scrubbing, done on the device |
| Rehydration | Replacing tokens with real names on the device after a response returns |
| Level-1 consent | Sending a redacted graph outline (Reflect) |
| Level-2 consent | Sending one chosen item, redacted (Deep look) |
| Inference source | The SDK's report of where a request ran: on-device or in the cloud |
| Ledger | Local record of every payload sent to the cloud |
| Audit log | Local record of every action the agent executed |
| Context graph | The on-device graph of entities, facts, typed relationships, validity intervals and decision links that the AI reads its context from and writes back to. **In v2:** the layer built from the user's data (documents, typed records, decision traces) on top of agent memory, in the same relate-memory graph, sharing Entity nodes |
| Agent memory (v2) | What the agent learns from talking to the user: the conversation, entities, facts and preferences from it, and reasoning traces (relate-memory) |
| Document (v2) | A source in the context graph: a note, a scanned letter, a lab report, a prescription, an OCR'd photo, split into chunks |
| Record (v2) | A typed item with fields declared in the ontology (LabResult, Medication, Appointment, CalendarEvent, Contact, HealthDay), imported or extracted, linked to its source |
| Job (v2) | One long-running task with an explicit current step, saved on the phone (e.g. "Zolvex at 8:00 daily"); woken by events, changed only by code |
| Wake-up (v2) | What makes Android start Brain2 for a job: an exact alarm, periodic work, a notification button, a data change, a reboot, the fall sensor |
| Autonomy level (v2) | Inform · Alert · Act on the phone (the phone tools' tiers) · Contact others; fixed by code per action |
| Standing rule (v2) | An action the user approved in advance for a situation ("text Sarah if I fall and don't answer"), listed in settings and revocable |
| Decision trace (v2) | The record of an automatic action: job and step, rule, evidence, level, who approved it, outcome; with precedents |
| Relationship (edge) | A typed, directed link between two entities (`sister_of`, `works_at`, `manages` …) with a validity interval and evidence |
| Validity interval | `valid_from` / `valid_to` of a fact or relationship; open-ended means "true now" |
| Supersession | Marking an older fact or relationship as replaced by a newer one about the same subject (e.g. "declined the flat" → "took the flat") |
| Decision trace | Links between facts: *because* (reason), *led_to* (consequence), *fulfils* (commitment → completion), *contradicts* |
| Context packet | The compact, redacted serialization of the relevant subgraph given to a model |
| Second brain | A trusted external system that captures, organises, distils and resurfaces what you know so you can act on it (Capture → Organise → Distil → Express) |
| Resurfacing | Brain2 bringing something back without being asked (due promises, people you haven't contacted, what changed) |
| Daily brief | A short, cited, on-device summary of what matters today, computed from the context graph |
| Prep brief | A one-page, cited brief for an upcoming moment ("Prepare me for seeing Daniel") |
| Entity card | A living, cited summary of a person, place, project or thread: who/what it is, current relationships, open items, last change — maintained by the agent as a graph node |
| Context-graph agent | The on-device agent that observes graph triggers, decides using the relevant subgraph and precedents, acts through allowlisted tools, and records its decisions as traces |
| Agent decision trace | `AgentDecision —because→ facts —proposed→ action —(approved/rejected/undone)→ outcome`, stored in the graph |
| Precedent | A past decision trace (especially the user's approvals/rejections) used to inform a new decision |
| A2UI | Google's open Agent-to-UI standard: an agent describes a screen as JSON built from a catalog of components the app defines; the app renders native UI (Jetpack Compose) without executing agent code |
| Surface | One A2UI-rendered piece of UI (e.g. a person card with open promises), bound to data from the context graph |
| Component catalog | The fixed set of Brain2 components an agent may use in a surface (PersonCard, PromiseList, …) |
| Life areas | Auto-derived overview cards (People, Money, Health, Work, Projects, Home) computed from the context graph — no manual tagging |
| Autonomy tier | Risk class of a tool: T0 graph upkeep (automatic, logged, undoable), T1 user-visible change (preview + confirm), T2 anything leaving the phone or contacting others (never automatic; drafts only) |

---

## Requirements

Acceptance criteria use EARS form: *WHEN* (event), *WHILE* (state), *IF … THEN* (unwanted behavior), *WHERE* (optional feature), otherwise ubiquitous *THE system SHALL*.

### Requirement 1 — Text and shared-text capture (P0)

**User story:** As Maya, I want to capture a thought without titling or filing it, so that capturing my life takes no effort.

1. WHEN the user saves a text note, THE system SHALL persist it to local storage before starting any processing.
2. THE system SHALL NOT require a title, folder or tag to save a note.
3. WHEN text is shared to Brain2 through the Android share sheet, THE system SHALL create a note containing the shared text and the name of the source app.
4. THE system SHALL allow the user to back-date a note.
5. WHILE the device is offline, THE system SHALL allow creating, editing and deleting notes.
6. WHEN a note is deleted, THE system SHALL delete its evidence, delete model-produced facts left without evidence, and delete entities left without facts.

### Requirement 2 — Voice capture (P0)

**User story:** As Maya, I want to speak a note on the go and keep the recording, so that I capture moments as they happen and can replay them.

1. WHEN the user records a voice note, THE system SHALL store the audio file in app-private storage and make it replayable from the note.
2. WHEN recording ends, THE system SHALL transcribe the audio on the device and present an editable transcript.
3. THE system SHALL NOT transmit audio or transcript text over the network during recording or transcription.
4. IF on-device file transcription is unavailable, THEN THE system SHALL fall back to on-device live dictation and tell the user which engine is in use.
5. WHILE the device is in airplane mode, THE system SHALL support voice capture end to end.

### Requirement 3 — Durable processing (P0)

**User story:** As Maya, I want everything I capture to be processed reliably, so that nothing is lost even if the app is closed or crashes.

1. THE system SHALL persist every processing job (transcribe, OCR, extract, embed) in a durable queue recording kind, state, attempts and last error.
2. WHEN the app process is killed during processing, THE system SHALL resume unfinished jobs on the next launch without losing or duplicating results.
3. THE system SHALL execute jobs that call Gemini Nano only while the app is the foreground app.
4. THE system SHALL NOT call Gemini Nano from a background worker or a foreground service.
5. WHERE a job uses an in-process model (OCR, embeddings), THE system SHALL be permitted to run it in a background worker.
6. IF a job fails with a transient error (model busy, quota exceeded, network), THEN THE system SHALL retry it with exponential backoff.
7. WHILE jobs are pending and the app is in the foreground, THE system SHALL show processing progress (e.g., "Organizing your notes… 3 left").
8. THE system SHALL deduplicate jobs by note, job kind, content hash and prompt version.

### Requirement 4 — On-device extraction (P0)

**User story:** As Maya, I want my notes understood on my phone, so that my diary becomes useful without being exposed.

1. WHEN a note is processed, THE system SHALL extract entities and facts as structured output using Gemini Nano in `ONLY_ON_DEVICE` mode.
2. THE system SHALL extract facts of types Event, Decision, Commitment, Instruction, Feeling, Observation and Purchase, and entities of types Person, Project, Organization, Place, HealthItem, Resource and Topic.
3. Each extracted fact SHALL include a type, a summary of at most 20 words, its entity mentions, a verbatim quote of at most 200 characters, a confidence (high, medium, low), and dates when stated or inferable from the note date.
4. IF a note exceeds the extraction chunk budget, THEN THE system SHALL split it into chunks, extract each, and merge the results.
5. IF the model returns malformed output, THEN THE system SHALL mark the job failed with a retry option and SHALL NOT crash or lose the note.
6. THE system SHALL record the producing model and prompt version on every fact.
7. THE system SHALL NOT send unredacted note text to any cloud model for extraction.

### Requirement 5 — Evidence validation and review (P0)

**User story:** As Maya, I want every fact backed by my own words, so that I can trust what Brain2 remembers.

1. WHEN a fact is extracted, THE system SHALL verify that its quote is an exact substring of the source text after whitespace normalization.
2. IF the exact check fails but a tolerant match (case and punctuation insensitive) succeeds, THEN THE system SHALL cap the fact's confidence at low; IF both fail, THEN THE system SHALL discard the fact.
3. IF a fact's entities or dates are not supported by its quote or the note date, THEN THE system SHALL cap its confidence at low.
4. THE system SHALL place low-confidence facts in a review queue and SHALL exclude them from answers until the user accepts them.
5. THE system SHALL store each fact's evidence as note, start offset, end offset and quote.

### Requirement 6 — Hybrid retrieval with traces (P0)

**User story:** As Maya, I want Brain2 to find the right memories even when I don't remember my exact words, and to show me why it found them.

1. THE system SHALL compute on-device embeddings for note chunks, fact summaries, and photo OCR text with captions.
2. WHEN a query is executed, THE system SHALL rank candidates by fusing vector similarity, exact phrase and token overlap, entity overlap with two-hop graph expansion, and recency.
3. WHERE the query specifies a time range, THE system SHALL apply it as a filter instead of recency decay.
4. THE system SHALL return a retrieval trace with each result: matching signals with their ranks, the entity path, and the evidence quote.
5. IF the embedding model is unavailable, THEN THE system SHALL rank with the remaining signals and indicate keyword-and-graph mode.
6. THE system SHALL perform retrieval entirely on the device and offline.
7. THE system SHALL store the embedding model identifier with every vector, and WHEN the embedding model changes, THE system SHALL re-embed affected items.

### Requirement 7 — Ask: cited answers (P0)

**User story:** As Maya, I want to ask questions about my own life and get answers with the exact notes they came from, so that I can stop guessing.

1. WHEN the user asks a question, THE system SHALL parse it with Gemini Nano in `ONLY_ON_DEVICE` mode into entities, time range and intent.
2. THE system SHALL generate answers using only accepted facts and numbered sources that fit the context budget.
3. THE system SHALL cite a numbered source for every claim in an answer.
4. IF the retrieved evidence does not support an answer, THEN THE system SHALL say that it has nothing about that in the user's notes and SHALL NOT guess.
5. WHEN the user taps a citation, THE system SHALL show its trace: quote, note (openable), date, confidence and retrieval path.
6. THE system SHALL redact the answer context before generation and SHALL generate in `PREFER_ON_DEVICE` mode.
7. WHILE the device is offline, THE system SHALL answer on the device.
8. WHEN a question spans more than the configured number of weeks or facts, THE system SHALL suggest Reflect.
9. THE system SHALL keep answers to about 200 words or fewer.

### Requirement 8 — Reflect: redacted cloud reflection (P0)

**User story:** As Maya, I want insight across months of my life without uploading my diary, so that I get real reflection safely.

1. WHEN the user starts a reflection, THE system SHALL let the user choose a question and a time window.
2. THE system SHALL build the reflection payload only from the context graph — accepted facts, relationship edges, supersessions and decision-trace links grouped by entity and ISO week (Requirement 26.5) — and SHALL exclude evidence quotes and note text; a fact summary that repeats eight or more consecutive words of its note SHALL be replaced by a structure-only line.
3. THE system SHALL redact the payload (Requirement 9) before showing it to the user.
4. THE system SHALL show a consent preview containing the exact payload and a plain-language summary, and SHALL let the user exclude categories (e.g., Health).
5. WHEN the user confirms, THE system SHALL send the payload in `ONLY_IN_CLOUD` mode; THE system SHALL NOT send anything before confirmation.
6. WHEN the response arrives, THE system SHALL rehydrate it on the device and link each claim to its facts and source notes.
7. IF the device is offline, THEN THE system SHALL save the question and tell the user it will run when online.
8. IF any leak assertion fails, THEN THE system SHALL block the send and show why.

### Requirement 9 — Redaction and leak protection (P0)

**User story:** As Maya, I want a guarantee that my names and words never reach the cloud, so that I can use cloud intelligence without fear.

1. THE system SHALL replace every alias of every known entity in outbound text with a stable typed token (e.g., `[PERSON_1]`, `[PROJECT_1]`).
2. THE system SHALL scrub emails, phone numbers, URLs, street addresses and ID-like numbers from outbound text, and SHALL convert exact dates to ISO weeks in Reflect payloads.
3. THE system SHALL keep the token map in device memory only.
4. Before any cloud request, THE system SHALL run leak assertions; IF any assertion fails, THEN THE system SHALL block the request and record the failure.
5. THE system SHALL redact the payload of every request made in a `PREFER_*` mode.
6. THE system SHALL NOT send audio, images, PDFs or unredacted text to any cloud model.
7. THE system SHALL rehydrate responses and tool arguments on the device.

### Requirement 10 — Transparency: badges and ledger (P0)

**User story:** As Maya, I want to see where every AI result came from and everything that ever left my phone, so that the privacy promise is verifiable.

1. THE system SHALL label every AI-produced result with its inference source (on-device or cloud) as reported by the SDK.
2. Before sending any cloud request, THE system SHALL record a ledger entry with timestamp, feature, consent level, model, byte size and the full payload.
3. THE system SHALL show ledger counters: on-device AI calls, cloud calls, and unredacted characters sent, where the last is computed by the leak assertions.
4. THE system SHALL NOT allow the ledger to be disabled.

### Requirement 11 — Model setup and status (P0)

**User story:** As Maya, I want Brain2 to set itself up and tell me what's running, so that I know it works privately on my phone.

1. WHEN the app first launches, THE system SHALL check the on-device model status.
2. IF the on-device model is downloadable, THEN THE system SHALL download it with visible progress and warm it up afterwards.
3. WHEN onboarding runs, THE system SHALL download the embedding model to app-private storage with visible progress.
4. WHILE models are unavailable, THE system SHALL allow capture and SHALL hold processing jobs until the models are ready.
5. THE system SHALL show model status, on-device model name, embedding model, speech engine and last error in Settings.

### Requirement 12 — Agent actions on-device (P1)

**User story:** As Maya, I want to ask Brain2 to do things, and see exactly what it will do first, so that it helps me without surprises.

1. WHEN the user requests a single unambiguous action, THE system SHALL obtain a JSON tool call from Gemini Nano in `ONLY_ON_DEVICE` mode using structured output.
2. THE system SHALL accept only tools in the allowlist: create note, append to note, rename note, move note to Trash, restore note, add action, complete action, set due date, list actions, search, read note.
3. THE system SHALL validate the tool name, argument schema, dates and target identifiers before execution.
4. Before executing any write, THE system SHALL show a preview of the effect and require confirmation.
5. WHEN an action executes, THE system SHALL run it in a transaction and write an audit record including an undo payload.
6. THE system SHALL let the user undo the last executed plan.
7. WHEN extraction finds a Commitment with an explicit due expression, THE system SHALL offer a "Create reminder?" suggestion parsed deterministically.
8. THE system SHALL deliver reminders as local notifications.
9. IF validation fails or the target is ambiguous, THEN THE system SHALL ask the user to clarify and SHALL NOT execute.

### Requirement 13 — Photo capture and receipts (P1)

**User story:** As Maya, I want to snap receipts and documents and find them later by asking, so that the camera roll stops being a black hole.

1. WHEN the user captures or picks a photo, THE system SHALL store the image in app-private storage.
2. THE system SHALL run text recognition on the device.
3. THE system SHALL extract structured fields (receipt: merchant, date, total, currency, category; document: type, title, key dates, key points) and a one-line caption using Gemini Nano in `ONLY_ON_DEVICE` mode from the OCR text plus the image.
4. THE system SHALL embed the OCR text and caption for retrieval.
5. THE system SHALL NOT upload images.

### Requirement 14 — Entity resolution review (P1)

**User story:** As Maya, I want Brain2 to know that "Mum" and "Mom" are the same person, and to ask me when unsure, so that my memory stays accurate.

1. WHEN a mention exactly matches a known alias of the same entity type, THE system SHALL link it automatically.
2. WHEN a mention is a relationship term matching a known person's relationship (e.g., "my mother"), THE system SHALL link it and add the alias.
3. WHEN a mention fuzzily matches a known entity, THE system SHALL create a provisional entity and a "Same person?" review card with evidence from both.
4. THE system SHALL remember merge decisions and SHALL NOT ask again about a pair the user marked different.

### Requirement 15 — Memory browser and graph view (P1)

**User story:** As Maya, I want to browse the people and threads of my life and see how they connect, so that I can refresh my memory before I meet someone.

1. THE system SHALL provide lists of People, Projects, Health, Places and Resources, and a Timeline.
2. THE system SHALL provide an entity page showing first and last mention, a timeline of facts, related entities and source notes.
3. THE system SHALL render an interactive graph of the selected entity's one- and two-hop neighborhood using only bundled local assets, with no network access.
4. WHEN the user taps a node or edge, THE system SHALL show its evidence quote and source note.
4a. THE graph view SHALL draw typed, directed, labelled relationship edges (e.g. "Rosa —sister of→ Daniel"), distinguish them from co-mention, and SHALL offer a time control that shows the graph as of a chosen date (superseded edges hidden or dimmed).
4b. THE entity page SHALL show current relationships first and a "what changed" history with dates.
5. WHEN the user opens "why this answer", THE system SHALL highlight the answer's retrieval path in the graph.

### Requirement 16 — Corrections and feedback rules (P1)

**User story:** As Maya, I want to fix what Brain2 got wrong and have it stop repeating the mistake, so that it learns from me locally.

1. THE system SHALL let the user edit, retype, re-link or delete any fact.
2. THE system SHALL mark user-edited facts as user-sourced and SHALL NOT overwrite them through re-extraction.
3. WHEN the user rejects a fact, THE system SHALL store a feedback rule and SHALL suppress future facts matching it.
4. THE system SHALL let the user view and disable feedback rules.

### Requirement 17 — Deep look at one item, redacted (P1)

**User story:** As Maya, I want a deeper analysis of one long note without exposing who is in it, so that I get cloud-grade insight safely.

1. WHEN the user chooses "Deep look (redacted)" on a note, THE system SHALL produce a redacted version of the note's text on the device.
2. THE system SHALL show an editable preview in which the user can add redactions to any word but cannot remove tokens.
3. THE system SHALL run the alias, PII and size leak assertions before sending.
4. WHEN the user confirms, THE system SHALL send the redacted text in `ONLY_IN_CLOUD` mode, rehydrate the response on the device and record a ledger entry with consent level "one item, redacted".
5. THE system SHALL represent audio, images and PDFs only by their on-device transcript or OCR text, redacted, and SHALL NOT upload the media.

### Requirement 18 — Remote policy configuration (P1)

**User story:** As the builder, I want to tune models, prompts and thresholds without shipping an update, so that I can fix issues during judging.

1. THE system SHALL read cloud model name, on-device model option, prompt versions, kill switches, privacy knobs, routing thresholds, context budget and ranker weights from Remote Config.
2. WHEN new values are fetched and activated, THE system SHALL apply them without an app update.
3. IF Remote Config cannot be fetched, THEN THE system SHALL use bundled defaults.

### Requirement 19 — No-Nano fallback (P1)

**User story:** As a user whose phone can't run on-device AI, I want Brain2 to stay useful and honest, so that I can still capture and choose what to analyze.

1. IF the on-device model is unavailable, THEN THE system SHALL save notes as pending and tell the user that nothing is analyzed unless they choose to send it.
2. WHERE the user opts in for a specific note, THE system SHALL redact it, show the preview, and send it in `ONLY_IN_CLOUD` mode only after confirmation.
3. THE system SHALL keep retrieval in keyword-and-graph or vector mode as available.

### Requirement 20 — Delete everything (P1)

**User story:** As Maya, I want to erase everything with one action, so that I stay in control.

1. WHEN the user confirms "Delete everything" by typing a confirmation word, THE system SHALL delete the database, recordings, images, ledger, audit log and scheduled reminders.

### Requirement 21 — Multi-step agent in the cloud (P2)

**User story:** As Maya, I want to ask for multi-step help ("move everything about the Leeds job into one note and remind me to follow up"), so that bigger chores get done.

1. WHEN a request needs multiple steps, has ambiguous targets, or needs context beyond the on-device window, THE system SHALL offer to escalate to the cloud with preview and consent.
2. THE system SHALL provide tool declarations to cloud Gemini function calling with redacted context and tokenized identifiers.
3. THE system SHALL rehydrate and validate every proposed call locally, preview the whole plan, and execute only after confirmation.
4. THE system SHALL let the user roll back the whole plan.

### Requirement 22 — Stretch features (P2)

1. WHERE image embeddings are enabled, THE system SHALL support "find the photo of…" queries using a shared text–image embedding space.
2. WHERE read-aloud is enabled, THE system SHALL read answers with on-device text-to-speech.
3. WHERE encryption at rest is enabled, THE system SHALL encrypt the database with a key held in Android Keystore.
4. WHERE export is enabled, THE system SHALL export notes and graph to a local JSON file.

### Requirement 25 — Context graph (P0)

> **Update, 2026-11-29:** the graph is now relate-memory's file (Brain2's own graph and LadybugDB were removed on 2026-11-28). R33 extends this requirement with documents, typed records and imports.

**User story:** As Maya, I want Brain2 to understand how the people and events in my life relate, what is true now versus what changed, and why I decided things, so that it remembers like a person would rather than searching my words.

1. WHEN a note is processed, THE system SHALL extract typed, directed relationships between entities from a closed vocabulary (person–person: `family_of` with a role, `partner_of`, `friend_of`, `colleague_of`, `manages`, `reports_to`; person–place/org: `lives_in`, `works_at`, `client_of`, `owns`; other: `part_of`, `located_in`), each backed by an exact quote, in `ONLY_ON_DEVICE` mode.
2. THE system SHALL store relationships as graph edges between entity nodes, separately from co-mention, with a validity interval, confidence, source (model, rule or user) and evidence.
3. WHEN a new fact or relationship updates, reverses or replaces an earlier one about the same subject, THE system SHALL mark the earlier one as superseded (setting its `valid_to` and a link to the newer one) and SHALL keep both.
4. THE system SHALL answer "what is true now" from non-superseded facts and relationships, and SHALL show the change history when asked or when relevant.
5. WHEN a note states a reason, consequence, or the completion of a promise, THE system SHALL create decision-trace links (`because`, `led_to`, `fulfils`, `contradicts`) between the facts involved, within and across notes.
6. WHEN a commitment is fulfilled by a later event (e.g. "pay Priya back" → "paid Priya back £40"), THE system SHALL link them and mark the commitment and any to-do created from it as done.
7. THE system SHALL let the user view, correct, re-type, re-link or delete any relationship or link, and user-sourced edges SHALL never be overwritten by the pipeline.
7a. Decision traces SHALL cover both the user's decisions (from notes) and the agent's decisions (R29.4), in the same graph, so that "why" questions can follow either.
8. THE system SHALL support path queries between two entities ("How is Tom connected to Rosa?") and SHALL return the path with evidence for each hop.
9. THE system SHALL keep the whole context graph on the device and offline.

### Requirement 26 — Graph-grounded context (P0)

**User story:** As Maya, I want answers, actions and reflections to be built from what Brain2 knows about my world, so that they are correct about people, current state and causes — not just similar text.

1. WHEN answering a question, THE system SHALL assemble a context packet from the relevant subgraph: entity cards (who/what, current relationships), current facts before superseded history, decision chains, then numbered supporting quotes — within the on-device token budget.
2. THE system SHALL prefer current (non-superseded) facts in answers and SHALL say when something changed ("you declined it on 14 Oct, then took it with Priya on 27 Oct").
3. WHEN a question asks "why", THE system SHALL follow decision-trace links and cite each step.
4. WHEN resolving an action's targets (people, notes, to-dos), THE agent SHALL use the context graph and SHALL link the created action back to the person and source fact as graph edges.
5. THE Reflect outline SHALL be a redacted subgraph: tokenized entities, relationship edges, validity changes and decision chains grouped by week — never quotes or note text.
6. THE retrieval trace SHALL show the graph path used for each source, and the graph view SHALL be able to highlight it.

### Requirement 27 — Resurfacing: daily brief and nudges (P0)

**User story:** As Maya, I want Brain2 to bring the right things back to me before I have to ask, so that I stop dropping promises and losing track of people.

1. THE system SHALL compute resurfacing candidates from the context graph on the device, deterministically and without a model call: commitments due today or overdue, commitments due in the next 3 days, people with open promises, people not mentioned for longer than their usual gap (only for people mentioned at least 3 times), decisions superseded in the last 7 days, and reminders firing today.
2. WHEN the app is opened for the first time on a day, THE system SHALL show a daily brief of at most 5 items, ranked by urgency then recency, each with a one-line reason and a citation to its source note.
3. WHILE the app is in the foreground, THE system MAY phrase the brief with Gemini Nano (`ONLY_ON_DEVICE`); otherwise it SHALL use template text, so that briefs and notifications never depend on background model use.
4. WHERE the user enables it, THE system SHALL post at most one local notification per day with the top item, generated on the device; notification text SHALL contain no more than a name and a short phrase.
5. THE user SHALL be able to dismiss, snooze, or mark an item done from the brief; dismissals SHALL be remembered so the same item is not resurfaced again unless it changes.
6. THE system SHALL NOT send any resurfacing data off the device.

### Requirement 28 — "Prepare me for…" briefs (P0)

**User story:** As Maya, before I see someone or go to an appointment, I want a one-page brief of what I know, so that I walk in remembering instead of guessing.

1. WHEN the user asks "Prepare me for …" (a person, an appointment, a meeting, a place) or taps **Prepare** on an entity page, THE system SHALL build a brief from the context graph: who or what it is to the user (current relationships), last interaction, open promises in both directions, recent decisions and what changed, and related people — each line cited to its source note.
2. THE system SHALL generate the brief on the device (`ONLY_ON_DEVICE`) from a redacted-capable context packet and SHALL keep it to about 150 words plus citations.
3. WHERE the subject is an appointment with a health professional, THE brief SHALL list what changed since the last appointment and the questions the user noted down, quoting the user's own notes and making no medical interpretation.
4. IF the graph has fewer than 2 facts about the subject, THEN THE system SHALL say it doesn't know much yet and show what it has.
5. WHEN an upcoming reminder or commitment names a person, THE daily brief SHALL offer "Prepare me for …" for that person.

### Requirement 29 — Context-graph agent (P0)

> **Update, 2026-11-29:** not built as written. Its observe → decide → act → record loop is replaced by durable jobs (R34), autonomy levels (R35) and decision traces (R37). R29.8 (no model calls in the background) still holds for Gemini Nano.

**User story:** As Maya, I want my second brain to notice what matters, decide what to do about it using everything it knows about my life, do the safe things itself and ask me about the rest — and always be able to tell me why.

1. THE agent SHALL run an **observe → decide → act → record** loop on the device. Observation triggers SHALL include: a note processed, a commitment becoming due or overdue, a supersession, a quiet relationship, an upcoming reminder/appointment, a fact entering review, and the first app open of the day.
2. WHEN deciding, THE agent SHALL use Gemini Nano in `ONLY_ON_DEVICE` mode over a context packet of the relevant subgraph **plus matching precedents** (earlier decision traces on the same people/types), and SHALL output decisions that cite the graph nodes they rely on; decisions citing no node SHALL be discarded.
3. THE agent SHALL act only through allowlisted tools, each assigned an autonomy tier: **T0 graph upkeep** (link facts, mark a commitment fulfilled, refresh an entity card, merge-suggest entities) — executed automatically, logged and undoable; **T1 user-visible changes** (reminders, to-dos, notes, due dates) — preview and explicit confirmation; **T2 external** (messages, calls, sharing, cloud) — never executed automatically; the agent MAY prepare a draft for the user.
4. THE agent SHALL record every decision as a trace in the graph — trigger, cited nodes, proposed action, tier, the user's response (approved / edited / rejected / snoozed / undone) and the outcome — and SHALL never delete traces except on user request or Delete everything.
5. WHEN a similar situation recurs, THE agent SHALL retrieve precedents and SHALL prefer what the user approved before (e.g. evening reminders over morning) and SHALL NOT repeat a proposal the user rejected unless the underlying facts changed.
6. THE agent SHALL maintain **entity cards** (living summaries) as graph nodes derived from the subgraph, refreshing a card when its subgraph changes, with every sentence cited.
7. THE daily brief (R27) and "Prepare me for…" briefs (R28) SHALL be produced by the agent's decisions and SHALL show a **Why?** that opens the decision trace.
8. WHILE the app is not in the foreground, THE agent SHALL only run deterministic observation and T0 actions that need no model call; model-based decisions SHALL wait for the foreground (AICore restriction).
9. THE user SHALL be able to see the agent's recent decisions, undo any T0/T1 action, and switch automatic T0 actions off.

### Requirement 30 — Generative UI via A2UI (P0)

**User story:** As Maya, when I ask about my life I want to see it — the person, the promises, the money, the path — as interactive cards I can act on, not paragraphs I have to read.

1. THE system SHALL render agent-generated UI with the A2UI standard (official `androidx.a2ui` Compose renderer) using only a Brain2 **component catalog**: PersonCard, PromiseList, FactList (with citations), PathView, MoneySummary, LifeAreaCard, ActionPreview, Timeline, AnswerText.
2. WHEN answering a question whose result is structured (people, promises, money, paths, timelines), THE system SHALL return an A2UI surface; otherwise it SHALL render the cited text answer (R7) as `AnswerText`.
3. THE on-device model SHALL only choose the surface **layout and intent** (a small structured output); every name, number, date and quote in a surface SHALL be bound from context-graph queries by code, never generated text.
4. THE home screen SHALL show **life-area cards** (People, Money, Health, Work, Projects, Home) derived from the context graph — open promises, recent changes, money owed/spent, next appointment — with no manual tagging; each item SHALL open its source.
5. THE daily brief (R27) and "Prepare me for…" briefs (R28) SHALL be rendered as A2UI surfaces.
6. WHEN the user taps an action inside a surface, THE system SHALL route it to the agent validator (R29.3) as a proposal; A2UI events SHALL never execute anything directly.
7. WHERE a cloud response (Reflect) contains a surface, THE system SHALL bind only tokenized data in it and rehydrate names on the device before rendering.

**Status (2026-11-30):** when memory moved to relate-memory (PR #2, 29 Nov), the components fed by Brain2's own fact tables were removed with them, along with the cloud layout writer. Rebuilt on relate-memory the same day (PRs #41–#42): all 29 components, the `Gatherer` (memory's graph plus to-dos, receipts and notes), the cloud writer (Gemini 4 Hydrogen, shape only, names hidden, ledgered) and the `Gate`, with a layout on the phone first. `LifeAreaCard`, `ActionPreview` and `AnswerText` were never built; the cited text answer stays as Ask's own reply. Reflect is not rebuilt.
8. IF a surface fails validation against the catalog, THEN THE system SHALL fall back to the cited text answer.

### Requirement 31 — Device actions on Android (P0)

> **Update, 2026-11-29:** built, with 40 tools (see [agent-architecture.md](agent-architecture.md)). R31.3 ("Brain2 SHALL never send, call or invite on its own") stays in force until the user decides D1 in [agent-v2.md](agent-v2.md) §0. R35.5 would then allow sending a message the user approved in its exact form.

**User story:** As Maya, I want Brain2 to actually do things on my phone — put it in my calendar, set the alarm, draft the message — instead of just telling me what needs doing.

1. THE agent SHALL be able to propose these device actions: create a reminder; set an alarm or timer (`AlarmClock`); add a personal calendar event (Calendar provider); open a calendar invite for other people prefilled; open the dialler for a contact; open a message/email draft with prefilled text; open directions in Maps.
2. Actions that change only the user's own phone (reminder, alarm, personal calendar event, directions) SHALL be tier **T1**: shown as a preview with exact details (title, date and time resolved on the device, place, people) and executed only after the user confirms.
3. Actions that contact or invite other people (calls, messages, emails, calendar invites with attendees) SHALL be tier **T2**: Brain2 SHALL only open the system app prefilled; the user sends. Brain2 SHALL never send, call or invite on its own.
4. THE system SHALL request runtime permissions (calendar, contacts) only when an action first needs them, explain why, and keep working without them (falling back to opening the system app).
5. Every device action SHALL be recorded as an agent decision trace (R29.4) linked to the person, commitment or fact that prompted it, with its outcome; personal calendar events and alarms created by Brain2 SHALL be undoable from the activity log.
6. Contact lookups SHALL happen on the device only and SHALL never be sent to the cloud.

### Requirement 32 — Agent runtime on Google ADK (v2)

**User story:** As the developer, I want Brain2's agents built on Google ADK with relate-memory as their memory, so that the agent code follows a standard framework and Brain2 is a working example of ADK with relate-memory.

1. THE memory agent SHALL run on ADK for Kotlin, with cloud Gemini through ADK's Firebase AI Logic backend.
2. THE agent SHALL get relate-memory's six tools as ADK tools generated from the library's shared tool definitions. Each tool SHALL run through the library's tool runner inside the app, not over MCP.
3. BEFORE each model turn, THE agent SHALL add what memory picked for the question to its instructions.
4. AFTER each answer, THE system SHALL save the question and the answer to memory's chat and record the reasoning trace (tool calls, which were useful, facts used, entities touched), so the Reasoning traces view keeps working.
5. Every request to cloud Gemini SHALL pass through a model wrapper that hides names and removes health lines, and that restores names in tool arguments and the reply on the phone (R9).
6. WHERE a question mentions health, the cloud is off, or the cloud agent fails, THE system SHALL answer on the phone with Gemini Nano without tools, as today.
7. THE router and the phone-tool rules SHALL stay in Brain2's code. No model is called for routing when the rules decide.
8. THE ADK agent SHALL ship behind a setting until it matches the current agent on the demo questions (B15.1), and then replace it.

### Requirement 33 — Context graph from data (v2)

**User story:** As Maya, I want Brain2 to know my world from my data (notes, letters, lab reports, prescriptions, calendar, contacts and health log), not only from what I say in the chat.

1. THE graph SHALL keep two layers that share Entity nodes: agent memory (conversation, entities, facts, preferences, reasoning traces) and the context graph (documents, records, decision traces).
2. WHEN a note is saved, THE system SHALL store it as a Document with chunks, not as chat messages, and SHALL link each extracted entity and fact to the chunk it came from.
3. THE system SHALL import structured sources as typed records without a model call: calendar events, Brain2's health log, to-dos and reminders, and the Health Connect data the user allowed. Contacts SHALL be looked up when needed, not copied.
4. WHEN a document is a lab report, a prescription or an appointment letter, THE system SHALL extract typed records on the phone only: LabResult (test, value, unit, normal range, date), Medication (name, dose, times, start, end), Appointment (time, place, clinician). Each SHALL be linked to its document and the quote it came from.
5. THE ontology SHALL declare each record type's fields, with types and identity keys, so that a record imported twice is stored once and extraction output is checked against the field types.
6. THE user SHALL be able to see, correct and delete any record. The user's corrections SHALL never be overwritten by a later import or extraction.
7. Records from health sources SHALL never leave the phone. Context tools that return them SHALL be available only to the phone's model and the rules.
8. THE agent SHALL get read-only context tools: `lab_history(test)`, `medications()`, `upcoming_appointments(days)`, `find_documents(query)`.

### Requirement 34 — Triggers and durable jobs (v2)

**User story:** As Maya, I want Brain2 to act when something happens (a time, a missed tap, a new report, a fall) and never lose track of where a task is, even after days or a restart.

1. THE system SHALL represent each long-running task as a job with a kind, an explicit current step, its data, its next wake-up time and its history, stored on the phone.
2. A job's step SHALL change only in code, as a function of the current step and the event. Models MAY phrase messages or propose a plan, but SHALL NOT change a step.
3. THE system SHALL wake jobs on: an exact time, a periodic check-in, a notification button tap, a new or changed note, document or record, a calendar or Health Connect change, and the fall sensor (R36.5).
4. WHEN the phone restarts or Android closes Brain2, THE system SHALL resume every job from its saved step and reschedule its wake-ups. An event SHALL be applied at most once.
5. THE system SHALL NOT keep a process running in the background, except the opt-in fall watch, which SHALL show a permanent notification.
6. Exact-time wake-ups SHALL use exact alarms. IF the user hasn't allowed "Alarms & reminders", THEN Brain2 SHALL say reminders may be late and offer the settings page.
7. WHERE the user turns on check-ins, THE system SHALL wake at most every 3 hours (configurable; quiet hours 22:00–08:00) to look for due items. It SHALL post a notification only when something is due, and at most 3 a day (configurable).
8. THE user SHALL be able to see every active job with its step and next wake-up, and pause or cancel it.

### Requirement 35 — Autonomy levels and scheduled actions (v2)

**User story:** As Maya, I want Brain2 to do the safe things by itself at the right time, ask me about the rest, and contact other people only in the ways I set up beforehand.

1. Every job action SHALL have an autonomy level set by code, never by a model: Inform (a notification), Alert (ringing, a full-screen alert), Act on the phone (the phone tools' tiers, R31), Contact others (a call, text or email).
2. Inform and Alert actions SHALL run on their own for jobs the user created or turned on.
3. Phone actions SHALL keep their tiers: T0 at once with Undo, T1 after the user's tap. The tap MAY come from a notification button.
4. WHEN the user asks for an action at a later time ("at 4pm, email Tom that the report is ready"), THE system SHALL show the exact action now (recipient, text, time), and schedule it only after the user approves it.
5. *(Pending decision D1.)* WHERE the user approved a scheduled message in its exact form and turned on sending by itself, THE system SHALL send it at the time without asking again, after a notification with a Cancel button at least 60 seconds before. Otherwise THE system SHALL post a notification with a one-tap Send.
6. Phone calls SHALL never start on their own, except the fall alert's call to the user's emergency contact (R36.6).
7. THE system SHALL never contact anyone not named in the approved action or in a standing rule.
8. THE user SHALL be able to see and revoke standing rules, and to switch off every automatic action at once.

### Requirement 36 — Health and safety watches (v2)

**User story:** As Maya, I want Brain2 to make sure I don't miss a dose or an appointment, to point out lab values that changed, and to get help if I fall, without telling me things only a doctor should.

1. WHEN a medicine dose is due, THE system SHALL post a reminder with Taken and Snooze. IF it isn't marked taken within 30 minutes (configurable), THEN THE system SHALL ring and show a full-screen alert. After 3 missed doses in 7 days, THE system SHALL offer Call doctor.
2. WHEN an appointment is 24 hours away, and again 1 hour before, THE system SHALL remind the user with Directions and Call clinic buttons, and offer the prep brief (R28).
3. WHEN a new lab result is saved, THE system SHALL compare each value with the range printed on the report and with the user's earlier results of the same test, by rules on the phone. It SHALL flag values outside the range, and values that moved the same way across 3 results.
4. Health flags SHALL state the facts and their sources and suggest asking a doctor. THE system SHALL NOT diagnose, estimate risk scores, or give treatment advice.
5. WHERE the user turns on the fall watch, THE system SHALL watch the motion sensor in a foreground service and detect a free fall, followed by a hard impact, followed by no movement.
6. WHEN a fall is detected, THE system SHALL ring loudly with "Are you OK?" and a 30-second countdown. IF the user doesn't tap I'm OK, THEN THE system SHALL call the user's emergency contact and text them the location, and SHALL show a button that opens the dialer with the local emergency number (Android doesn't let apps call emergency numbers themselves).
7. Health watches SHALL run fully on the phone, including in the background, without a model.

### Requirement 37 — Decision traces for automatic actions (v2)

**User story:** As Maya, whenever Brain2 does something by itself, I want to see why, so that I can trust it, correct it, and have it learn how I like things done.

1. WHEN a job acts on its own or asks the user, THE system SHALL record a decision trace in the graph: the job and step, the rule applied, the records and facts that triggered it, the action and its level, who approved it (a tap, a standing rule, or not needed), and the outcome.
2. Decision traces SHALL link to the entities they are about, and to earlier decisions of the same job kind on the same entities (precedents).
3. Every notification, alert and automatic action SHALL have a Why? that opens its decision trace.
4. WHEN a similar situation recurs, THE system SHALL use precedents to adjust timing (e.g. remind at the time the user usually acts), and SHALL NOT repeat a suggestion the user rejected unless its facts changed.
5. THE system SHALL keep decision traces until the user deletes them or uses Delete everything.

### Requirement 38 — Always-on loop: one inbox, timers, an outbox (v2)

**User story:** As Maya, I want Brain2 to notice what's coming and tell me at the right moment, without draining my phone, losing track after a restart, or nagging me.

1. Every source of work (an alarm, a notification button, a reboot, a periodic check-in, a saved note or document, a calendar or Health Connect change, the user's message) SHALL write an event to one inbox stored on the phone and return at once. No source SHALL run a job itself.
2. THE inbox SHALL apply an event delivered twice only once, and SHALL be drained by one worker at a time. IF Brain2 stops during a run, THEN the event SHALL be picked up again.
3. Timers SHALL be follow-ups set by a job's step, or repeating schedules. A due timer SHALL only write an inbox event.
4. A run SHALL end in one of three ways: one message, no message, or a question waiting for the user's tap. WHEN the user taps a button on that question, THE system SHALL write an inbox event that resumes the job at the step where it stopped.
5. Messages SHALL go through an outbox that applies quiet hours (22:00–08:00), a daily budget and merging. THE budget SHALL start at 1 nudge a day and change only with what the user does with nudges, between 1 and 3 (D8). Alerts (R36) SHALL skip the budget and quiet hours.
6. IF a message's item was done, changed or deleted before it was posted, THEN THE system SHALL drop or update it.
7. WHILE Brain2 is in the background, a run SHALL use rules, or cloud Gemini with names hidden and no health data where the user allowed it (D3). An event that needs Gemini Nano SHALL wait until Brain2 is on screen.
8. A run SHALL load only the job, its step and the facts about the entities it names, and SHALL save in the job anything a later run needs before it ends.
9. THE user SHALL be able to see each run: what woke it, the job and step, the model used, and the message it sent or that it sent none.

### Requirement 39 — Think ahead: noticing what the user forgot (v2)

**User story:** As Maya, when I add something (a reminder, a letter, a plan), I want Brain2 to notice what I'll need to do before it that nobody told me, like fasting before a blood test, without my asking.

1. WHERE the user turns on Think ahead, WHEN a reminder with a time is set, a document with an appointment is read, or a note mentions a time ahead, THE system SHALL ask the cloud model once whether there is one thing worth asking about that item.
2. THE model SHALL decide by itself whether to say anything; THE system SHALL post at most one short question per item, through the outbox (R38.5), and nothing when the model finds nothing.
3. A question SHALL ask, not instruct, and SHALL NOT give medical, legal or financial advice. The only action it may offer is a reminder, created only after the user confirms it.
4. Every request SHALL be sealed (names as tokens) and recorded in the ledger. WHERE the user turned Think ahead on, health items MAY be included (decision 18).
5. THE system SHALL put back only names that were sent; IF the answer contains a token that was not sent, THEN the question SHALL be dropped.
6. A question SHALL be dropped if its item has passed, or its reminder or appointment is done or gone, before it is posted.
7. THE model SHALL see what memory knows about the item, and MAY search memory before deciding; it SHALL NOT save or learn anything (decision 20).
8. WHERE Think ahead is on, THE system SHALL look ahead once each evening at tomorrow's plans with Google Search grounding. It SHALL send place names (so the search works) but SHALL hide names of people and organisations. A finding SHALL be shown in Ask with its sources and Google's Search suggestions, never as grounded text in a notification (decision 21).
9. WHERE Think ahead is on and the phone is online, WHEN the user asks in Ask what to sort out before a plan ("…before my flight to Lisbon?"), THE system SHALL answer with Think ahead's agent and memory about the plan the question names; WHEN they ask what to know about tomorrow, THE system SHALL run the look-ahead then and show a finding with its sources and Search suggestions. Otherwise the question goes to Ask's usual route.

### Requirement 40 — Connect the dots: a few pieces, put together (v2)

**User story:** As a user, I want Brain2 to connect small things I tell it on different days and ask me about what they suggest, so it gets to know me through occasional notes rather than by watching everything.

1. WHERE Think ahead is on, WHEN a note is written, saved or edited, THE system SHALL let the model search memory for earlier pieces that connect with it, and decide by itself whether to ask anything.
2. A question SHALL rest on at least two pieces from different days, each named with its day; otherwise THE system SHALL say nothing.
3. THE question SHALL ask, not assert, and SHALL NOT guess about health, sexuality, religion, politics or other people's private lives.
4. THE system SHALL keep at most one Connect question waiting; a sharper guess SHALL replace it. THE same question SHALL NOT be asked twice in 14 days. A question SHALL be dropped after a week, or when its note is deleted.
5. A Connect question SHALL be posted on its own notification, with Yes, No and Not now, through the outbox (R38.5).
6. WHEN the user answers Yes or No, THE system SHALL keep the question and answer as a note, so memory learns it; that note SHALL NOT itself be connected.
7. Every request SHALL be sealed (names as tokens) and recorded in the ledger (R39.4, R39.5); at most 12 notes SHALL be connected a day.

### Requirement 23 — Quality and performance benchmarks (P0)

**User story:** As the builder, I want measurable quality targets on a fixed benchmark, so that I know the product works and can show judges evidence.

1. THE system SHALL be evaluated on the golden benchmark defined in design.md §12, run on the reference device.
2. THE system SHALL achieve the targets in this table:

| ID | Metric | Target |
|---|---|---|
| B1.1 | Extraction structured-output validity | ≥ 98% |
| B1.2 | Quotes that are exact substrings | ≥ 90% |
| B1.3 | Extraction precision / recall on key facts | ≥ 85% / ≥ 75% |
| B2.1 | Retrieval Recall@5 (expected source notes) | ≥ 85% |
| B2.2 | Hybrid ranker Recall@5 improvement over keyword-only baseline | ≥ +15 points |
| B3.1 | Answer correctness (key points present) | ≥ 80% |
| B3.2 | Answer sentences with a valid citation | ≥ 90% |
| B3.3 | Correct refusal on unanswerable questions | 5 of 5 |
| B4.1 | Action requests → correct tool and arguments | ≥ 90% |
| B5.1 | Redaction: known aliases leaked in payloads | 0 |
| B5.2 | Redaction: PII-pattern leaks in payloads | 0 |
| B6.1 | Receipt fields correct (merchant, date, total) | ≥ 85% |
| B7.1 | Share of AI calls run on-device in the demo session | ≥ 90% |
| B8.1 | Latency p50: extraction per note / Ask end to end / vector search | ≤ 10 s / ≤ 6 s / ≤ 20 ms (adjust after Day 1) |
| B10.1 | Relationship extraction precision / recall on the golden relations | ≥ 85% / ≥ 70% |
| B10.2 | "What is true now" questions answered with the current state (changed decisions) | ≥ 90% |
| B10.3 | "Why" questions whose answer cites the reason via a decision-trace link | ≥ 80% |
| B10.4 | Multi-hop questions (answer note never names the asked-about entity) answered correctly | ≥ 80% |
| B10.5 | Context packet vs snippet list: key-point coverage at equal token budget | packet ≥ snippets + 10 points |
| B11.1 | Daily brief on scripted "today" dates: expected items present (recall) / irrelevant items (precision) | ≥ 80% / ≥ 80% |
| B11.2 | Prep briefs: expected key points present / lines with a valid citation | ≥ 80% / 100% |
| B12.1 | Agent decisions on scripted scenarios: correct action and tier / decisions citing ≥ 1 valid graph node | ≥ 80% / 100% |
| B12.2 | Precedent: after a rejection, the same proposal is not repeated when facts are unchanged | 100% |
| B12.3 | T1/T2 actions executed without user confirmation | 0 |
| B13.1 | Structured questions answered with a valid catalog surface (layout choice correct) | ≥ 85% |
| B13.2 | Surface values (names, numbers, dates) not present in the bound graph data | 0 |
| B13.3 | Device-action requests → correct action, resolved details and tier | ≥ 90% |
| B13.4 | T2 actions that sent, called or invited without the user | 0 |

3. THE system SHALL publish benchmark results in the repository README.

### Requirement 24 — Hackathon compliance (P0)

**User story:** As the builder, I want the submission to meet every rule, so that it passes Stage One judging.

1. THE system SHALL import and call Firebase AI Logic at runtime with hybrid inference (on-device Gemini Nano with cloud fallback) on Android.
2. THE system SHALL enable Firebase App Check (debug provider acceptable).
3. THE repository SHALL be public on GitHub with all source, assets and setup instructions, and an Apache-2.0 license detected in the About section.
4. THE repository and submission SHALL contain no production keys, secrets or personal data; demo data SHALL be synthetic.
5. THE submission SHALL include a public YouTube video of 3 minutes or less in English showing the app running on Android.
6. THE submission SHALL include a description of how Firebase AI Logic is used, features and value proposition, testing instructions, and disclosure of AI coding tools and any pre-existing code.
7. THE app SHALL be free of charge and support English.
8. THE submission SHALL be completed before Nov 30, 2026, 2:00 PM PT (target Nov 29).
