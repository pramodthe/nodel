# Brain2 agent v2: ADK, context graph and autonomous jobs

> **Note (4 Dec 2026):** this spec was written for the Gemini / Firebase AI Logic version of Brain2. The models are now Qwen3.5-4B on the phone's NPU and an optional Fireworks cloud tier with the user's own key; Firebase is gone. The design otherwise holds. See the README's [The models](../README.md#the-models-what-runs-where-and-why) section.

> Status: **partly built** (2026-11-29, branch `context-graph`): the context graph from notes, documents, calendar and starred contacts (§3.2), and Ask's memory agent on Google ADK with relate-memory's memory service (§3.1). The durable jobs, autonomy levels, health watches and decision traces (§3.3–§3.6) are still proposed. Requirements **R32–R37** in [`requirements.md`](requirements.md); tasks **56–68** in [`tasks.md`](tasks.md) (Phase 8). It replaces the on-device agent loop of R29 and extends R25 (context graph), R27 (nudges) and R31 (device actions). The phone-tool design it builds on is in [`agent-architecture.md`](agent-architecture.md).
>
> Phasing follows dependencies, not dates.

## 0. Decisions

### Made (by the user, 2026-11-29)

| # | Question | Decision | Why |
|---|---|---|---|
| 1 | Agent framework | **Google ADK for Kotlin** (`com.google.adk:google-adk-kotlin-*`, 1.6.0), with cloud Gemini through ADK's **Firebase AI Logic** backend. | relate-memory is getting an MCP server so that ADK agents can use it. Brain2 built on ADK and relate-memory is the working example of that. ADK also brings tools, sessions, callbacks, tracing and sub-agents. |
| 2 | How the agent reaches memory on the phone | **In the app: relate-memory's tools are ADK tools that call the library directly. No MCP on the phone.** The MCP server is for agents that aren't on the phone. Both are generated from the library's shared `tool_specs.json`. | Memory is an embedded file inside Brain2. MCP on the phone would mean a server inside the app talking to itself, or a remote server that takes memory and health data off the phone. |
| 3 | Two layers | **Agent memory** = what the agent learns from talking to the user (relate-memory as it is). **Context graph** = the user's world, built from their data (notes, documents, records, calendar, health log), plus decision traces. One graph; the layers share Entity nodes. | A note isn't a chat message, and a lab value isn't a fact phrase. Each needs its own shape. |
| 4 | Long-running work | **Durable jobs with an explicit step**, saved on the phone, never "remembered" in chat history (the pattern in Google's [long-running agents post](https://developers.googleblog.com/build-long-running-ai-agents-that-pause-resume-and-never-lose-context-with-adk/)). | Over days, a model reading chat history invents steps that never happened ("the dose was taken"). A stored step can't drift. |
| 5 | Running "all the time" | **Brain2 sleeps; Android wakes it** (exact alarms, WorkManager, notification taps, content changes). The only always-running part is the opt-in fall watch (a foreground service with a permanent notification). | Android pauses and then closes background apps. Always-on assistants either run on a server or are woken on a schedule; a server would take the user's data off the phone. |
| 6 | Who decides urgent and health things | **Rules in code.** Models only phrase messages and plan. | Rules run in the background without a model (Gemini Nano is foreground-only), keep health data on the phone, and behave the same every time. |

### Made (by the user, 2026-11-29, second round: the context graph)

| # | Question | Decision |
|---|---|---|
| 7 | Which relate-memory | **The pinned 0.2.0 packages** (`relate-memory-android`, `relate-memory-adk`) from relate-memory's own Maven folder. Building from its repo stays possible with `relateMemory.dir` in `local.properties`. |
| 8 | Memory user | **One memory across apps** (`shareAcrossApps = true`): the agent's memory user is `"me"`, the same one every source is saved under. Checked at run time. |
| 9 | Learning from the chat | **Yes, for the memory agent's turns** (its `remember()` saves and learns from each turn). Phone commands, health, general answers and notes-search answers stay out of memory's chat. |
| 10 | Chat history to the cloud | **The last 6 turns**; older ones come back through memory's search. |
| 11 | Contacts | **Starred contacts only**, learned: name, nicknames, work and birthday. No numbers or emails. |
| 12 | Brain2's own tools for the agent | **`find_documents`** (typed, read-only). Actions stay with the router, so their tiers apply. |
| 13 | Migration | **`memory.forget()` once** if memory still holds notes the old way, then every note is added again as a source. |

### Made (by the user, 2026-11-30)

| # | Question | Decision | Why |
|---|---|---|---|
| 14 | An always-on agent | **The loop in §3.8** (one inbox, timers, an outbox), after the article [Building always-on agents](https://claude.com/resources/articles/building-always-on-agents). First planned for after the submission; the user then asked for it the same day, so its first slice is built (§3.8, "Built"). | The loop changes how every job wakes, so it comes before the job kinds (59–68). |
| 15 | Where the loop's data lives (was D7) | **Its own small database, `loop.db`** (`InboxEvent`, `LoopTimer`, `OutboxMessage`, `LoopRun`), not brain2.db. | Adding tables to brain2.db means a schema migration, and brain2.db wipes itself if one fails. Everything in loop.db can be rebuilt from Brain2's records. |
| 16 | How many nudges a day (was D8) | **Start at 1; +1 after 3 acted on in a row, −1 after 2 put off or ignored in a row; between 1 and 3.** Home's Done and Later count. | Start quiet and earn attention. |
| 17 | Who decides what to tell the user | **Noticing is the model's, on its own; acting needs the user's tap.** Think ahead (§3.9) lets cloud Gemini decide by itself whether a new item needs a question, and what it is. What happens next (a reminder, anything else) waits for the user's tap, or for a rule in code. | A question can only be useful or ignored; an action can cost something. |
| 18 | Health items and the cloud, for Think ahead | **Sent with every name hidden, when the user turns on Think ahead** (off by default). The user's reasoning: a blood test with every name hidden says nothing about anyone. Brain2's default promise (health never leaves the phone) holds for everyone who doesn't turn it on. | The user's call, 2026-11-30. |
| 19 | Think ahead's model | **Gemini 4 Hydrogen** (`think_model` in Remote Config): fast, cheap, no billing needed; one request per new item. Gemini 4 Neon is for later, deeper jobs (the weekly review). | Checked: Firebase AI Logic lists both; Neon needs billing. |
| 20 | Think ahead and the context graph | **Think with memory at hand.** A small ADK agent (`ThinkAgent`): memory preloaded for the item, up to 3 rounds of memory searches the model chooses, no learning or saving. It goes through the same privacy wrapper as Ask's agent, with its health filter off (decision 18). A plain request with the item alone is the fallback. | The user's point: a detail in memory (a passport's expiry) can matter more than the item itself. Checked on the phone: with memory, it asked about the passport; without, about check-in. |
| 21 | The evening look-ahead | **Google Search grounding, once a day at 18:00, for tomorrow's plans.** Place names and the home town stay readable (the search needs them); people and organisations stay hidden. A finding's notification uses Brain2's own words; the grounded answer opens in Ask **with its sources and Google's Search suggestions**, which Google requires for grounded results. | The user's rain example: notify without being asked. |
| 22 | Connect the dots | **Each new note is connected with memory by the same agent; two or more pieces from different days may become one yes-or-no question, and the answer is kept as a note.** No new store: memory learns the answer the way it learns any note. At most 12 notes a day; one question at a time, on its own notification. | The user's second-brain example: a business idea, an article on AI startups and unhappiness at work, on three days, become "Are you considering starting your own AI company?" |

### Pending (the user's call)

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Sending messages at a later time | (a) Brain2 sends by itself, after the user approved the exact text when asking, with a Cancel notification first · (b) a notification with a one-tap **Send** | Build (b) first. Add (a) as an opt-in per standing rule. This changes the README's promise "Brain2 never sends on its own", so it needs an explicit yes. |
| D2 | How email and texts are sent | Email: Gmail API after Google sign-in (permission to send) · Texts: Android's SMS permission (fine for a personal build; Play Store allows it only for messaging apps) · WhatsApp: no API for personal accounts, so prefilled only | Only needed if D1 (a). |
| D3 | Background check-ins | (a) Phone rules only · (b) also cloud Gemini for non-health wording and planning (names hidden, health left out, listed in the ledger) | (a) for anything health. (b) for the rest, with consent. |
| D4 | Library changes (§6) | The user builds them in the relate-memory repo · Claude writes a proposal there first | The user's call. Brain2's side is written against the interfaces in §6 either way. |
| D5 | Fall watch | In scope (needs an emergency contact and a permanent notification) · later | Last, after the other jobs. |
| D6 | Where job state lives | (a) Brain2's own Room table · (b) ADK session state, as in the blog post | (a): steps must change without a model and be testable as plain functions. ADK sessions are used for the model turns a job asks for. |
| ~~D7~~ | Where inbox events live (made: decision 15) | (a) a new `InboxEvent` table · (b) widen `ProcessingQueue`'s `Job` table | (a): `Job` rows belong to a note (a foreign key that deletes them with it); inbox events often have no note (an alarm, a tap, a Health Connect change). The new table copies `Job`'s de-dup key, attempts and backoff. |
| ~~D8~~ | How many nudges a day (made: decision 16) | (a) start at 1 a day; +1 after the user acts on 3 in a row, −1 after 2 ignored or Later in a row, between 1 and 3 · (b) a fixed 3 a day (R34.7's limit) | (a), as the article advises: start quiet and earn attention. Alerts (a missed dose, a fall) are never counted. |

## 1. Where Brain2 is today (2026-11-29)

- **Memory agent:** relate-memory's own `Agent.handleTurn` (six tools, up to three rounds, reasoning traces), run by `memory/MemoryAgent.kt`. It uses cloud Gemini with names hidden, or Gemini Nano without tools.
- **Notes reach memory as chat messages**, one conversation per note (`note-42`). Lab reports, prescriptions and appointment letters are notes too, so their values are only text.
- **Phone tools:** 40, in `agent/device/`, with tiers T0 (at once, Undo), T1 (one tap) and T2 (opened prefilled; the user sends).
- **Reminders:** a to-do with a time → WorkManager → a notification with no buttons. It can be late in Doze.
- **Daily brief:** an opt-in periodic notification (`genui/MorningBrief.kt`).
- **What's missing:** no actions at a later time, no triggers other than time, no follow-up when a reminder is ignored, and no decision traces. The audit log records what ran, not why.

## 2. Goals and non-goals

**Goals**
1. Brain2 acts on **events**, not only on chat: a time, an ignored reminder, a new report, a calendar change, a fall.
2. A job never loses its place: it survives Android closing Brain2, a reboot and days of waiting.
3. **Private by default.** Health data and health decisions stay on the phone.
4. **Every automatic action can say why** (a decision trace).
5. **Safe by construction.** The autonomy level is fixed by code per action; a model can't raise it.

**Non-goals**
- Diagnosis, risk scores or treatment advice.
- Calling emergency numbers by itself. Android doesn't allow it; Brain2 opens the dialer instead.
- Running the agent on a server.
- An always-running model.

## 3. Architecture

```
SENSES (wake-ups)                 JOBS (durable steps)            BRAIN                         BODY
exact alarm ─┐                    ┌──────────────────┐            rules (urgent, health)        notifications + buttons
WorkManager ─┤                    │ AgentJob (Room)   │──needs─▶   ADK LlmAgent (cloud Gemini,   ringing, full-screen alert
notification ├──▶ JobEvent ──▶   │ kind · step · data│  words?    names hidden) or Nano         40 phone tools (tiers)
  button tap │                    │ wakeAt · history  │◀─────────  phrasing / planning only      texts, email (D1, D2)
new record ──┤                    └────────┬─────────┘                                         calls to the emergency contact
fall sensor ─┘                              │ every action
                                             ▼
                      CONTEXT GRAPH (relate-memory file)
                      Documents · Records · Decision traces
                      ───────── shared Entity nodes ─────────
                      AGENT MEMORY: chat · entities · facts · preferences · reasoning traces
```

### 3.1 ADK agent with relate-memory (R32): built

Ask's cloud memory agent is an ADK `LlmAgent` made from relate-memory-adk's `RelateMemoryService` (`memory/adk/AdkMemoryAgent.kt`), from the three parts the library documents:

| Piece | What it is |
|---|---|
| Instruction | Brain2's own ("a private assistant that remembers the user's life…", how to treat name tokens) + the service's memory guidance, dated each turn (`agentInstruction`) |
| Recall | ADK's `PreloadMemoryTool`: each turn, what memory knows about the question goes in the prompt (facts, preferences, past answers, earlier messages and the user's sources, named, e.g. note "Kyoto trip") |
| Tools | Memory's own (`service.tools(includeSummary = false)`: the summary tool would call memory's model outside the privacy wrapper) + Brain2's `find_documents` (typed document search, read-only, medical letters and prescriptions left out) |
| Learning | The service's `remember()` as the after-agent callback: the turn is saved to memory's "chat", learned from (one extraction call per message, through Brain2's privacy layer), and recorded as a reasoning trace; the trace id feeds 👍/👎 |
| Chat | `openSession` starts the ADK session with the chat's earlier turns from memory; a before-model callback keeps the last 6 turns |
| Limits | After 3 rounds of tool calls, tool calling is off and the model must answer; at most 5 model calls a run; a round's tool calls run one after another |
| Model | `PrivateModel` around ADK's Firebase model: names hidden in every part (instructions, recalled memory, tool calls and results), health lines dropped, leak checks, each request in the ledger, names put back in the reply and in tool arguments, a lighter model when overloaded |

Unchanged: health questions, the cloud switched off, and a failed or empty cloud answer go to Gemini Nano on the phone (relate-memory's agent without tools). Removed: the old cloud loop and its text tool protocol.

**Measured on the reference phone (test data):** right answers to "Where does my sister live?", "What hotel did Anna recommend?" and "I moved to Osaka last week. Where do I live now?" (the last one also ended "user RESIDES_AT Tokyo"). Each turn took 14–19 s, including learning from the turn before the reply shows. Moving the learning after the reply is a possible next step. The release APK is about 14 MB larger with ADK (R8 is off).

### 3.2 Context graph from data (R33)

> **Built (2026-11-29), on relate-memory 0.2.0's sources.** `addSource` / `learnSource` / `deleteSource` / `sources` give every note, document, email or record its own source: searchable at once, learned a part at a time, each fact quoting its words; an edited source forgets what its old text taught, a deleted one forgets what only it taught (a fact it had ended is current again), and a source with an author never changes the user's own facts or preferences. Brain2's side (`memory/sources/`):
> - `Connector` (one interface: items with id, text, kind, title, author, date, health) and `SourceSync` (put, remove, sync, learn one part at a time; health sources on the phone only; Brain2's rest and give-up rules).
> - Connectors: notes and documents (always), the calendar and starred contacts (each behind a Settings switch, off by default; text the user wrote, e.g. "Calendar: Dinner with Anna at Gion, Friday 4 December 2026, 19:00–21:00."). Gmail: the interface only. Health Connect: later.
> - Learning runs in a WorkManager job and in the foreground drainer (Gemini Nano, which checks names before a cloud call and learns health sources, works only in the foreground).
> - The typed records below (LabResult, Medication…) are not built: they need L2/L3. The Room search (pieces, embeddings, typed document fields) stays for typed document lookup, choosing a note for a command, and answers when the agent can't run.
>
> The design below is the full plan.

```
Document {kind: note|letter|lab_report|prescription|receipt|photo, title, createdAt, noteId} ──HAS_CHUNK──▶ Chunk
  Chunk ──MENTIONS──▶ Entity              (shared with agent memory: one "Dr Patel")
  Fact ──FROM_CHUNK──▶ Chunk              (free-text facts keep their source)
Records (typed fields from the ontology):
  LabResult   {test, value, unit, low, high, takenOn}           ──FROM──▶ Document, ──FOR──▶ Entity(self)
  Medication  {name, dose, unit, times[], start, end}            ──PRESCRIBED_BY──▶ Entity(person)
  Appointment {at, place, clinician, purpose}                    ──AT──▶ Entity(place)
  CalendarEvent {providerId, title, start, end, location}
  Contact {name, phoneHash?, relation}                            (numbers looked up when needed, not copied)
  HealthDay {day, steps, activeMinutes, weight?, calories?}
Decision traces (§3.5)
```

| Source | How it gets in | Model? | Leaves the phone? |
|---|---|---|---|
| Free-text note | Document plus chunks; entities and facts as today, linked to their chunk | Nano, or cloud with names hidden (as today) | Only sealed text, never health notes |
| Lab report, prescription, appointment letter | OCR (on the phone) → typed records checked against the ontology's field types | Nano structured output, plus rules for numbers and units | **Never** |
| Calendar, contacts | Read through Android providers; records keyed by provider id | No | Never |
| Brain2's health log, to-dos | Direct import from Room | No | Never |
| Health Connect | Read with the permissions the user gave; its changes API for updates | No | Never |

**Ontology with fields.** Today's YAML describes meaning (classes, relations). v2 adds typed fields and identity keys per record type. For example:

```yaml
LabResult:
  description: One measured value from a lab report.
  fields:
    test:    {type: string, required: true}            # "LDL cholesterol"
    value:   {type: number, required: true}
    unit:    {type: unit, required: true}              # "mmol/L"
    low:     {type: number}                            # the range printed on the report
    high:    {type: number}
    takenOn: {type: date, required: true}
  identity: [test, takenOn]                            # the same result imported twice is stored once
  sensitive: health                                    # never leaves the device
```

**Context tools for the agent** (read-only): `lab_history(test)`, `medications()`, `upcoming_appointments(days)`, `find_documents(query)`. Tools that return health records are given only to the phone's model and the rules (R33.7).

### 3.3 Triggers and durable jobs (R34)

```kotlin
/** One long-running task, e.g. "Zolvex 50 mg at 8:00 daily". Saved in Room, so it survives Android closing Brain2 and reboots. */
@Entity data class AgentJob(
    @PrimaryKey val id: Long, val kind: String, val step: String, val data: String /* JSON */,
    val wakeAt: Long?, val createdAt: Long, val updatedAt: Long, val paused: Boolean = false,
)

/** Something that happened. Each has an id, so an event delivered twice is applied once. */
sealed interface JobEvent { val id: String
    data class Alarm(override val id: String, val at: Long) : JobEvent
    data class Tapped(override val id: String, val button: String) : JobEvent      // Taken, Snooze, Send, Cancel, I'm OK…
    data class Changed(override val id: String, val what: String) : JobEvent       // a new lab result, a calendar change…
    data class Sensed(override val id: String, val signal: String) : JobEvent      // fall
}

/** One kind of job as a small set of steps: a plain function, so it is tested with a fake clock. */
interface JobKind {
    fun on(job: AgentJob, event: JobEvent, now: Instant): Next
}
data class Next(val step: String, val data: String, val actions: List<JobAction>, val wakeAt: Long?)
```

**The runner** follows the blog post's pattern on the phone:

> Since 2026-11-30 (decision 14) nothing below calls the runner directly: each wake-up writes an inbox event, and one worker hands events to the runner one at a time (§3.8).

1. Load the job.
2. Skip the event if it was already applied.
3. Call `on(...)`, which is pure code.
4. Run the actions through the autonomy policy (§3.4).
5. Save the step and record a decision trace (§3.5).
6. Schedule the next wake-up.

| Wake-up | Android mechanism | Notes |
|---|---|---|
| At a time | `AlarmManager.setExactAndAllowWhileIdle` | Needs "Alarms & reminders" special access on Android 14+. Without it Brain2 falls back to WorkManager and says reminders may be late. |
| Every few hours (check-ins) | WorkManager periodic work | Flexible timing; quiet hours |
| Button on a notification | `PendingIntent` → `BroadcastReceiver` → runner | Works when Brain2 is closed |
| New or changed data | Inside Brain2 after saving; WorkManager content-URI triggers for the calendar and contacts | To verify on the phone |
| Reboot | `RECEIVE_BOOT_COMPLETED` → reschedule every job's `wakeAt` | Android clears alarms on reboot |
| Fall | A foreground service (health type) reading the accelerometer | Opt-in; permanent notification |

**Job kinds:**

```
Reminder        WAITING ─time─▶ SHOWN ─Done─▶ DONE · ─Snooze─▶ WAITING(+10 min) · ─Call/Text─▶ opens the app (T2) ─▶ DONE
MedicineDose    SCHEDULED ─8:00─▶ REMINDED ─Taken─▶ TAKEN
                REMINDED ─8:30, no tap─▶ ESCALATED (ring + full screen) ─Taken─▶ TAKEN · ─9:30─▶ MISSED
                (3 MISSED in 7 days → offer Call doctor)
Appointment     UPCOMING ─T−24 h─▶ DAY_BEFORE (prep brief) ─T−1 h─▶ LEAVING (directions, Call clinic) ─T+2 h─▶ DONE
ScheduledSend   DRAFTED ─Approve─▶ APPROVED ─time−60 s─▶ COUNTDOWN (Cancel) ─time─▶ SENT | CANCELLED   (D1, D2)
LabCheck        on each new LabResult: compare with range and history ─▶ FLAGGED (notification + Why?) | OK
CheckIn         every N hours: find due items in the graph ─▶ NUDGED (≤ M a day) | NOTHING_DUE
FallWatch       WATCHING ─fall─▶ ASKING (ring, 30 s) ─I'm OK─▶ WATCHING · ─timeout─▶ CONTACTING (call + text) ─▶ WATCHING
```

### 3.4 Autonomy levels (R35)

| Level | Examples | Runs on its own? |
|---|---|---|
| **Inform** | Notification, nudge, health flag | Yes, for jobs the user created or turned on; at most M a day |
| **Alert** | Ringing, full-screen alert (needs the user's one-time grant on Android 14+) | Yes, for the same jobs |
| **Act on the phone** | The phone tools: T0 at once with Undo; T1 after a tap (which may be a notification button) | As the tiers say |
| **Contact others** | Text, email, a call | Only as the user approved it: the exact action when asking, or a standing rule (fall → emergency contact). Countdown with Cancel first. Calls never start on their own except the fall alert. (D1) |

**Rules:**
- The level comes from the action type in code, never from a model.
- **Standing rules** ("text Sarah if I fall and don't answer") are listed in settings and can be revoked.
- One switch turns off every automatic action.

### 3.5 Decision traces (R37)

```
Decision {kind, jobId, step, rule, level, approvedBy: tap|standing_rule|not_needed, at, outcome}
  ──BECAUSE──▶ Record | Fact | Message        (the evidence that triggered it)
  ──ABOUT──▶ Entity
  ──PRECEDENT──▶ Decision                       (earlier decisions on the same job kind and entities)
```

Example: *"Rang at 8:30 because the 8:00 Zolvex dose wasn't marked taken (rule: escalate after 30 min). Outcome: Taken at 8:41."*

Precedents adjust timing ("you usually take it by 8:45, so escalate at 8:50") and stop repeating a suggestion the user rejected unless its facts changed. Every notification and automatic action has **Why?**, which opens the trace.

### 3.6 Health and safety watches (R36)

- **Lab flags are facts, not diagnoses.**
  - Example: *"LDL 4.9 mmol/L is above the range on your report (0–3.0), and higher than in March (4.1). Worth asking your doctor."*
  - Rules check two things: outside the printed range, or moving the same way across 3 results. No risk scores.
- **Medicines:** remind → escalate after 30 minutes → offer **Call doctor** after 3 misses in 7 days.
- **Appointments:** reminders the day before and 1 hour before, with directions and **Call clinic**; the prep brief (R28).
- **Fall detection** (opt-in):
  - Free fall (about < 0.4 g for ≥ 200 ms), then an impact (about > 2.5 g within 1 s), then no movement for about 20 s. These starting thresholds will be tuned on recorded motion (B15.4).
  - A dropped phone looks like a fall; the no-movement window removes the cases where the user picks it up. A watch would be better.
  - Android doesn't let apps call emergency numbers directly, so Brain2 calls and texts the **emergency contact** and shows a button that opens the dialer with the local emergency number.

### 3.7 Privacy

- Health records, health jobs and their decision traces never leave the phone.
- Background work that needs a model and isn't about health may use cloud Gemini only with D3 (b): names hidden, health lines stripped, listed in the ledger.
- Gemini Nano is used only while Brain2 is on screen (AICore rule).
- Every automatic action is in the Activity log and the decision traces.

**What leaves the phone today (checked in the ledger of the phone run, 2026-11-29):**

| Request | When | What is sent | Ledger |
|---|---|---|---|
| Learning a source part or a chat message (cloud) | Each part of a note, document, event or contact; each message of a memory-agent turn | relate-memory's extraction instructions, what memory knows that matters (entities, facts, preferences), and the one part or message: every known name a token (e.g. `I live in [NAME_1]`), phone numbers and emails tokens too | feature `memory` |
| The memory agent (cloud) | Each model call of a turn (one, or more with tool calls) | Brain2's instruction and the memory guidance; what memory recalled (facts, preferences, past answers, earlier messages, source parts, each named); the last 6 turns; the question; tool calls and results: names tokens, health lines dropped | feature `ask` |
| Nothing | A source about health, the name check, the phone agent, phone commands | Learned or answered by Gemini Nano on the phone | none |

In the run, 13 requests left the phone (9 learning, 4 agent); none held a name or health word of the test data. The only real name in any payload was "Anna" in relate-memory's own extraction instructions, which use it as an example name.

### 3.8 The always-on loop: one inbox, timers, an outbox (R38)

"Always on" here means what the article [Building always-on agents](https://claude.com/resources/articles/building-always-on-agents) means: Brain2 sleeps, wakes for a short run when something happens, saves where it got to, and ends the run by sending one message, sending nothing, or asking a question. Nothing runs between wake-ups (R34.5).

```
 alarm · button tap · reboot · note/document saved · calendar / Health Connect change · the user's message
        │   (each one writes a row and returns at once)
        ▼
   Inbox (Room) ──▶ one worker ──▶ JobRunner (§3.3) ──▶ Outbox (Room) ──▶ dispatcher ──▶ notification · Home card
        ▲                              │      │
        │                              │      └── the job's step, data and next wake-up saved; a decision trace (§3.5)
   Timers (follow-ups, schedules) ◀────┘
        ▲
   the earliest due timer has one alarm; when it rings, it writes inbox events
```

**The five parts:**

| Part | In Brain2 | Rules |
|---|---|---|
| **Inbox** | `InboxEvent(id, source, sourceId, kind, payload, jobId?, needs, status, attempts, leaseUntil, createdAt)`, unique on `(source, sourceId)` (D7) | Every source writes a row and returns: the alarm, notification-button and boot receivers, the periodic check-in, a saved note or document, a calendar or Health Connect change, the user's message. A row delivered twice is applied once (R34.4). |
| **One worker** | WorkManager unique work `brain2-agent`; it claims one event at a time with a lease | Never two workers on the inbox. After a crash the lease runs out and the event goes back to waiting. Events that need Gemini Nano wait for the foreground (below). |
| **Timers** | `Timer(id, kind = FOLLOW_UP or SCHEDULE, jobId?, at, repeat?, lastFiredAt)` | A job's step sets follow-ups ("the day before the blood test"). Schedules repeat (the morning brief, check-ins, doses). A timer only writes an inbox event; it never runs a job. One exact alarm for the earliest due timer (WorkManager if "Alarms & reminders" isn't allowed, saying reminders may be late, R34.6). |
| **Memory** | The context graph, plus the job's own `data` | A run loads the job and the facts about the entities it names, a small index, and asks the context tools for more only when needed. Anything the next run needs is saved in the job before the run ends, so nothing depends on a long session. |
| **Outbox** | `OutboxMessage(id, jobId, eventId, level, title, text, buttons, decisionId, state, notBefore)` | The dispatcher posts by rules: quiet hours 22:00–08:00, the daily budget (D8), nudges due together merged into one notification, a message dropped if its item was done meanwhile. Alerts skip the budget and quiet hours. Every message has **Why?** (R37.3). |

**A run that needs a yes** (a T1 phone action, R35.3; a message to send, R35.4) ends with the job waiting at that step and a question in the outbox: **Confirm**, **Not now**, **Open**. The tap writes an inbox event that resumes the job where it stopped. **Open** shows the same preview card as Ask. In the background Brain2 never acts on the phone or contacts anyone without that tap or a standing rule.

**Which model a run may use:**

| What the run needs | In the background | With Brain2 on screen |
|---|---|---|
| Rules only: due dates, ranges, counts | Yes | Yes |
| Cloud Gemini to word or plan, names hidden, no health (D3 b) | Yes, with consent; in the ledger | Yes |
| Gemini Nano: a new note's names, anything about health | No. AICore refuses background use (`BACKGROUND_USE_BLOCKED`), even from a foreground service, so the event waits until Brain2 is opened; `ForegroundDrainer` runs it then | Yes |

Health jobs use rules only in the background and never the cloud (§3.7).

**A cloud run is short.** Brain2's instruction and tool list come first and never change, so they can be cached; the run starts a new ADK session with the job's step and the small index; nothing older than the run is needed, because the job's data carries it.

**The article's failure modes, and Brain2's answers:**

| Failure mode | Brain2's answer |
|---|---|
| Each source calls the agent itself: runs compete, and an event is lost if Brain2 crashes | Sources only write inbox rows; one worker runs |
| A slow handler is treated as failed | Receivers write a row and return; Android gives a receiver about 10 seconds |
| Two workers on one inbox duplicate work or overwrite state | WorkManager's unique work and the lease |
| A long session loses detail when compacted | One short session per run; the state lives in the job |
| Unattended runs act with the user's access | Background actions stop at Inform and Alert; phone and contact actions need a tap or a standing rule (R35). The agent holds no credentials: Firebase AI Logic with App Check holds the keys, and its tools are functions on the phone |
| Too many messages, or too few | The budget starts at 1 a day and follows what the user acts on (D8); a 30-day replay checks it (B15.7) |

**What exists today and where it goes:**

| Today | In the loop |
|---|---|
| `ProcessingQueue` (`Job` table) and `ForegroundDrainer` | Stay for processing notes; a note that finishes writes a `note_ready` inbox event, so jobs such as lab checks react to it |
| `ReminderWorker` | A Reminder job's follow-up timer (task 60) |
| `MorningBriefWorker` | A schedule; its notification goes through the outbox |
| Home's **Brain2 suggests** with **Done** and **Later** | The outbox's card on Home; Done and Later feed the budget |
| Confirm and Cancel previews in Ask | What **Open** shows for a run that needs a yes |
| The ledger and decision traces | A **Runs** view: each wake-up's event, job, step, model and message (or none) |

**First jobs on the loop (rules only, nothing sent):** the day before an appointment found in a document; 7 days before a prescription's repeat is due; the day someone said they would pay the user back (from the graph's fact and its quote).

**Built (2026-11-30, first slice, `agent/loop/`).** Opt-in as **Check-ins** on the You page.
- **The loop:** the inbox with de-duplication and a lease, the one worker, follow-up and schedule timers (a check-in every 3 hours), the outbox, and "What check-ins did".
- **Pacing:** quiet hours, the daily budget (decision 16), and merging up to 2 messages per notification.
- **Answers:** Open (shows Ask's preview) and Not now; swiping a notification away counts as ignored.
- **Jobs:** the appointment and repeat jobs.
- **Privacy:**
  - Delete everything empties loop.db and removes check-ins still showing.
  - Check-ins are hidden on a secure lock screen (whatever the phone's lock-screen setting) and stay on the phone (not mirrored to a watch).
  - A notification opens its message only with that message's random token.
- **Reviewed** before merging; the fixes:
  - a message held overnight is worded again when shown;
  - a failed read of the records changes nothing;
  - no retry loop when notifications are off;
  - Android 12's notification check;
  - follow-ups of a document restored from the trash come back;
  - a merged notification's answer counts once.
- **Checked on the reference phone with Brain2 in the background:**
  - it woke on its timer and posted one merged nudge;
  - its button opened the calendar preview;
  - Not now and the budget were recorded;
  - turning it off and on planned again;
  - opening Brain2 twice in an hour planned once.
- **Tests:** `LoopRulesTest`, and B15.7 as `LoopReplayTest` (30 days: 4 notifications, none in quiet hours, none repeated, none stale).
- **Not yet:**
  - **Exact alarms:** timers use WorkManager, so a nudge can be minutes late while the phone dozes.
  - **Inbox tests:** B15.8's database cases (a lease running out, two kicks) were only checked by reading loop.db on the phone, not by JVM tests (Room needs a device).
  - **Jobs:** the money-owed follow-up.
  - **Models:** background runs with cloud Gemini (task 72).
  - **Morning brief:** it still posts on its own, not through the outbox.

### 3.9 Think ahead: the agent notices what you forgot (R39)

Rules can remind; they can't notice. Think ahead is the model's own judgement, inside the loop of §3.8: each new item gets one look from cloud Gemini, which decides by itself whether there is one thing the user will probably need to do or know before it that nobody wrote down (decision 17).

```
reminder set · document read · note about something coming up
        │  the plan (§3.8) finds items not thought about yet: at most 5 a plan, each once
        ▼
THINK event ──▶ seal (names → tokens) ──▶ ledger ──▶ Gemini 4 Hydrogen (JSON) ──▶ names back ──▶ outbox (quiet hours, budget)
                                                            │
                                         "say nothing" (most items) · or one question + why + an offered reminder
```

- **What it looks at:**
  - open reminders with a time, and appointments found in documents, in the next 30 days;
  - notes from the last 3 days that mention a time ahead.
  - Never the reminders it suggested itself.
- **What it may say:** one short question, never advice ("Did the clinic say to fast?"). The only thing it can offer is a reminder, which opens Ask's preview for Confirm.
- **Privacy:**
  - everything goes through `CloudPayload.seal` and the ledger, like every cloud feature;
  - health items are included only because the user turned it on (decision 18);
  - Brain2 puts back only names that were actually sent: an answer with an unknown token is dropped.
- **Freshness:** a question waits in the outbox like any check-in. It is dropped when its item has passed, or when the reminder is done or deleted.
- **Built 2026-11-30 (`agent/loop/ThinkAhead.kt`).** On the reference phone it looked at 10 items and stayed quiet on 7. It asked about:
  - fasting before Maya's blood test;
  - online check-in for a flight;
  - a train ticket for a trip in Maya's notes.
- **Found while building, and fixed:** the hide list hid everyday words that a small model had learned as names ("Blood", "Please"). It also hid "Blood" as a part of "Blood Sciences", so the cloud read "[NAME_6] test". Everyday words are now never names, nor parts of names. First names and common surnames that are also words stay hidden.
- **With the context graph (decision 20, built 2026-11-30):** `memory/adk/ThinkAgent.kt`.
  - The rules are the agent's instructions; the message is short and names only the item, because memory is preloaded by searching with it.
  - The instructions say what to search for: what this kind of thing depends on.
  - Results on the phone:
    - a passport note elsewhere in memory turned "check in online?" into "your passport expires on 20 January 2027, have you checked Portugal's validity rules?";
    - it noticed the phone's old copy of Maya's letter says Thursday for a Friday;
    - it followed up Jonah's loan.
- **The evening look-ahead (decision 21, built 2026-11-30):** a `LOOK` event from a daily 18:00 schedule.
  - It sends tomorrow's items and the home town (`NoteMemory.home()`) with Google Search grounding, recorded in the ledger as `look_ahead`.
  - The answer is `SAY:`/`WHY:` or `NOTHING`.
  - A finding opens in Ask as a web answer card with sources and the Search-suggestions widget.
  - On the phone it found a bus strike affecting tomorrow's walk.
- **Found and fixed while testing:**
  - the privacy wrapper's built-in health-word filter removed "Blood test" even with an empty health list, so `HealthGuard.NONE` now exists for Think ahead only;
  - "Visa", "ONE" and other everyday words had been learned as names;
  - the home town hid as a part of longer names;
  - look-ahead findings were dropped as "gone" by the outbox.
- **Asked in the chat (R39.9, built 2026-11-30):** `ChatViewModel.prepareFor` and `lookTomorrow`.
  - They call the loop's `thinkAbout` and `lookAt` directly, so the chat and the loop think the same way.
  - Ask's general memory agent had answered "…before my flight to Lisbon?" with an unrelated note about a deposit, because it searched only for "flight Lisbon". Through Think ahead it found the passport (4 memory searches).
- **Reviewed before merging** (PR #38); fixed:
  - **The look-ahead's readable town** had un-hidden any name containing it. Now only places and the town itself are readable. People and organisations stay hidden whole, and `CloudPayload.seal(readable = …)` only stops the town being hidden as a part.
  - **Grounded text** is never logged or saved in the chat, and the stored answer is deleted once shown or once its plan has passed.
  - **A finding is tied to its plan:** it's keyed by the plan, dropped if the plan is done, and its title carries a fixed date.
  - **A known person's everyday-word surname** ("Low") is still hidden.
  - **Smaller fixes:**
    - the evening look stays at 18:00 across clock changes;
    - turning Think ahead off drops its queued messages;
    - offline at 18:00, it tries again until 22:00;
    - a non-JSON answer falls back to the plain request;
    - health titles are sent only as "An appointment".
- **Found with a synthetic passport (SynID research dataset, local test only):**
  - The document's ALL-CAPS labels (PLACE, EXPIRY, GIVEN NAMES…) were learned as names. They are everyday words now, and a name made only of them isn't one.
  - A token memory stored as a place, `[PLACE_13]`, made the leak check stop every request. Hiding and checking now skip Brain2's own tokens, and a token-shaped string is never a name.
  - With those fixed, memory showed Gemini the passport (valid until 2034), and it correctly asked nothing about it.
- **Not yet:**
  - answers to Think ahead's question becoming memory (Connect the dots does this, §3.10);
  - Google Maps grounding (travel times);
  - choosing a different look-ahead hour;
  - stopping memory learning from storing an unrestored token as an entity (the hide list now ignores such entries).

### 3.10 Connect the dots: a few pieces, put together (R40)

The idea (the user's): a second brain doesn't need to record a whole life. It needs to remember small pieces, connect them into the bigger picture, and ask when something is missing, the way a friend gets to know you through occasional conversations.

- **When:** each note that is ready (written, saved or edited; not a document, not Brain2's own answer notes), with Think ahead on. The note offers a CONNECT event to the loop (§3.8).
- **How:** `LoopRunner.connect` runs `ThinkAgent` with its own instruction (`ThinkAgent.CONNECT`) and `ThinkAhead.connectRules`. The agent sees what memory preloads for the note and searches memory (all sessions) for other pieces from other days. It answers JSON: say or not, one question, the pieces (each with its day), why.
- **Checks in code:** fewer than two pieces, or pieces all from one day, are not a connection (`parseConnect`); a token that wasn't sent drops the question; the same question isn't queued twice in 14 days.
- **One at a time:** the agent is shown its recent questions with their state (waiting, yes, no, put off). A sharper guess replaces the one still waiting. A Connect question is posted on its own notification (Pacing), so **Yes**, **No** and **Not now** fit. It expires after a week, and it's dropped if its note is deleted.
- **The answer becomes memory:** Yes or No adds a note, *"Brain2 asked me on 30 November 2026: “…” I said yes."*, which memory learns like any other. It counts as acting on the check-in (the budget, decision 16).
- **Limits:** at most 12 notes connected a day (`Loop.CONNECT_PER_DAY`, counted by thoughts, not skips). Never about health, sexuality, religion, politics or other people's private lives (the instruction). Documents aren't connected yet; their dated items go to Think ahead.
- **Tested on the reference phone (2026-11-30):** three notes, backdated to Monday, Wednesday and Friday, added one by one.
  - After the first, it linked the business wish with a freelance contract from May.
  - After the third, it asked *"Since you're unhappy with your job, are you thinking of turning your freelance work into a startup or starting something new?"*, naming all three days.
  - Yes saved the answer note; Ask then answered *"What am I planning to do about my work?"* from it.
  - The first run showed the need for the waiting question to be refined: the later notes said "nothing to ask" because a question was already waiting. Showing the agent its waiting question fixed it.

## 4. Android constraints

| Constraint | Effect on the design | Checked? |
|---|---|---|
| Background apps are paused, then closed | Wake-ups instead of a running agent | Known platform behaviour |
| Exact alarms need "Alarms & reminders" access (Android 14+) | Settings card; WorkManager fallback says it may be late | To verify on the phone |
| Full-screen alerts need a one-time grant on Android 14+ unless the app is a calling or alarm app | Settings card; a heads-up notification with ringing without it | To verify |
| Apps can't call emergency numbers (`ACTION_CALL`) | Dialer prefilled; the emergency contact is called instead | Android docs |
| Gemini Nano runs only in the foreground | Rules in the background; Nano for wording when Brain2 is open | Brain2's own tests (debug hook note) |
| Alarms are cleared on reboot | Reschedule from `AgentJob.wakeAt` at boot | Android docs |
| The fall watch needs a foreground service (health type) and a sensor or activity permission | Opt-in, permanent notification | To verify |
| Sending texts needs `SEND_SMS` (Play Store: messaging apps only) | Personal build; D2 | Play policy |
| Apps can't lower the alarm volume below a minimum (6/16 on the test phone) | Undo reports it; already handled in the phone tools | Seen on the phone, 2026-11-29 |

## 5. Testing (B15)

Following the blog post's advice: nobody waits two weeks to test a job. Jobs are tested by starting them at a step and feeding them events.

| Bench | What | Pass |
|---|---|---|
| B15.1 | ADK memory agent against today's agent on the demo questions | Same answers or better; a trace for every answer; no names or health lines in any cloud payload (leak assertions, R9.4) |
| B15.2 | Job scenarios with a fake clock (JVM unit tests): ignored dose, snooze twice, reboot mid-job, an event delivered twice, a 48-hour wait | The expected steps, actions and decision traces |
| B15.3 | Lab rules on synthetic series (no real data) | Every out-of-range or 3-in-a-row trend flagged, nothing else |
| B15.4 | Fall detector on recorded motion: phone drops, sitting down hard, simulated falls | Report true and false alarms honestly; tune thresholds |
| B15.5 | On the phone: each job kind end to end, with Brain2 closed and after a reboot | Fires on time (± 1 min with exact alarms), buttons work with Brain2 closed |
| B15.6 | Sources and privacy on the phone (`SourceEvidenceTest`, scripted model, no network): a move ends the old home; editing it out brings it back; deleting a note removes only its facts; an email from Anna never changes the user's facts; names never reach the cloud model; health is learned on the phone | **6/6 pass** (2026-11-29). A phone run with test data confirmed the same through the app, and the ledger showed every request sealed |
| B15.7 | Message volume: 30 synthetic days of Maya replayed with a fake clock, with scripted taps (acts, ignores, Later) | Never more than the budget, none in quiet hours, no message twice, no message about an item already done; report how many were acted on |
| B15.8 | The inbox (JVM tests): the same event twice, a crash mid-run (lease runs out), two kicks at once, a Nano event in the background | Applied once; picked up again after the lease; one worker; the Nano event waits for the foreground |

## 6. Proposed relate-memory changes (for the library owner)

relate-memory is public and generic: none of this names Brain2. Each change goes into Python and Kotlin together (shared SQL/Cypher through `export_shared.py`, `tool_specs.json`, golden parity tests). These are proposals; nothing is changed in the library without the owner's yes.

| # | Change | Why |
|---|---|---|
| L1 | **Document source**: `Document` and `Chunk` nodes; extraction from a document with each fact linked to its chunk | Facts can only come from chat messages today (the gap the user listed) |
| L2 | **Direct import of structured records**, without a model: `importRecords(type, rows)` with identity keys and entity linking | Calendars, contacts and health logs are already structured |
| L3 | **Typed fields in the ontology** (types, required, identity, `sensitive`), with extraction output checked against them | Ids, dates, amounts and units need fields, not phrases |
| L4 | **Decision traces** as a generic layer (`Decision`, `BECAUSE`, `ABOUT`, `PRECEDENT`) next to reasoning traces | Reasoning traces record answers; decisions record actions, rules and approvals |
| L5 | *Optional:* an **ontology draft from a use-case description**, reviewed by a person | Quick start for other domains |
| L6 | *Optional:* an **ADK add-on module** (`relate-memory-adk`): the six tools, the context hook, turn saving, and an ADK `MemoryService` | Any Android ADK app gets relate-memory without MCP; the MCP server covers remote agents |

Brain2's side (tasks 58–68) is written against these interfaces. Until L1–L4 exist, Brain2 keeps documents and records in Room and links them by entity name.

**Status with relate-memory 0.2.0 (2026-11-29):**
- **L1 done** as *sources* (`addSource` with kind, title and author; parts; forgetting on edit and delete). Brain2 uses it.
- **L6 done** as `relate-memory-adk` (`RelateMemoryService`). Brain2 uses it.
- **L2 open:** the library says structured records are better written as facts directly; until then Brain2 sends calendar events and contacts as one-line text sources.
- **L3, L4, L5 open.**

**Found while building on 0.2.0 (proposals, not changed):**
- **L7: give up on a part.** A part whose model call fails stays pending for ever; Brain2 keeps its own attempt counts and skips a source after 6 failures or a refusal, per run. A way to mark a part as failed (and list them) would let every app stop retrying a refusal.
- **L8: a tool-round limit in the ADK service.** `agent()` has no limit on tool rounds (ADK's default allows 500 model calls); Brain2 builds its own `LlmAgent` to add one. An option on `agent()` would help.
- **L9: the summary tool's model.** `summarize_conversation` calls the Memory's own model, outside the agent's model; an app with a privacy wrapper on the agent's model has to leave it out. Letting it use the agent's model, or saying so in its doc, would help.
- **L10: the graph viewer on a phone.** Brain2 restyles it from outside (`GraphSkin`: CSS variables, Brain2's chips, controls that wrap). What CSS can't reach: dense neighbourhoods collapse into a cluster (layout spacing and collision); the overview says "`<user id>`'s memory" (a display name option would help); the controls' phone layout (filters and legend wrap rather than scroll out of sight) could be the default; documenting the CSS variables as a supported theming surface would keep app skins from breaking.
- **L11: extraction names from sentence starts.** A small model learns "Lent Jonah" or "Paid Priya" as people ("Lent Jonah £60 last Tuesday"); the agent then can't connect the note to Jonah. Brain2 tidies names before sealing, but the junk entities stay in the graph (the viewer even flags them "same?"). A rule in the extraction prompt, or merging such an entity into the name after the verb, would fix it at the source.
- **ADK (not the library): a before-model callback's changed request is ignored** by ADK for Kotlin 1.6.0, so limits set there never apply. Brain2 applies its limits in a wrapper around the model instead.

## 7. Phases

0. **Package refactor** (task 57, §8): done (merged).
1. **ADK agent** (58): done. Built on relate-memory-adk's service rather than as a separate trial (§3.1); phone checks in §5.
2. **Always-on loop and job engine** (69, 70, 59): inbox, one worker, timers and outbox (§3.8); Room table, runner, wake-ups, reboot, fake-clock tests (B15.2, B15.8).
3. **Reminders v2** (60): on time, with Call, Text, Snooze and Done buttons.
4. **Medicine and appointment jobs** (61), with decision traces and Why? (62).
5. **Context graph import** (63–64): **63 done** (notes and documents as sources, with migration). **64 partly done**: calendar and starred-contacts connectors, the `find_documents` context tool; typed records (LabResult, Medication, Appointment), Health Connect and the other context tools wait for L2/L3.
6. **Lab checks** (65), **check-ins** (66), **scheduled sending** (67, after D1 and D2), **fall watch** (68, after D5).
7. **First jobs on the loop** (71): appointment day-before, repeat due, money owed, rules only; message volume checked (B15.7). **Background cloud runs** (72, after D3).

## 8. Code layout (refactor, task 57)

**Today:** two styles are mixed.
- Some packages are by layer:
  - `ui/` holds 23 screens from every feature.
  - `ai/` holds the model client plus the prompts and schemas of every feature.
  - `genui/` mixes briefs, screens and data.
- Others are by feature (`health/`, `chat/`, `agent/device/`).
- Health alone is spread over `health/`, `extract/`, `genui/` and `ui/`, and there are two `LabScreen.kt` files (`genui/` and `ui/`).
- The benchmarks in `spike/` ship in the release app.
- `pipeline/JobQueue` already uses the word "job" for note processing.

**Built** (2026-11-29, tasks 57.1–57.6): package by feature (the usual layout for a one-module Android app), plus a `core` that knows no feature. The README's *Project layout* lists every package. Where it differs from the first plan:
- **`agent/` keeps its name** (not `agents/`), so the phone tools and the Do Not Disturb worker didn't move.
- **`capture/` and `launcher/` stay top-level.** The home-screen widget, the Quick Settings tile and the share target are found by class name, so moving them would remove a placed widget or tile.
- **`chat/`, `retrieval/` and `pipeline/` keep their names.** Each was already one feature.
- **The reminder and morning-brief workers stay where they were.** WorkManager stores worker class names, so a reminder already queued on a phone still fires.
- **`config/` stays outside `core`.** Its `Policy` also holds the ranker's weights. `AiClient` reads only a small `ModelPolicy`.
- **`AiClient` is split by feature.** Each feature has one `*Model.kt` with its prompts, answer schema and model calls, as `AiClient` extension functions. `AiClient` keeps the building blocks: `onDevice`, `cloud`, `cloudWithFallback`, `onDeviceText` and `cloudText`.
- **Maya's demo notes reader is `demo/DemoNotes.kt`,** because the release build's demo memory uses it. The benchmarks and the model lab are in `src/debug`.

**Rules**
1. **A prompt or schema lives with the feature that uses it.**
   - The device prompt and `DeviceIntent` move to `agents/device/`, the health prompts to `health/`, the router prompt next to `Router`.
   - `core/ai` keeps only the client.
2. **`core` imports no feature package.** `CoreImportsTest` checks it.
3. **Names tell things apart.**
   - The A2UI builders are `HealthSurface`, `LabSurface` and `MedSurface`.
   - `JobQueue` became `ProcessingQueue`. Its Room table keeps the name `Job`, so no database migration is needed. Room's schema history moved with the database to `app/schemas/app.brain2.core.data.Brain2Database`.

**How it was done**
- Four commits on the `package-refactor` branch:
  1. moves only (a check of the diff found no changed line besides packages, imports and class paths);
  2. the `AiClient` split (the 14 prompts and 9 schemas checked against the old files);
  3. the benchmarks to `src/debug`, the renames, and `CoreImportsTest`;
  4. these docs.
- Both apps, the unit tests and the on-device tests build. The release APK has no benchmark class.

## Sources

- Anthropic, *Building always-on agents* (2026-11-13): https://claude.com/resources/articles/building-always-on-agents
- ML Kit GenAI overview (inference only with the app in the foreground; `BACKGROUND_USE_BLOCKED`): https://developers.google.com/ml-kit/genai
- Google Developers Blog, *Build long-running AI agents that pause, resume, and never lose context with ADK* (2026-05-12): https://developers.googleblog.com/build-long-running-ai-agents-that-pause-resume-and-never-lose-context-with-adk/
- ADK for Kotlin (README: Android modules, Firebase / ML Kit / LiteRT-LM backends, `@Tool`, sessions, OpenTelemetry): https://github.com/google/adk-kotlin
- Neo4j on context graphs and decision traces: https://neo4j.com/blog/agentic-ai/context-graph-ai-agent-memory/ · https://neo4j.com/blog/agentic-ai/what-is-context-graph/ · https://neo4j.com/blog/agentic-ai/context-graph-decision-traces/
- Android: exact alarms (https://developer.android.com/develop/background-work/services/alarms/schedule) · full-screen intent limits (https://developer.android.com/about/versions/14/behavior-changes-14) · `Intent.ACTION_CALL` (https://developer.android.com/reference/android/content/Intent#ACTION_CALL) · foreground service types (https://developer.android.com/develop/background-work/services/fgs/service-types) · Health Connect changes (https://developer.android.com/health-and-fitness/guides/health-connect/develop/sync-data)
