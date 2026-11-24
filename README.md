<p align="center"><img src="docs/logo/brain2-logo.png" width="140" alt="Brain2 logo: b2"></p>

# Brain2 — Your memory, connected. Only on your phone.

**Brain2 is a private second brain for Android: it decides with you, and shows why.** Speak, type, share or photograph anything, with no titles, folders or tags. On-device models — **Qwen3.5-4B on the Snapdragon NPU** (Qualcomm GenieX) and **Cactus Needle** — organise it into a **context graph** stored only on the device, in an embedded **[Relate by Neo4j](https://relatedb.ai)** database. That graph holds:

- who is who: typed relationships, like "Rosa is Daniel's sister";
- what is true now, and what it replaced;
- why you decided things, and which promises you fulfilled.

Every fact is backed by an exact quote from your own note.

Brain2 then brings things back to you. A daily brief surfaces what's due and what changed. Ask anything and get a cited answer, plus a screen composed for that question on the phone (or, if you add your own cloud key, by a cloud model that sees only the *shape* of your data, never its content). When you want something done (a reminder, a calendar event, a note, an expense), the screen becomes a form you edit and confirm.

Brain2 also **controls the phone** when you talk to it: "turn on the flashlight", "set an alarm for 6:30", "what's on my calendar tomorrow?", "text Daniel I'm running late". A router on the phone sends each message to the right agent: device, memory, notes and to-dos, or general questions.

Raw text never leaves the phone. The cloud only ever sees redacted text, or no content at all.

Built for the **Relate by Neo4j Hackathon 2026** ("Context, Connected"). Android, Apache-2.0, GitHub topic `relate`.

## Built on Relate by Neo4j

Brain2's memory is a graph, and the graph lives where the memory is private: **on the phone, inside the app**. That is
what Relate is for: an embedded Cypher database that runs in-process, with no server, as a single file.

**What's new for this hackathon**

1. **Relate on Android.** Relate ships no Android build, so Brain2 brings it there. The Rust engine (`relate-ffi`)
   cross-compiles for `arm64-v8a` with cargo-ndk and **no engine changes** (`scripts/build-relate-android.sh`).
   Relate's own Java client then works from Kotlin with JNA's Android AAR and one 19-line patch so it loads the library
   from the APK (`third_party/relate/android-nativeloader.patch`, also proposed upstream).
2. **The context graph runs on Relate.** Every note is synced to the graph in **one Relate transaction** (facts,
   people and edges land together or not at all). Identity is enforced by Relate **uniqueness constraints**, lookups by
   indexes, and the Brain2 Life Ontology's domain × range rules by a single write-time guard. Queries are Neo4j Cypher:
   `shortestPath` for "how is Tom connected to Rosa?", multi-hop patterns for "everything around Daniel".
3. **Your brain is one file.** The live graph is a single-file Relate bundle (`brain2.rl`). **You → Export my brain**
   checkpoints it, copies it, stamps the copy through Relate (and adds note text only if you tick it), and hands it to
   the Android share sheet. Nothing is uploaded by the app.
4. **Your brain on your laptop, offline.** The exported file opens with the `relate` CLI, or with
   `relate serve --mcp stdio --read-only`, so Claude Desktop (or any MCP client) can answer "why did I turn down the
   Leeds job?" with your own words, and cannot change anything. See [`docs/brain-on-laptop.md`](docs/brain-on-laptop.md).

**Measured on the phone** (realme GT 7 Pro, same 40 notes; details in
[`bench/results/relate/relate-on-android.md`](bench/results/relate/relate-on-android.md)): the graph was rebuilt into Relate from the
on-device record in **1.2 s** (no note re-extracted) as one **212 KB file**; every edge stays inside the ontology (0 violations), the two-hop neighbourhood takes **19.5 ms** and the Tom → Rosa path **3 ms**.

---

## Contents

- [Built on Relate by Neo4j](#built-on-relate-by-neo4j)
- [Why](#why)
- [A tour of the app](#a-tour-of-the-app)
- [Talking to Brain2: four agents, one assistant](#talking-to-brain2-four-agents-one-assistant)
- [Generative UI: the component catalog](#generative-ui-the-component-catalog)
- [Where each model runs](#where-each-model-runs)
- [Architecture](#architecture)
- [Design system](#design-system)
- [Benchmarks](#benchmarks-reference-device-synthetic-data)
- [Privacy model and honest limits](#privacy-model-and-honest-limits)
- [Setup](#setup)
- [Project layout](#project-layout)
- [Status](#status)
- [Disclosure](#disclosure)

## Why

> **Meet Maya** *(a persona — all demo data is synthetic)*. She's 31, a graphic designer in Brighton, and she has epilepsy. After a seizure she loses time. A man at the café says "good to see you again" and she has no idea who he is. A friend asks if she paid her back. Every three months her neurologist asks what changed — and Maya guesses.
> She won't upload her diary to an AI app: it holds her diagnosis, her friends' secrets, her money, her work. So the gaps stay gaps.
> **Brain2 remembers it for her — on her phone only.**

Second-brain templates make you the librarian: you file, tag and link every page yourself, and the knowledge just sits there. **Brain2 is the librarian, and the assistant.**

| Second brain | What Brain2 does | How |
|---|---|---|
| **Capture** | Anything, in seconds, with no organising | Text, voice (on-device speech-to-text), share sheet (text, images, PDFs), photos and documents (on-device OCR + Qwen on the NPU) |
| **Organise** | Turns notes into a context graph automatically | The on-device model proposes facts, people and typed relationships (grammar-constrained JSON); code checks every one against the exact quote and the **Brain2 Life Ontology**; Relate by Neo4j (Cypher) stores it |
| **Distil** | Knows what's true now, what changed, why, and what was fulfilled | Supersession (`valid_to` + `supersedes` links), decision traces (`because`, `led_to`, `fulfils`), daily brief |
| **Express** | Answers and acts | Cited answers; generated screens (A2UI) with cards, charts, tables and **forms**; reminders and calendar events you confirm; everything audited and undoable |

## A tour of the app

Brain2 has four tabs in a floating bottom bar (**Home · Notes · Memory · You**) and a round **mascot button** beside it that opens the assistant from anywhere. The mascot is Brain2's face throughout: on Home, in the assistant, and next to every answer.

### Home

- **Greeting and date**, with two round buttons: *What left this phone* (the privacy ledger) and a menu (to-dos and activity, Reflect, demo memory, model lab).
- **Ask Brain2 card**: tap it to open the assistant, or tap the blue mic to speak a note. It shows how many memories are on the phone, or how many notes are still being organised.
- **Quick capture**: *Write a note*, *Add a photo*, *Speak*.
- **Today**: the daily brief, as one card per item. Each card has a coloured icon for its kind (overdue, due soon, what changed, promise fulfilled, someone you haven't mentioned in a while), the reason it is there, and **Done** / **Later** buttons. The brief is built by deterministic rules over the context graph, not by a model.
- **Recent notes**, with *View all*.

### The assistant

- Opens on a pastel hero with the animated mascot: "What should we remember today?", plus suggestion chips built from your own memory (people, to-dos, money, plans).
- **You** type, tap the mic and speak (on-device speech recognition, nothing leaves the phone), or add a photo. Your messages appear in black bubbles on the right.
- **Each message goes to the right agent** (see [below](#talking-to-brain2-four-agents-one-assistant)): phone actions, notes and to-dos, questions about your life, or general questions.
- **Brain2** answers on the left in white cards:
  1. a **screen designed for the question** (see the [catalog](#generative-ui-the-component-catalog)): the on-device screen appears at once, and the cloud-written one replaces it about 2 s later;
  2. a **cited reply**, where every `[n]` opens the exact note;
  3. **Looked at**: the notes it used. A meta line says where the answer was made ("Answered on this phone").
- Requests to act ("Remind me to call Daniel tomorrow at 6") become **forms**. Nothing happens until you confirm; reminders are audited and can be undone, and calendar events open in your calendar app for you to save.
- A conversation keeps its history until you start a new one (the round refresh button).


### Talking to Brain2: four agents, one assistant

Every message first goes to a **router** on the phone. Rules decide most messages instantly; Cactus Needle decides the rest in ~0.2 s, and only when it isn't confident does Qwen on the NPU decide. The router sends each message to one agent:

| Agent | Handles | Example | Runs on |
|---|---|---|---|
| **Device** | Doing things on the phone | "Turn on the flashlight", "Set an alarm for 6:30", "Text Daniel I'm running late" | Rules, Cactus Needle, or Qwen on the NPU; the cloud model only if you tap for it |
| **Brain2 actions** | Notes and to-dos | "Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced" | Cactus Needle, or Qwen on the NPU |
| **Memory** | Questions about your own life | "Why did I turn down the Leeds job?" | The context graph (Relate) + Qwen on the NPU |
| **General** | Everything else | "What's the capital of Peru?", "Translate good morning into Spanish" | Qwen on the NPU; the cloud model only if you tap "Ask the cloud model". It never sees your notes. |

**What the device agent can do: 20 phone tools.**
- **Instant:** flashlight on/off, timer, show alarms, read the calendar for a day, find free time.
- **Maps and settings:** show a place, directions (driving, walking, cycling, transit), Wi-Fi and other settings panels.
- **Media and apps:** play/pause/skip, volume, open an app by name, take a photo (it becomes a note).
- **Changes your phone:** an alarm, a calendar event.
- **Involves other people:** a new contact, a call, a text message, an email.

**How it stays safe:**
- **Three tiers.**
  - Harmless or read-only actions run at once, with **Undo** where Android allows it (the flashlight, the volume).
  - Alarms and calendar events show the exact details first and need **one tap**.
  - Calls, texts, emails and new contacts open the app **prefilled, and you send**. Brain2 never sends, calls or invites on its own.
- **Model proposes, code verifies.**
  - Models copy phrases ("tomorrow at 1pm"); the phone resolves dates and durations.
  - If something is missing, Brain2 asks one short question instead of guessing ("What time should the alarm ring?"). Your short reply finishes the request.
  - An alarm for a later day becomes a Brain2 reminder, because Android alarms only ring at the next occurrence of a time. The card says so.
- **Permissions only when needed,** with the reason: calendar to add or read events, contacts to find a number. Calendar and contacts are read on the phone and never sent anywhere. If you say no, Brain2 opens the system app instead.
- **Every action is in the Activity log** with what was understood, by which engine, and Undo where possible.

**How a command is understood (cheapest and most private first):**
1. **Rules**: about 60 phrasings for flashlight, timers, alarms, calendar, calls, texts, email, maps, settings, media, volume and apps. Instant, no model.
2. **Cactus Needle 3** (Apache-2.0, ~35 MB, CPU, ~0.2 s): real on-device function calling over all 20 phone tools. Every answer carries Cactus's **calibrated confidence**; Brain2 acts on it only at ≥ 0.7.
3. **Qwen3.5-4B on the NPU** when Needle isn't sure: grammar-constrained output (one tool, copied arguments).
4. **The cloud model (Fireworks, your own key)**, only when you tap "Try in the cloud". The request is redacted (names become tokens), sent with the same 20 tools in OpenAI function format, and listed in the privacy ledger.

"Turn on a light" means the phone's flashlight. Smart-home lights need the Google Home APIs (a Google hub and Matter devices) and are planned for later. 

### Notes and the note page

- **Notes** lists every note as a card, grouped by day: how it was captured (text, voice, photo, shared) with a coloured icon, the time, a title from its first sentence, the rest with Brain2's highlights, and a status ("3 remembered", "Organising on this phone", or "Couldn't organise · tap to retry").
- **The note page** has two tabs:
  - **Details**: a big title; property rows for date, how it was captured, the people, places and things in it, and status; then your full text with the exact phrases Brain2 relied on highlighted. Voice notes have a play button.
  - **What Brain2 learned**: each extracted fact as a card with its type (Event, Decision, Commitment, Purchase…), the date, the people in it, an *On-device* or *Cloud · redacted* badge, and a quick action such as *Remind me*. Uncertain facts ask **Keep** or **Forget**. Tap a fact to highlight its words in the note.
- Edit a note and Brain2 re-organises it. Notes can be moved to the trash.

### Documents and photos: keeping them, and finding them again

Receipts, clinic letters, prescriptions, tickets, bills and warranties are the things you need again at the worst moment. Brain2 keeps them, works out what each one is, and finds the right one when you ask.

**Keeping them**
- **Ways in:** take a photo, pick one from the gallery, **Add a document** (a PDF or a scan), or **share** images and PDFs from any app, one or several at a time.
- **Storage:** everything is copied into Brain2's private storage on the phone. Nothing is uploaded, and *Delete everything* removes it.
- **Reading:** every page is read on the phone. PDF pages are rendered with Android's PdfRenderer, then read with ML Kit text recognition, which is bundled and on-device.

**Working out what it is** (on the phone, at capture)
- **Rules first.** Weighted cue words decide the **type**: receipt, medical, prescription, ticket, invoice or bill, warranty, letter, ID, photo, or other.
- **Then Qwen on the NPU**, which reads the recognised text, fills in the shop or clinic, the total, the printed date and a one-line title. It decides the type only when the rules are unsure.
- **Appointments** a document mentions ("Blood test: Thursday 4 December 2026 at 9:15") are found by rules and resolved on the phone.
- **The details are stored in their own table,** and a caption line is added to the note, so the item is findable by meaning and by keywords. People, places and organisations in it join the memory graph as with any note.

**How the agent knows what to retrieve**

A request like "show me the receipt for the kettle" or "find my medical checkup letter" is split into three parts. Rules do the splitting, so there's no model call:

| Part | Example | Used for |
|---|---|---|
| **What** | *receipt* → receipts; *medical checkup letter* → medical letters and prescriptions; *photos*, *voice notes*, *documents* → those kinds | A filter: only items of that type are considered |
| **About** | *kettle*, *Argos*, *Okafor* | Ranking: words found in the item's text, title or shop |
| **When** | *last week*, *in October*, *yesterday*, *last 3 days* | A filter on the printed date (or the day it was saved) |

Within the filter, items are ranked by the content words, by Brain2's hybrid search (meaning, keywords and the memory graph) and by recency. If nothing of that type mentions the words, the type filter is relaxed, so a letter read as "other" is still found.

**What you get back**
- Result cards with a thumbnail, *why this one* ("Receipt · 22 Nov 2026 · mentions “kettle”"), the matching words highlighted, and **Open**.
- If the document mentions a future appointment, a button such as **Add blood test to calendar · 4 Dec, 9:15 am**. It hands the details to the device agent, which shows its usual one-tap card.
- **Answering questions:** "How much was the kettle?" is answered from the receipt by the memory agent.
- **Routing:** find / show me / where's / I need / do I have plus a receipt, letter, scan, photo and similar always go to memory, never to a phone action.

Video isn't supported yet; a later version could keep a video with its audio transcript and the text from a few frames.

### Memory: the context graph

The graph screen is an **explorer that works like the Neo4j Browser**: you start from one node and walk the graph by expanding nodes.

- **Start from** You, one of the people you mention most, or **Everyone** (every person, place or organisation with a typed relationship). An answer's "Show on graph" starts from the people in that answer.
- **Three kinds of node**, so you can walk the whole context graph, not just a contact list:
  - **people, places, organisations, projects, health items and things**, coloured by label;
  - **memories** (facts), coloured by type: Decision, Event, Commitment, Purchase…;
  - **notes** (grey squares), the original words.
- **Tap a node** to select it. A grey ring appears around it with three actions, as in Neo4j: **expand** (top), **open** (right) and **hide** (left). A panel below shows its label and properties. **Double-tap** expands a node directly.
- **Expanding** brings in the neighbours:
  - a person, place or thing: its typed relationships ("friends", "sister of", "works at") and the six newest memories it appears in (the panel says how many more there are);
  - a memory: who and what it involves, the memories it is linked to (**replaces**, **led to**, **because**, **fulfils**) and the note it came from;
  - a note: every memory Brain2 took from it.

  Expand again to **collapse**: neighbours that hang only off that node are removed.
- **A live force layout** settles new nodes around their parent, and the camera glides to the node you expanded. **Drag** a node to move it; it stays pinned (small black dot). Pinch or use **+ / − / fit** to zoom, and drag the background to pan.
- **Breadcrumb**: the nodes you expanded, in order (You › Priya › Bought a thank-you book). Tap one to fly back to it.
- **Overview**: the node labels and relationship types on screen, with counts.
- **Time** (clock button): a month scrubber shows the graph as it was then. Nodes appear from their first mention, and relationships only while they were valid.
- Tap a relationship line to see the sentence, your exact quote, since when it has held, and who found it (a rule, the on-device model checked on the phone, or you). **Remove — this is wrong** rejects it for good; re-extraction never adds it back.
- The list view (top-right button) groups people, places, organisations, projects, health items and things.

### Person page

- A large avatar in the label colour, the name, the label and the relationship to you.
- Tiles for the number of memories, first mention and last mention.
- **Relationships** as sentences with your quote under each.
- **What changed**: replaced facts struck through, oldest first, then what is "true now" in blue. Relationships that ended show "until …".
- **Comes up with**: the people and things most often mentioned alongside.
- **Timeline**: every fact about them, each opening its note.

### You

- A privacy summary with the mascot.
- **What left this phone**: the privacy ledger (below), **To-dos and activity** (reminders Brain2 set and every action, with undo), and **Review uncertain memories**.
- **On this phone**: the status of each model (Qwen3.5-4B on the NPU, Cactus Needle, EmbeddingGemma, speech to text, ML Kit text recognition, the optional cloud tier) and of the pipeline.
- **Delete everything**: type DELETE to confirm. Notes, memories and the ledger are wiped; Models stay.

### The privacy ledger

Every request that *could* reach the cloud is listed with its exact payload, its route (stayed on the phone, sent redacted, or blocked), its size and the model. The headline **"Unredacted text sent: N characters"** is recomputed from every sent payload. It counts:

- names of **people, places, organisations and health items** Brain2 knows *today* (so it also catches a name learned after a request was sent);
- phone numbers, emails, addresses, postcodes, card and ID numbers.

Generic "things" Brain2 learned later (a sofa, a kettle) are not counted, because they don't identify anyone.

## Generative UI: the component catalog

Every answer comes with a screen composed for the question. The phone gathers a **dataset** of typed records (a person, a path, promises, money, a timeline, drafts for forms, a decision). With a cloud key, the cloud model sees only the dataset's **shape** (paths, kinds, counts, never values) and writes the screen as statements that *reference* data, for example `plan = EventForm(d.draft.event)`.

An on-device **gate** checks every statement against the catalog contract: the component exists, the path exists, and the kind is accepted. It allows one repair round, then falls back to a deterministic screen. The screen is sent as **A2UI v0.9** messages and rendered natively by Jetpack `androidx.a2ui` with Brain2's own Compose catalog (`Brain2Catalog`, id `https://brain2.app/a2ui/catalogs/brain2/v2`). Each component takes one `data` binding and an optional `title`.

| Group | Components | What they show |
|---|---|---|
| Layout | `Column`, `Heading` | Stacks and section headings |
| People | `PersonCard`, `PersonHeader`, `RelationChips`, `PeopleTable`, `PathView` | A person with stats, activity by month, relationships and recent memories; a compact header; relationship chips with avatars; a list of people; how two people are connected, step by step |
| Reasons | `DecisionCard`, `DailyBrief` | A decision, the reason in your own words (highlighted), what it led to, and whether you later changed your mind; the brief cards on Home |
| Memories | `StatTiles`, `FactList`, `Timeline`, `QuoteCard`, `PromiseList` | Headline numbers; dated memories with calendar tiles; a timeline where replaced facts are struck through; your words as evidence; open promises with a remind button and a fulfilled count |
| Money | `MoneySummary`, `PurchaseList`, `BarChart` | A total, stat tiles, spending by week with the peak marked, and purchases with amounts |
| Forms | `ReminderForm`, `EventForm`, `NoteForm`, `ExpenseForm` | Pre-filled, editable forms with date and time pickers. The submit button locks after one tap, so nothing is created twice. A reminder is saved and audited; an event opens your calendar app; a note or expense is added to your notes |

Form events go back to the phone (`submit`, `remind`, `open_note`, `open_entity`, `brief`), where code validates them before anything happens. Brain2 never sends messages or invites on its own.

## Where each model runs

Three engines, chosen per job. **Rule: raw text only ever reaches the on-device engines; anything that may reach the cloud is redacted first, or carries no personal content at all.**

| Engine | Runs on | Jobs |
|---|---|---|
| **Cactus Needle 3** (`ai/Needle.kt`, JNI to the Cactus runtime) | CPU, ~0.2 s | Router, 20 phone tools, five common note/to-do actions; acts only when its calibrated confidence is ≥ 0.7 |
| **Qwen3.5-4B** (`ai/LocalLlm.kt`, Qualcomm GenieX, GGUF Q4_0) | **Snapdragon NPU** (GPU/CPU fallback) | Extract facts, people and relationships; parse questions; answer with citations; structure documents; everything Needle isn't sure about |
| **Fireworks** (`ai/Fireworks.kt`, OpenAI-compatible, optional) | Cloud, the user's own key | Only on tap and only over a sealed, redacted payload: cloud fallback for phone commands and general questions, the GenUI writer, Reflect, Deep look |

| Task | Input | Engine | Output |
|---|---|---|---|
| Extract facts, people, relationships | raw note | Qwen (NPU) | `Extraction`, grammar-constrained |
| Structure a document or receipt | OCR text | Qwen (NPU) | `DocFields` / `ReceiptFields` |
| Parse a question | raw question | Qwen (NPU) | `ParsedQuery` |
| **Route a message** (only when rules can't) | raw message | Needle → Qwen if unsure | device / memory / notes / general |
| **Understand a phone command** | raw request | Needle → Qwen if unsure | a tool call → validated on the phone |
| Propose a note/to-do action | raw request | Needle → Qwen if unsure | `AgentCall` → validated on the phone |
| Answer a question | sealed context packet (typed relationships, CHANGES, WHY, numbered quotes) | Qwen (NPU) | text with `[n]` citations |
| General question | raw message | Qwen (NPU) | text |
| Phone command / general question, cloud (on tap) | **redacted** request | Fireworks | a tool call or text, names restored on the phone |
| Compose the screen (GenUI writer) | **redacted** request + the **shape** of the data | Fireworks, if configured; else the on-device layout | screen statements |
| Reflect / Deep look | **redacted**, quote-free outline / item | Fireworks | `Reflection` / text |

**Structured output, everywhere the same way.** Schemas are plain `@Serializable` classes with `@Generable`/`@Guide` descriptions (`ai/Extraction.kt`). `ai/Schema.kt` turns each into a **GBNF grammar** (fixed keys in order; a guide that starts with "One of: …" becomes an enum) and a field list for the prompt. GenieX enforces the grammar while Qwen decodes, and Fireworks accepts the same grammar (`response_format: grammar`), so the phone and the cloud can only return JSON of the requested shape.

Every answer and fact shows where it was made (**On this phone** / **Cloud · redacted**), and the device card names the engine that understood the request.

The privacy rule is enforced by the type system: cloud-capable calls accept only a `CloudPayload`, whose constructor is private. The only way to get one is `CloudPayload.seal()`, which:
- pseudonymises names (`[PERSON_1]`);
- turns PII into reversible tokens (`[PHONE_1]`);
- runs leak assertions: A1 no known alias, A2 no note text for Reflect, A3 no PII, A4 a size cap.

If an assertion fails, the call is **blocked** and recorded in the ledger. Names are restored on the phone after the answer comes back.

## Architecture

```mermaid
flowchart LR
  subgraph Phone["Android phone (everything below stays on device)"]
    C[Capture<br/>text · voice · share · photo] --> Q[(Durable job queue<br/>Room)]
    Q --> X[Qwen3.5-4B on the NPU · GenieX<br/>grammar-constrained extraction<br/>heat-aware queue]
    X --> V[Validator + RelationRules<br/>exact quotes · ontology · script checks]
    V --> G[(Room record · FTS4 · vectors)]
    G --> CG[(Context graph<br/>Relate by Neo4j · Cypher<br/>brain2.rl · Brain2 Life Ontology)]
    CG --> T[Supersession + decision traces<br/>what changed · why · done]
    T --> B[Daily brief]
    A[Ask · text or voice] --> RT{Router<br/>rules → Cactus Needle → Qwen<br/>confidence-gated}
    RT -->|memory| R[Hybrid ranker<br/>vector + FTS + graph]
    RT -->|device| DV[Device agent<br/>rules · Needle · Qwen<br/>validator · tiers · undo]
    DV --> OS[Android<br/>torch · clock · calendar · intents]
    RT -->|general| GN[General agent<br/>Qwen on the NPU]
    R --> CP[Context packet<br/>WHO · CHANGES · WHY · DONE]
    CP --> N[Answer with citations<br/>Qwen on the NPU]
    A --> GA[GenUI gather<br/>dataset d]
    GA --> GT[Gate · repair · fallback]
    GT --> UI[A2UI → native Compose catalog<br/>cards · charts · tables · forms]
    UI --> AG[Agent / calendar / notes<br/>confirm · audit · undo]
    CP --> P[Redactor + leak assertions<br/>CloudPayload.seal]
    GA --> P
    P --> L[(Ledger)]
    CG --> EX[Export my brain<br/>one .rl file · share sheet]
  end
  EX -. "you choose where it goes" .-> LAP[Laptop<br/>relate CLI · relate serve --mcp --read-only<br/>Claude Desktop / any MCP client]
  DV -. "on tap, redacted" .-> P
  GN -. "on tap, redacted" .-> P
  P -- "redacted text, or data shape only" --> F[Fireworks · optional<br/>your own key]
  F -- "screen statements" --> GT
```

- **Engines:** Cactus Needle 3 (CPU, ~0.2 s) routes messages and calls phone tools when its calibrated confidence is ≥ 0.7; Qwen3.5-4B on the Snapdragon NPU (Qualcomm GenieX) extracts, parses questions, answers, and takes over whenever Needle is unsure. Both are grammar- or schema-constrained and run on the phone; the optional Fireworks tier only ever receives sealed, redacted payloads. See [Where each model runs](#where-each-model-runs).
- **Pipeline:** notes are saved first, then processed by a durable Room job queue (it survives process death and uses dedupe keys). Extraction runs on the NPU while Brain2 is open, one note at a time; the `ForegroundDrainer` reads Android's thermal status and headroom before each job, pausing when the phone is warm.
- **Context graph:** an embedded **Relate by Neo4j** (Cypher) database, cross-compiled for Android arm64 and stored in one single-file bundle (`brain2.rl`). Every entity carries its **Brain2 Life Ontology** class label (Person, Organization, Place…) plus `Entity`, every predicate is a relationship type, ids are protected by uniqueness constraints, and `Ontology.guard` refuses any edge outside the ontology's domain × range before it is written. Each note syncs in one transaction. Room stays the record (notes, facts, evidence spans, jobs): if the graph is missing or its version is stale, it is rebuilt from Room. See [`docs/ontology.md`](docs/ontology.md) and [`docs/extraction-pipeline.md`](docs/extraction-pipeline.md).
- **Model proposes, code verifies:**
  - The on-device model proposes facts and relationships; code keeps only those grounded in an exact quote, allowed by the ontology, and supported by the wording.
  - A fact summary written in a different writing system from the note (for example Chinese characters in an English note) is replaced by your own quote. Facts stored before this check are repaired at start-up.
  - Supersession and decision traces are deterministic rules over the graph.
  - Answers that list a fulfilled promise as still to do are corrected on the device.
- **Generative UI:** described [above](#generative-ui-the-component-catalog).
- **Your brain, as a file:** `graph/BrainExport.kt` checkpoints the Relate bundle, copies it, stamps the copy (and adds note text only if you ask), and hands it to the share sheet. On a laptop it opens with the `relate` CLI or a read-only MCP server — see [`docs/brain-on-laptop.md`](docs/brain-on-laptop.md).
- **Agent:** the model only picks a tool and copies phrases. On-device code checks the allowlist, resolves dates in device time, shows a preview or an editable form, executes in a transaction, and writes an audit entry with an undo payload.


## Design system

The UI is native Jetpack Compose with one set of tokens (`ui/Theme.kt`), shared by the app screens and the generated-screen catalog:

| Token | Value | Used for |
|---|---|---|
| Canvas | `#F2F3F5` | Page background |
| Card | `#FFFFFF`, 28 dp corners, soft shadow | Every card, the bottom bar, round buttons |
| Ink | `#16181D` | Text, primary buttons, the selected tab, your chat bubbles |
| Accent | `#3D6BFF` | The assistant, links, focus rings, "true now" |
| Kinds | violet `#8B5CF6`, amber `#F59E0B`, mint `#10B981`, red `#E5484D` | Icon discs for people, due items, money and time, overdue items |
| Highlight | `#FFF1B8` | The exact words of yours that Brain2 relied on |
| Graph labels | Person `#4C8EDA`, Place `#57C7E3`, Organization `#F79767`, Project `#C990C0`, HealthItem `#F16667`, Thing `#8DCC93` | Graph nodes, avatars, legend |

- **Type:** Inter for everything. Large two-tone headlines (ink plus grey), 18/16/14 titles, 15/22 body.
- **Shapes:** cards at 28 dp, tiles and fields at 18 dp, pills fully round.
- **Motion:** only the mascot moves (a gentle float and glow, faster while Brain2 is thinking), and it stays still when the system turns animations off.
- **Light only.**

## Benchmarks (reference device, synthetic data)

Measured on a realme GT 7 Pro (Snapdragon 8 Elite, Android 17) with the stack above: Qwen3.5-4B (Q4_0) on the NPU through
GenieX, Cactus Needle 3 on the CPU, Relate by Neo4j for the graph. Data: [`testdata/maya`](testdata/maya), synthetic.
Harnesses: `--es spike extract5` (B1), `--es spike b14-<part>` (B14), `--es spike graph-real` (graph).
**Full evaluation** (graph traversal by hop depth, retrieval, answers, relationship extraction, every step traced in
Opik), and why the memory is a graph: [`docs/evaluation.md`](docs/evaluation.md).

| Benchmark | Result |
|---|---|
| **B1 extraction** (5 notes): valid structured output / exact-quote evidence / grounded quotes (case and punctuation ignored) / invented names / facts per note | **100%** / **78.9%** / **100%** / **0** / 3.8 |
| B1 latency per note on the NPU: p50 / max | 27 s / 51 s (background queue, heat-aware) |
| **B14 phone actions**, full pipeline (rules → Needle → Qwen): exact tool + key arguments / wrong tool | **53/54 (98%)** / **0** |
| B14 without rules (Needle → Qwen only): exact tool + arguments / wrong tool / asked instead of guessing / p50 | **50/54 (92%)** / **0** / 2 / 6.1 s |
| B14 non-device messages wrongly routed to a phone action | **0/20** |
| Needle alone on Brain2's 20 phone tools (no rules, no LLM): tool / tool + arguments / held-out tool; latency | 47/54 / 44/54 / 17/18; ~0.25 s |
| **Graph on Relate**: rebuild 40 notes / two-hop neighbourhood / shortest path Tom → Rosa / store size | 1.2 s / 19.5 ms / 3.0 ms / 212 KB — see [`bench/results/relate/relate-on-android.md`](bench/results/relate/relate-on-android.md) |

**Read these honestly:**
- The data is synthetic and small; B1 here is 5 notes, a smoke test rather than the full 40.
- Extraction is about 3.5× slower per note than the previous on-device model; it runs in the background, one note at a time,
  and pauses when the phone is warm. A shorter output format is the next speed-up.
- Exact-quote evidence is lower than the grounding rate because Qwen sometimes changes case or punctuation in a quote;
  Brain2's validator accepts those against the note text (and drops anything it cannot find).
- B2 retrieval, B3 answers, B10 relationships and the new B15 graph-traversal bench have been re-run on this stack:
  see [`docs/evaluation.md`](docs/evaluation.md). B13 screens and B16 documents have not been re-run yet.

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the ledger. Backups are disabled. *Delete everything* wipes it all.
- **Can leave the phone (redacted, with consent where it carries content):**
  - Reflect's quote-free outline, with names as tokens;
  - one Deep-look item;
  - answer fallback over redacted sources;
  - the GenUI writer's request, with names as tokens, plus the data **shape** (no values).
- **Checkable:** the [privacy ledger](#the-privacy-ledger) shows every payload, exactly as sent.
- **What we don't claim:** anonymity of topic. The cloud can learn that *someone* asked about spending. Redaction relies on names Brain2 knows.
- **Cloud quota:** the optional cloud writer can hit your Fireworks rate limit. Brain2 then keeps its on-device screen.
- **No medical claims.** Brain2 records what you wrote; it does not interpret health information.

## Setup

Requirements:
- an Android phone with a **Snapdragon 8 Elite or 8 Elite Gen 5** (Qualcomm GenieX's NPU targets; Qwen falls back to the GPU/CPU elsewhere, slowly), Android 12+ (minSdk 31);
- JDK 21;
- the Android SDK (compileSdk 37.2). Android Studio is optional.

```bash
git clone https://github.com/pramodthe/brain2.git && cd brain2
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # your SDK path
./gradlew :app:installDebug
```

`app/src/main/jniLibs/arm64-v8a/librelate_ffi.so` is committed. To rebuild it from Relate's source (Rust via rustup,
Android NDK r30): `scripts/build-relate-android.sh`.

1. **First run:** onboarding downloads the on-device models from their public Hugging Face repositories (resumable, size-checked):
   - **Cactus Needle 3** (`needle3.cact`, 35 MB, Apache-2.0) — routing and phone actions;
   - **Qwen3.5-4B** (`Qwen3.5-4B-Q4_0.gguf`, 2.6 GB, Apache-2.0) — runs on the NPU through Qualcomm GenieX;
   - **EmbeddingGemma** (184 MB) for search.
   - Optionally, Home → ⋯ → **Load Maya's demo memory**.
2. **Optional cloud tier:** You → **Add a cloud key** → paste a [Fireworks](https://fireworks.ai) API key (and optionally a model id;
   default `accounts/fireworks/models/qwen3p8-max`). Without a key, everything runs on the phone and cloud buttons stay hidden.
3. **Developer shortcut:** copy models instead of downloading — `adb shell run-as app.brain2 mkdir -p files/models` and stream each file into
   `files/models/` with `run-as` (`needle3.cact`, `Qwen3.5-4B-Q4_0.gguf`).
4. **Tests:** `./gradlew :app:testDebugUnitTest` runs 123 JVM tests:
   - document reading and typed retrieval;
   - device rules, the device validator and router rules;
   - validator (including the script check), ontology, relation rules, supersession, traces, brief;
   - GenUI gate, redaction, verifier, dates.
4. **Launch shortcuts** (useful for demos and benchmarks):

   | Command | Does |
   |---|---|
   | `adb shell am start -n app.brain2/.MainActivity --es ask "'Who is Priya?'"` | Opens the assistant and asks |
   | `adb shell am start -n app.brain2/.MainActivity --es screen ledger` | Opens a screen (`ask`, `notes`, `memory`, `settings`, `ledger`, `actions`…) |
   | `adb shell am start -n app.brain2/.MainActivity --es spike b10` | Relationship benchmark (also `b13` for generated screens, `b14` for phone actions and routing, `b16` for documents, `graph-real` for graph checks) |

   Or use Home → ⋯ → *Model lab*.

The debug build is arm64-v8a only (GenieX, Cactus and Relate are built for arm64).

## Project layout

```
app/src/main/java/app/brain2/
  AppGraph.kt            wiring: database, queue, models, graph, start-up maintenance
  MainActivity.kt        navigation, bottom bar, launch shortcuts
  ai/                    AiClient (routing between engines), LocalLlm (GenieX/Qwen), Needle (Cactus, JNI), Fireworks (optional cloud),
                         Schema (GBNF from @Serializable classes), ModelInstaller, prompts
  cpp/ (src/main/cpp)    JNI bridge to the Cactus runtime (third_party/cactus)
  pipeline/              durable job queue, foreground drainer, OCR and embedding workers
  extract/               Validator (quotes, script check), RelationRules, Supersession, Traces, SummaryRepair, DocReader (document types)
  graph/                 Brain2 Life Ontology, Relate schema and sync, path queries, brain export
  retrieval/             hybrid ranker, context packet, AskEngine, answer verifier, DocFinder (typed document retrieval)
  genui/                 Gatherer (dataset), GenUiEngine (writer + gate + compile), daily Brief
  agent/                 Router, GeneralAgent; Brain2-action agent (allowlist, dates, audit, undo)
  agent/device/          phone actions: DeviceTools (registry, tiers), DeviceRules, DeviceValidator, DeviceExecutor, DeviceAgent
  privacy/               Redactor, PII scanner, CloudPayload.seal, ledger metric
  ui/                    Theme (tokens), Brain2Home (Home, Notes, bottom bar, mascot), AskScreen (assistant),
                         NoteDetailScreen, GraphExplorer (Neo4j-style explorer: nodes, expand, force layout, ring),
                         MemoryScreens (graph screen, person page), SettingsScreens (You), PrivacyScreens
  ui/a2ui/Brain2A2ui.kt    the 21-component A2UI catalog and the surface host
  ui/AgentCards.kt       device-action and general-answer cards, live voice input
docs/                    ontology, extraction pipeline, screenshots
bench/results/relate/    Relate on Android: graph and export measurements
testdata/maya/           the synthetic golden set
```

## Status

| Area | State |
|---|---|
| Capture, durable pipeline, extraction, context graph (Relate by Neo4j), supersession, decision traces, daily brief | Working on the reference device |
| Assistant with generated screens and forms, agent, reminders, privacy ledger | Working on the reference device |
| Router + device agent (20 phone tools, three tiers, undo) + general agent + voice input | Working on the reference device (Needle + Qwen; rules first) |
| UI v3: Home, Notes, note page, assistant, Neo4j-style graph explorer (expand / collapse / hide, ring actions, live layout, breadcrumb, time scrubber), person page, You | Working on the reference device |
| On-device models: Qwen3.5-4B on the NPU (GenieX), Cactus Needle 3 | Working on the reference device |
| Cloud tier | Optional: Fireworks (OpenAI-compatible), the user's own key, redacted payloads only |
| Relate: Android build, context graph, export, laptop MCP | Working on the reference device and a Mac |
| Not done | A multi-step planner ("plan dinner and remind me to buy flowers"); smart-home lights; an agent that acts on its own (observe → decide); brief notifications; adding or re-typing an edge by hand |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Libraries:
  - Qualcomm GenieX (formerly Nexa SDK; BSD-3-Clause, subject to Qualcomm's Terms of Use) running Qwen3.5-4B (Apache-2.0, `unsloth/Qwen3.5-4B-GGUF`);
  - Cactus runtime and Needle 3 (Apache-2.0, `Cactus-Compute/needle3`);
  - Relate by Neo4j (Apache-2.0, embedded graph database; `relate-ffi` cross-compiled for Android, see `scripts/build-relate-android.sh`) and its Java client (vendored in `app/src/main/java/ai/relatedb`, with `third_party/relate/android-nativeloader.patch`), JNA, Jackson;
  - Jetpack A2UI (`androidx.a2ui`), Jetpack Compose / Material 3, Room, WorkManager;
  - MediaPipe Tasks Text (EmbeddingGemma), ML Kit Text Recognition, kotlinx.serialization;
- Font: Inter (SIL Open Font License 1.1), bundled in `app/src/main/res/font`.
- The mascot (`app/src/main/res/drawable-nodpi/mascot.png`) was created by the author with an AI image generator. The source files are excluded from the repository.
- Design references: the graph explorer follows the Neo4j Browser and FalkorDB Browser conventions (start from a node, expand neighbours, the ring of node actions, captioned nodes, labelled relationships, label overview with counts); the GenUI writer follows the "writer + gate" approach described by the OpenUI Sports project; the catalog started from the A2UI / Lynx GenUI catalogs.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`.

## License

Apache License 2.0 — see [LICENSE](LICENSE). EmbeddingGemma is downloaded at runtime and is subject to the Gemma Terms of Use.
