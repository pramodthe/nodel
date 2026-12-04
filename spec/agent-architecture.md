# Brain2 agent architecture

> **Note (4 Dec 2026):** this spec was written for the Gemini / Firebase AI Logic version of Brain2. The models are now Qwen3.5-4B on the phone's NPU and an optional Fireworks cloud tier with the user's own key; Firebase is gone. The design otherwise holds. See the README's [The models](../README.md#the-models-what-runs-where-and-why) section.

> Status: **built** (2026-11-22), except the multi-step planner (§3.4). **Next:** [`agent-v2.md`](agent-v2.md) moves the agents to Google ADK and adds durable jobs that act on events (2026-11-29, proposed). It extends R29 (context-graph agent) and R31 (device actions) in [`requirements.md`](requirements.md). §0 records the decisions; the rest is the design they came from.

## 0. Decisions (made and built)

| # | Question | Decision | Why |
|---|---|---|---|
| 1 | Function-calling model | **Rules → FunctionGemma (optional) → Gemini Nano → cloud Gemini on tap.** | The FunctionGemma Mobile Actions model is gated on Hugging Face (Gemma terms), so Brain2 can't download it for users without shipping a token. Phone control must therefore work on Nano alone. FunctionGemma switches on when the user adds the file (You → Add the FunctionGemma model, or `adb push`). |
| 1a | FunctionGemma's role | **Only for its seven tools, never as the router.** | Its training set (google/mobile-actions, 9,654 rows) has **no "no action" examples**: it always calls a tool. Asked "Why did I turn down Leeds?", it would still return a calendar event or an email. The router decides first. |
| 2 | Cloud fallback for commands | **Only when the user taps "Try with Gemini in the cloud".** Native function calling, request sealed by `CloudPayload.seal` (names → tokens), listed in the ledger as `device`. | Private by default; the user chooses each time. |
| 3 | Tool scope | **40 tools** in `agent/device/DeviceTools.kt`: 20 at first, `open_website` and `search_in_app` on 2026-11-24, and 18 more on 2026-11-29 (find my phone, vibrate, ring/vibrate/silent, battery, Do Not Disturb, ringtone/alarm/notification volumes, brightness, auto-rotate, flashlight strength, turn an alarm off, snooze, record a video, play music, copy, share, look up a contact, share the location, move or delete an event). Invites with guests are still left out (they need other people's emails; Brain2 never invites). | Most tools work with normal permissions or none. Do Not Disturb and silent mode need "Do Not Disturb access", and brightness and auto-rotate need "Modify system settings". The card explains which and opens the settings page; the user turns it on, never Brain2. |
| 4 | "Turn on a light" | **The phone's flashlight.** Smart-home lights (Google Home APIs) after the hackathon. | The Home APIs need a Google hub and Matter devices, and the Developer Console isn't open for registration. |
| 5 | T0 without confirmation | **Yes, with an Undo button** (flashlight, volume) or an "Open Clock" link (timers). | One tap is too much for "turn on the torch"; everything T0 is harmless or read-only. |
| 6 | General agent | **Gemini Nano on the phone; cloud Gemini only on tap** ("Ask Gemini in the cloud", redacted, ledger `general`). It never sees the user's notes. | Same privacy rule as everything else. |
| 7 | Multi-step planner | **Rules only (2026-11-24).** A message that splits into 2–4 parts the rules each parse completely runs as that many steps, one card each. A model-written plan is not built. A short reply to the device agent's question also finishes a request ("Set an alarm" → "What time?" → "6:30"). | Deterministic, no model call, and nothing runs that a single command couldn't. A model planner needs per-request cloud consent and a checklist UI. |
| 8 | Alarms on a later day | **Become a Brain2 reminder**, and the card says why. | Android's `ACTION_SET_ALARM` only rings at the *next* occurrence of a time. |
| 9 | Build | **arm64-v8a only.** | Brain2 needs Gemini Nano, and its native libraries are built for arm64. The debug APK went from 385 MB to 185 MB. |
| 10 | Telling vs asking (2026-11-25) | **A sixth route, `SAVE`: kept at once as a note, with Undo.** Rules catch "remember that…", "note: …", "add a note to…" and plain statements (no question, no request, no chit-chat, at least three words, a verb of being/having/doing/saying or a possessive; a number alone doesn't count). Nano's router (`route.v4`) can also answer `save`, but never for a request or a question: then it is asked again without that option (B14 run 4). "Remember to…" stays a to-do. The card offers *Undo* and *I was asking*, which delete the note and what was learned only from it; *I was asking* then routes the message again with `save` turned off. | One box on Home only works if a statement is kept instead of searched for. Saving a note is what Write does without a confirmation, and it's undoable. A 256-phrase probe showed only intended changes. |
| 11 | One camera (2026-11-25) | **Gemini Nano sorts each photo on the phone first** (`photokind.v1`, image + text, `ONLY_ON_DEVICE`): meal → health agent (then Gemini in the cloud for calories); document or other → a photo note read by on-device OCR. If Nano can't look, the user picks. If Gemini says a "meal" isn't food, it becomes a photo note. | One way in for photos, without sending receipts and letters to the cloud to find out what they are. |

Found and fixed along the way: `DateResolver` read "7am" (no space) as 7 **pm**, which also affected reminders (regression tests added).

Code: `agent/Router.kt`, `agent/general/GeneralAgent.kt`, `agent/device/` (`DeviceTools` registry, `DeviceRules`, `DeviceValidator`, `DeviceExecutor`, `DeviceAgent`, `DeviceModel`, `FunctionGemma`), `chat/AgentCards.kt`. Benchmark: `spike/DeviceBench.kt` in the debug build (B14, §8).

## 1. Why "control the phone" doesn't work today

Tested on the reference phone: asking *"Turn on the flashlight"* in the assistant returns *"I couldn't find that in your notes"*. Five separate causes:

| # | Cause | Where |
|---|---|---|
| 1 | **No device tools exist.** The agent's allowlist has 10 tools, all inside Brain2: notes, to-dos, search. R31 (alarms, calendar, calls, maps…) was specified but never built (task 50 is open). | `agent/Agent.kt` → `enum class Tool` |
| 2 | **The agent is reached only through a regex.** A request goes to the agent only if it *starts with* "remind me", "add a to-do", "create a note", "mark…" and similar. Everything else, including "turn on the flashlight", goes to memory search. | `Agent.looksLikeAction`, `AskScreen.ask()` |
| 3 | **The assistant's mic records a voice note, not a command.** It opens voice capture, so spoken commands are saved as notes. | `AskScreen` → `onSpeak` → `screen = "voice"` |
| 4 | **Gemini Nano on Android has no function calling.** Firebase AI Logic's on-device mode supports text, image + text and structured output only. Tools and function calling are "not yet supported" on-device and don't fall back to the cloud. Brain2 imitates function calling with one structured-output schema (`AgentCall`). That works for about 10 tools (B4: 10/10), but it gives one tool per call, can't chain steps, and Nano has a burst limit of about 10 calls. | Firebase docs: *Hybrid on Android → features not yet supported* |
| 5 | **There is no general assistant.** Every input that isn't an action is treated as a question about your notes, and the answer prompt is told to refuse anything not in them. "What's the capital of Peru?" or "write a birthday message" can't be answered. | `AskEngine`, `answer.v5` prompt |

## 2. Goals

1. Talk or type a command ("turn on the flashlight", "set an alarm for 6:30", "what's on my calendar tomorrow?", "add lunch with Priya tomorrow at 1") and it **happens**: instantly when it's harmless and reversible, after one tap when it changes something, and never on its own when it contacts other people.
2. **Separate agents with one front door.** A router sends each turn to the right agent: device, memory, capture, general, or a planner for multi-step requests.
3. **Private by default.** Commands are understood on the phone. The cloud is a fallback, sees only redacted text, and is logged in the ledger like today.
4. **One tool registry**: each function is defined once, with its schema, tier, permissions, executor and undo. Every model (on-device or cloud) and the validator read from it.

## 3. Architecture

```mermaid
flowchart TB
  IN["Assistant input<br/>text · voice (on-device speech-to-text)"] --> RT

  subgraph Phone["On the phone"]
    RT{"Router<br/>rules fast path + Nano structured output<br/>(intent added to the existing parse call)"}
    RT -->|DEVICE| DA["Device agent<br/>FunctionGemma 270M · LiteRT-LM<br/>(fallback: Nano structured output)"]
    RT -->|MEMORY| MA["Memory agent<br/>AskEngine + context graph + GenUI (today)"]
    RT -->|CAPTURE| CA["Capture<br/>'remember that…' → note pipeline (today)"]
    RT -->|GENERAL| GA["General agent<br/>Nano PREFER_ON_DEVICE"]
    RT -->|PLAN| PL["Planner<br/>multi-step requests"]

    DA --> TR
    PL --> TR
    MA -. "actions found in answers" .-> TR
    subgraph TR["Tool layer (deterministic code)"]
      REG[("Tool registry<br/>schema · tier · permission · executor · undo")]
      VAL["Validator<br/>allowlist · args · DateResolver · contacts on device"]
      POL["Policy<br/>T0 run · T1 confirm · T2 user sends"]
      PB["Permission broker<br/>just-in-time, with fallback intent"]
      EX["Executors<br/>Android APIs and intents"]
      AU[("Audit + undo + decision trace")]
      REG --> VAL --> POL --> PB --> EX --> AU
    end
  end

  GA -. "long or world-knowledge answers<br/>(consent, redacted)" .-> CL
  PL -. "plan with function calling<br/>(redacted)" .-> CL
  DA -. "fallback when on-device fails validation<br/>(redacted)" .-> CL
  CL["Cloud Gemini via Firebase AI Logic<br/>ONLY_IN_CLOUD · native function calling<br/>CloudPayload.seal + ledger"]
```

### 3.1 Router

- **Fast path (no model):** exact command patterns: "flashlight on/off", "torch", "set a timer for N minutes", "open Wi-Fi settings".
- **Model path:** add `intent: DEVICE | MEMORY | CAPTURE | GENERAL | PLAN` to the `ParsedQuery` structured output that Ask *already* requests from Nano. That avoids a second Nano call, which matters because of the burst limit.
- When it's unsure between two intents, it asks: "Do you want me to set that up, or look it up in your notes?"
- The assistant's mic becomes **input to the assistant** (speech-to-text, then the router). The Home mic stays as "Speak a note".

- **Built (2026-11-25):** `Intent { DEVICE, KEPT_ACTION, MEMORY, GENERAL, HEALTH, SAVE }`. Order in `RouterRules.quick`: greeting → explicit save ("remember that…") → health / device commands → retrieval → Brain2 actions → device-like → health topic → strong general → personal question → world question → statement (`SAVE`) → Nano. See decision 10.

### 3.2 Device agent (function calling)

- **Model:** **FunctionGemma 270M** (Gemma 3 270M trained for function calling), running through **LiteRT-LM** on the phone.
  - Google publishes a *Mobile Actions* dataset and fine-tuning recipe for exactly this job: flashlight on and off, create a contact, send an email, show a map, open Wi-Fi settings, create a calendar event.
  - Fine-tuning raised Mobile Actions accuracy from 58% to 85%.
  - On a Galaxy S25 Ultra CPU: 288 MB int8, about 0.3 s to first token, about 550 MB peak memory.
- **Tools** are Kotlin `@Tool` functions in a LiteRT-LM `ToolSet`, with `automaticToolCalling = false`. The model *proposes* a call and Brain2's validator and policy decide whether to run it, the same "model proposes, code verifies" rule as the rest of Brain2.
- **Fallbacks, in order:**
  1. Nano structured output with a `DeviceCall` schema (no extra download, as today);
  2. cloud Gemini function calling over the redacted request, only with consent and logged in the ledger.
- **Fine-tuning plan:**
  - Start with the published Mobile Actions fine-tune for its 7 tools.
  - Then fine-tune on Brain2's full registry: about 1–2k examples generated from templates plus a model, with our own date and contact rules.
  - Convert to `.litertlm` and download on first use, like EmbeddingGemma today.

### 3.3 General agent

- Single-turn questions use **Gemini Nano** (`PREFER_ON_DEVICE`): facts, writing help, explanations.
- Multi-turn chat and world knowledge (optionally *Grounding with Google Search*) use **cloud Gemini** (`ONLY_IN_CLOUD`), because Firebase recommends the cloud for chat and tools. This needs consent once, and names are redacted first.
- It does **not** see your memory unless the router says the request mixes both (for example "what should I get Priya for her birthday?"). In that case the memory agent supplies a redacted summary and the general agent writes the answer.
- Health questions get general information only, never advice, as Brain2 already does.

### 3.4 Planner (multi-step)

- Example: "Plan dinner with Priya on Friday at 7 and remind me to buy flowers on Thursday."
- Cloud Gemini with **native function calling** over the redacted request and the tool registry returns a list of calls.
- Each call is validated on the phone and shown as **one checklist preview**: "Add calendar event · Add reminder". Confirm all, or untick some.
- Memory lookups the plan needs (`get_person`, `search_memory`) run on the phone, and only redacted results go back to the model.

### 3.5 Tool layer (shared by every agent)

- **Registry:** one Kotlin object per tool holds:
  - its name and description;
  - its parameter schema, emitted both as a LiteRT-LM `ToolSet` and as Firebase `FunctionDeclaration`s;
  - its tier and the permission it needs;
  - its executor, its undo, and a phrase for the audit log.
- **Validator:** the allowlist, argument types and ranges, dates resolved on the phone by the existing `DateResolver`, and contacts resolved on the phone. An ambiguous request gets a clarifying question instead of a guess.
- **Tiers:**

  | Tier | Rule | Examples |
  |---|---|---|
  | **T0** | Instant, harmless, reversible. Runs at once, with an undo toast. | Flashlight, timers, opening Maps or settings, media keys, reading the calendar |
  | **T1** | Changes your phone. Preview, then one tap to confirm. | Alarm, calendar event, reminder, note, contact |
  | **T2** | Contacts other people. Brain2 opens the app prefilled and **you** send. | Call, SMS, email, calendar invite with guests |

- **Permission broker:** asks for runtime permissions (calendar, contacts) the first time they're needed, with a reason. If you refuse, it falls back to an intent that opens the system app. Android 11+ needs `<queries>` entries in the manifest for these intents.
- **Audit:** every call writes an audit entry with an undo payload and a decision trace (R29.4): what was asked, which model proposed it, what was validated, and what ran.

## 4. Tool catalog (proposed)

**Device tools**

| Tool | Does | Android API | Permission | Tier | Undo |
|---|---|---|---|---|---|
| `flashlight(on)` | Torch on/off | `CameraManager.setTorchMode` | none | T0 | toggle back |
| `set_timer(seconds, label)` | Countdown timer | `AlarmClock.ACTION_SET_TIMER` (skip UI) | `SET_ALARM` (normal) | T0 | dismiss in Clock app |
| `set_alarm(time, label, days)` | Alarm | `AlarmClock.ACTION_SET_ALARM` | `SET_ALARM` (normal) | T1 | `ACTION_DISMISS_ALARM` (best effort) |
| `show_alarms()` | Open alarms | `AlarmClock.ACTION_SHOW_ALARMS` | none | T0 | — |
| `create_event(title, start, end, place, notes)` | Personal calendar event | `CalendarContract.Events` insert (fallback: `ACTION_INSERT` intent) | `WRITE_CALENDAR` (optional) | T1 | delete by event id |
| `read_calendar(from, to)` | "What's on tomorrow?" | `CalendarContract.Instances` query | `READ_CALENDAR` | T0 (read) | — |
| `find_free_time(day, duration)` | Free slots | Instances query + on-device logic | `READ_CALENDAR` | T0 (read) | — |
| `invite(title, start, guests)` | Event with guests | `ACTION_INSERT` + `EXTRA_EMAIL` | none | T2 | — |
| `create_contact(name, phone, email)` | New contact | `ContactsContract.Intents.Insert` | none (intent) | T1 | — |
| `call(person)` | Open the dialler | `ACTION_DIAL` (never `ACTION_CALL`) | none | T2 | — |
| `draft_sms(person, text)` | SMS draft | `ACTION_SENDTO smsto:` | none | T2 | — |
| `draft_email(to, subject, body)` | Email draft | `ACTION_SENDTO mailto:` | none | T2 | — |
| `show_map(query)` / `directions(to, mode)` | Maps | `geo:` / `google.navigation:` intents | none | T0 | — |
| `open_settings(panel)` | Wi-Fi, internet, Bluetooth, volume | `Settings.Panel.*`, `ACTION_REQUEST_ENABLE` | none | T0 | — |
| `media(action)` | Play, pause, next | `AudioManager.dispatchMediaKeyEvent` | none | T0 | — |
| `ringer(mode)` / `do_not_disturb(on)` | Sound mode | `AudioManager`, `NotificationManager` | notification-policy access (special) | T1 | restore previous |
| `open_app(name)` | Launch an app | `PackageManager` launch intent | `<queries>` | T0 | — |
| `take_photo()` | Camera, then a note | `ACTION_IMAGE_CAPTURE` | none | T0 | — |

**Brain2 tools (existing):** `add_action`, `complete_action`, `set_due_date`, `create_note`, `append_to_note`, `rename_note`, `trash_note`, `restore_note`, `list_actions`, `search_memory`, `get_person`.

**What Android won't allow:** apps can't switch Wi-Fi on or off themselves since Android 10, and `BluetoothAdapter.enable()` is deprecated, so those tools open the system panel instead. Screen brightness needs the special "modify system settings" permission. It's left out unless we decide otherwise.

**Smart-home lights (later):**
- "Turn on the living-room light" needs the **Google Home APIs for Android**. That means Google account OAuth, a Google hub that supports the Home APIs, and Matter devices such as on/off and dimmable lights and plugs.
- An unverified app works for up to 100 registered test users. The Home Developer Console isn't open for registration yet.
- Suggested tools: `home_device(name, on)` and `home_brightness(name, level)`, both T1. On the phone, "turn on the light" means the **flashlight** until this exists.

## 5. Choosing the function-calling model

| | A. FunctionGemma 270M (LiteRT-LM) | B. Cloud Gemini (Firebase AI Logic) | C. Gemini Nano structured output (today) |
|---|---|---|---|
| Runs | On the phone, offline | Cloud | On the phone |
| Real function calling | **Yes**: native tool calls and parallel calls (`ToolSet`, OpenAPI tools) | **Yes**: the best accuracy, multi-step and parallel | No: one JSON object in a fixed schema |
| Privacy | Raw text stays on the phone | Must be redacted (`CloudPayload.seal`), consent, ledger | Raw text stays on the phone |
| Accuracy | 85% on Mobile Actions after fine-tuning; needs our own fine-tune for Brain2's tools | Highest | Good for about 10 tools; gets worse as tools are added |
| Cost | 288 MB download, about 550 MB RAM while loaded, about 0.3 s first token | Network, quota (free-tier per-minute limits seen in B13) | Shares Nano's burst limit with extraction and Ask |
| Work | Add LiteRT-LM, download and verify the model, `ToolSet` adapter, then fine-tune (Colab) | `FunctionDeclaration`s from the registry and a redaction round-trip | Extend the schema |

**Recommendation:** use all three:
- **A** first for device commands (private, fast, offline: a strong hybrid story);
- **C** while the FunctionGemma model is still downloading, or on phones without it;
- **B** only for the planner, and as a fallback with consent.

Routing, validation, tiers and execution are the same code whichever model proposed the call.

## 6. How turns flow

| You say | Router | What happens |
|---|---|---|
| "Turn on the flashlight" | DEVICE (fast path) | `flashlight(on)`, T0, runs at once. Reply: "Flashlight on", with an undo chip. |
| "Set an alarm for 6:30 tomorrow" | DEVICE | FunctionGemma → `set_alarm(06:30, …)`. Date resolved on the phone. Preview card, then **Set alarm**. |
| "Add lunch with Priya tomorrow at 1 at Bond Street café" | DEVICE | `create_event(...)`, preview (an EventForm, as today), confirm, written to the calendar. Linked to Priya in the graph. |
| "What's on my calendar tomorrow?" | DEVICE (read) | `read_calendar`, shown as a Timeline card. Calendar data never leaves the phone. |
| "Text Daniel I'm running late" | DEVICE | `draft_sms(Daniel, …)`, T2: Messages opens prefilled and **you** send. |
| "Why did I turn down Leeds?" | MEMORY | The memory agent, unchanged (decision card + cited answer). |
| "Remember that Rosa's birthday is 3 March" | CAPTURE | Saved as a note and run through extraction. |
| "What's the capital of Peru?" | GENERAL | Nano answers on the phone. |
| "Plan dinner with Priya Friday at 7 and remind me to buy flowers Thursday" | PLAN | The cloud planner (redacted) returns `create_event` + `add_action`; a checklist preview; confirm. |

## 7. Privacy and safety rules (unchanged principles)

- Raw text is understood on the phone. Anything sent to the cloud goes through `CloudPayload.seal`: names become tokens, the leak assertions run, and the request is written to the ledger. Arguments come back with tokens and names are restored on the phone.
- Contacts and calendar contents are read on the phone only and are never sent to the cloud. The planner sees tokens such as `[PERSON_1]`, never phone numbers or event titles.
- Brain2 never calls, texts, emails or invites on its own (T2). Every T1 action needs one tap. Every action is audited and undoable where Android allows it.
- No accessibility-service control of other apps (no tapping or reading other apps' screens). It's too much power for a memory app and a Play-policy risk.

## 8. Benchmarks

**Results (B14, reference phone):**
- full pipeline: **54/54**;
- held-out: **18/18**;
- Gemini Nano alone: 49/54, with **0 wrong tools**;
- non-device messages routed to the device agent: **0/28**.

Run 1 was 47/54 and found five phrasing families (see [`bench/results/agent/b14.md`](../bench/results/agent/b14.md)). FunctionGemma is not measured yet (its model file is gated).

The original plan:

- **B14 device actions:** 40 requests across all tools, plus 8 that must *not* trigger an action. Measures:
  - exact tool + arguments ≥ 90%;
  - **wrong executions = 0**;
  - T2 auto-sends = 0;
  - p50 latency (target ≤ 1.5 s on the phone).

  Run it on A, B and C.
- **B15 routing:** 60 mixed utterances. Intent accuracy ≥ 90%, and memory questions must never be routed to DEVICE.

## 9. Code changes (estimate)

| Area | Files | Effort |
|---|---|---|
| Tool registry + validator + tiers + audit for device tools | `agent/Tools.kt` (registry), `agent/DeviceExecutors.kt`, `agent/Agent.kt` | 1 day |
| Router (intent in `ParsedQuery`, fast path), assistant mic as input | `ai/Extraction.kt`, `ai/Prompts.kt`, `ui/AskScreen.kt` | 0.5 day |
| General agent (Nano single-turn; cloud chat with consent) | `agent/GeneralAgent.kt`, `ai/AiClient.kt` | 0.5 day |
| FunctionGemma via LiteRT-LM (download, `ToolSet` adapter, fallback chain) | `ai/FunctionGemma.kt`, onboarding | 1 day |
| Fine-tune FunctionGemma on Brain2's registry (Colab) | `bench/`, `scripts/` | 0.5–1 day |
| Planner with cloud function calling + checklist preview | `agent/Planner.kt`, catalog `ActionChecklist` | 1 day |
| Permissions, manifest `<queries>`, activity log for device actions | manifest, `ui/` | 0.5 day |
| B14 / B15 harnesses | `spike/` | 0.5 day |

The **phone-control core** (registry, router, the 18 device tools on Nano structured output, plus the general agent) is about **2 days**. FunctionGemma adds about 1–2 days, and the planner about 1 day. The deadline is 30 Nov.

## 10. Decisions needed

1. **Function-calling model:** FunctionGemma on the phone as the main model, with Nano and cloud fallbacks (recommended); or cloud Gemini only; or Nano only?
2. **Cloud fallback for commands:** may a *redacted* command go to cloud Gemini when the on-device model can't parse it (consent asked once)?
3. **Tool scope for the hackathon:** all of §4, or a smaller first set (flashlight, timer, alarm, calendar add/read, maps, call/SMS/email drafts, settings panels)?
4. **"Turn on a light":** the phone's flashlight only for now, or also smart-home lights via the Google Home APIs (needs a Google hub and Matter devices; recommended after the hackathon)?
5. **T0 actions run without confirmation** (flashlight, timer, opening Maps or settings, reading the calendar)? Recommended: yes, with an undo chip.
6. **General agent:** on the phone only, or cloud chat allowed with consent?
7. **Planner (multi-step):** in scope for the hackathon, or later?

## Sources

- Firebase AI Logic, hybrid on Android — supported capabilities and features not yet supported on-device: https://firebase.google.com/docs/ai-logic/hybrid/android/get-started
- FunctionGemma model card (benchmarks, Mobile Actions results, on-device performance): https://ai.google.dev/gemma/docs/functiongemma/model_card
- Fine-tune FunctionGemma 270M for Mobile Actions: https://ai.google.dev/gemma/docs/mobile-actions
- LiteRT-LM Kotlin API for Android (tools, `automaticToolCalling`): https://developers.google.com/edge/litert-lm/android
- Google Home APIs for Android (permissions, supported devices): https://developers.home.google.com/apis/android/permissions
