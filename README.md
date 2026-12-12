<div align="center">

<img src="app/src/main/res/drawable-nodpi/mascot.png" width="140" alt="Nodel's mascot, a small robot astronaut with a white helmet and big blue eyes">

# Nodel

### The personal assistant that never leaves your phone

[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE) ![Android 12+, arm64](https://img.shields.io/badge/Android-12%2B%20arm64-3DDC84?logo=android&logoColor=white) ![Every model on the phone](https://img.shields.io/badge/AI-every%20model%20on%20the%20phone-0E7C86) ![Kotlin and Jetpack Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white) [![Memory: Relate graph](https://img.shields.io/badge/memory-Relate%20graph%20%C2%B7%20Cypher-4C8EDA)](https://github.com/pramodthe/relate-memory)

**[Website](https://pramodthe.github.io/nodel/) · [Try Maya's memory in your browser](https://pramodthe.github.io/nodel/demo.html) · [Why Relate](#why-relate) · [Setup](#setup)**

No Snapdragon phone? The browser demo rebuilds the memory graph Nodel keeps for its synthetic demo persona, Maya, with Relate's WebAssembly build.

<img src="docs/screens/live-camera.jpg" width="150" alt="Voice mode with the camera on: the ring shows a bottle of multivitamins with the mascot peeking from its edge, the user says &quot;I'm taking this for a week. Can you add this to my note?&quot; and Nodel answers &quot;Got it. I'll remember that.&quot;">
<img src="docs/screens/home.jpg" width="150" alt="Home: a greeting, Nodel's mascot in a voice-mode card with Start talking, then Ask, Scan and Note, and what you wrote a month ago">
<img src="docs/screens/ask-near-me.jpg" width="150" alt="Ask: cafés near me, answered from the phone's own map with a small map, walking times, open or closed, and follow-up suggestions over the box">
<img src="docs/screens/map.jpg" width="150" alt="Nodel's own map: category chips, numbered pins, the user's blue dot and a walk drawn, from OpenStreetMap data on the phone">
<img src="docs/screens/memory-graph.jpg" width="150" alt="The memory graph: Maya's people, places and things, linked by the facts about them">

*On the phone: voice mode with the camera on ("I'm taking this for a week. Can you add this to my note?": it names what it sees and keeps the note), then, with Maya's synthetic data, Home, "cafés near me" from Nodel's own offline map, the map, the memory graph.*

*A node for your noodle. Nodel was called Brain2 until December 2026.*

</div>

**Talk to Nodel, show it things with the camera, or snap a photo. It remembers what matters, answers from what it knows, and gets things done: alarms, reminders, texts, directions. Once set up, it works without the internet, so you can trust it with the private stuff: your health, your money, your friends' secrets.** Nodel is a personal assistant for Android. Speak, type, share or photograph anything, with no titles, folders or tags. **Liquid AI's models, running on the phone's NPU,** organise it into a **memory graph** stored only on the device ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file you can query in Cypher). That graph holds:

- who and what is in your notes: people, places, organisations and things, and the facts between them, like "Rosa is Daniel's sister";
- what is true now, and what it replaced;
- your preferences.

Every fact is backed by an exact quote from your own note.

Every note and document is a **source** of that graph: edit a note and memory follows, delete it and memory forgets only what it taught. Ask, and Nodel answers on the phone from your own notes, with the graph showing it where to look, and cites them ([how it works](#architecture), [the models](#the-models-what-runs-where-and-why)).

### Why Relate

Nodel stands on [Relate](https://github.com/relatedb/relate), Neo4j's embedded graph database: through [relate-memory](https://github.com/pramodthe/relate-memory), the author's own memory library, and directly from each agent. What that makes possible:

- **A graph database inside the app.** Relate runs in Nodel's own process, with no server to reach: a phone with no network still has its whole memory and can query it in Cypher. Nodel uses Relate's official Android package (`ai.relatedb:relate-android` 1.6.0), which Neo4j built from the recipe and loader change the author gave in [relatedb/relate#957](https://github.com/relatedb/relate/issues/957). The same engine rebuilds Maya's memory in your browser ([the live demo](https://pramodthe.github.io/nodel/demo.html), on Relate's WebAssembly build) and opens an export on a laptop ([how the app talks to Relate](#how-the-app-talks-to-relate)).
- **Files that stack like drives.** Each store is one Relate file: `memory.rl` (what Nodel knows about you), `my-map.rl` (the streets around your places), a weekly backup, and exports made of the blocks you choose. Each can be copied, kept or handed over by itself. What is in them is plain graph data you can read without Nodel or its models: a laptop's `relate` tool queries an export in Cypher, and Relate's read-only MCP server lets another assistant answer from it ([how](docs/memory-on-laptop.md)).
- **A small model picks a query, and Cypher gives the answer.** For health and money questions, d1-2B only chooses one of a few fixed Cypher functions (8 for Health, 12 for Finance) and code fills in the names from the graph, so the amounts, dates and results in a reply are the graph's. Health questions score 100% of key points from the graph, against 45% when the same answers are re-read from the documents; Finance 100% against 60% from the notes ([results](#results-at-a-glance)).
- **Facts with dates.** Every fact keeps when it became true, when it ended and what replaced it. So Nodel answers "Where will I live from January?" and "Who was my contact at Halcyon in June?", and a move planned for 9 January isn't true before that day.
- **Questions that follow links.** "Daniel's sister" is Rosa because memory links them; a pattern counts a note about Gemma for Halcyon because the graph says she works there; and "which notes did Finance read Halcyon's invoices from, and who else do they mention?" is one Cypher query.
- **Every fact traceable, every record checked.** A fact keeps its exact quote and the note it came from, and each agent's record is joined to the note it was read from, so deleting a note forgets only what it taught. Your thumbs on an answer are a reasoning trace in the same graph, found again by a vector search on the question, so an answer you marked wrong isn't repeated. Each agent's ontology (Neo4j Ontology Graph Spec) is added to Relate's graph type, which then refuses a lab result that isn't a number.
- **A map that works with no internet.** OpenStreetMap's streets around your places are a graph in a Relate file of their own: junctions, stretches of street, house numbers and named places, on Relate's point indexes. "Restaurants near me" is one query on the point index, and distances are walked along the streets, not drawn as a straight line. Follow-ups use the same list and map: "How far is the second one?", "Is that near home?", "What about pharmacies?", and "Is it open now?" from the opening hours OpenStreetMap has for the place, kept in the same file. For Maya's four places that is 53,219 stretches of street, 63,972 addresses and 2,526 named places in 73 MB, built on the phone in 78 s. Two limits: the walk itself is worked out in Kotlin, because Relate's `SHORTEST` counts streets, not metres; and the map is only as complete as OpenStreetMap, which often has a street but not its house numbers.
- **Secrets that stay on one device.** A Wi-Fi password, a door code or an NHS number is a record in Personal's part of the graph, copied exactly as written: rules find it, and no model writes a value. It sits in the app's private storage with Android backups off, is shown but never spoken in Live, and stays out of an export unless you put it in.

In use from Relate: Cypher, graph types from ontologies, point indexes, vector and full-text indexes (through relate-memory), the Android package, the WebAssembly build, the `relate` tool and the read-only MCP server.

#### Relate mode: single file

Nodel runs Relate as **a single file per store**, embedded in the app like SQLite: `memory.rl` (memory and every agent's part of the graph) and `maps/my-map.rl` (the offline map), in the app's private storage. One file per store is why the memory persists across restarts, works with no network, stays on the phone, and can be backed up, exported and opened anywhere Relate runs. The file doesn't depend on the device it was made on: the phone's file opens on a laptop or a server, but the version matters. **Nodel writes with Relate 1.6.0, so open its files with Relate 1.6.0 or newer**; an older `relate` stops with "unsupported snapshot version 9" (`relate upgrade` updates it).

**Inspect the store without a phone.** [`web/maya-memory.rl`](web/maya-memory.rl) is the synthetic persona Maya's memory, exported by the app ("memories only", Personal details left out). Open a copy, since a newer Relate may upgrade the file it opens:

```bash
curl -sSfL https://relatedb.ai/install.sh | bash      # or: relate upgrade (needs 1.6.0+)
cp web/maya-memory.rl /tmp/maya.rl
relate -d /tmp/maya.rl "MATCH (e:Entity) RETURN e.name, e.type LIMIT 10"
relate -d /tmp/maya.rl "MATCH (e:Entity {type: 'PERSON'})-[r:SUBJECT_OF|OBJECT]-() RETURN e.name, count(r) AS facts ORDER BY facts DESC LIMIT 5"
```

More queries, and serving it read-only over MCP: [Your memory on your laptop](docs/memory-on-laptop.md). Or [open the browser demo](https://pramodthe.github.io/nodel/demo.html): it loads the same memory (from `web/maya-memory.json`, exported from the same phone) into Relate 1.6.0's WebAssembly build, with a Cypher console.

**Everything runs on the phone. Nothing you write leaves it.**

- **Five small Liquid AI models, each doing what it is good at.** **LFM3-1.7B** writes (answers, names, the fields of a request), **d1-2B** decides (is this fact stated? which agent? which phone action?), **LFM2.5-Embedding** finds notes and memories by meaning, **LFM3-Omni-2B** reads the text in photos and documents and hears your voice, and **LFM3-VL-2B** looks at meal photos (optional). They run in llama.cpp inside the app, on the Snapdragon NPU. An optional sixth, **GLiNER2.5 base** (194M parameters, on the CPU), marks the names in a note for memory.
- **No cloud, no account, no server.** The network is used only to download the models, once, and, if you turn on maps for your places, OpenStreetMap's map of the regions they're in. There is no API key to paste and no request to redact: the privacy ledger (*What left this phone*) lists each map download word for word, and nothing else.
- **Splitting the work is what makes a small model good enough.** Asked alone to pull facts out of a message, LFM3-1.7B scored **0.22** facts F1 on relate-memory's gold set. With GLiNER2.5 naming the things, code listing every fact the ontology allows between them, d1 answering yes or no to each, and a yes counting only with a word for it near the fact ("works", "my sister"), it scores **0.90** (0.89 on a held-out set) in about 2 s a message: higher than the 4B model this replaced (0.52 at 12.7 s). [What we learned](#what-we-learned-about-small-models-on-a-phone).
- **We don't trust the model.** A model proposes; code keeps a fact only if its quote is found in your exact words, resolves dates itself, and checks every phone action before it runs.
- **Your memory is one file you own, made of blocks you choose to share.** Some of what you keep must never leave with the rest: a Wi-Fi password, a door code, an NHS number. In Nodel's Relate graph, memory's people, places and facts and each agent's records (Health, Money, Plans, Personal details) are separate blocks, each with its own ontology, so **You → Export my memory** lets you pick which blocks go into the file: personal details stay out unless you put them in. The file then works like a flash drive for your memory: one Relate `.rl` file you hand to the share sheet; on a laptop the `relate` tool queries it in Cypher, and Relate's read-only MCP server lets an assistant such as Claude Desktop answer from it without being able to change it ([how](docs/memory-on-laptop.md)).

**Keep things, then ask.** Home opens on what Nodel is for; adding and asking happen in **Ask** (the mascot button), where you type, speak or snap, and Nodel works out what you meant. Tell it something ("Mum's birthday is 3 March") and it keeps it. Ask ("When is Mum's birthday?") and it answers. Tell the phone to do something and it does it. A photo is sorted on the phone first (d1 looks at it): a meal goes to the health log, while a receipt or a letter is read by LFM3-Omni and filed. Ask is also on the launcher, in Quick Settings, and behind the phone's assist gesture.

Nodel then brings things back to you. **Nodel suggests** what's due, what a letter says is coming and the meal you haven't logged, each with one tap: *Remind me*, *Add to calendar*, *Log lunch*. Ask anything and get a cited answer. When you want something done (a reminder, a to-do), Nodel shows exactly what it will do and waits for you to confirm.

Turn on **Check-ins** and Nodel also works by itself, as a persistent agent does. It wakes on events, reminds you the evening before an appointment and a week before a repeat prescription, and the day after something you said you'd do was due it asks: *Did you send the Leeds deck to Tom?*, with **Done**, **Not yet** and **Drop it**. It holds a goal of its own, **no promise you write down slips by**, measures it every week and changes how it asks when it falls short, and it learns from what you do with its nudges. In the background it uses rules only, never between 22:00 and 08:00, at most one to three a day. How it works, and what it may and may not do: [Nodel as a persistent agent](#nodel-as-a-persistent-agent).

Nodel also **controls the phone** when you talk to it: "turn on the flashlight", "set an alarm for 6:30", "what's on my calendar tomorrow?", "text Daniel I'm running late". A router on the phone sends each message to the right agent: device, memory, notes and to-dos, **health**, or general questions; and five agents answer from their own part of the graph: health records, money, personal details, plans and promises, and what you asked Nodel to do.

It also keeps a **private health log**: snap a meal or describe it and Nodel estimates its calories and nutrition on the phone; steps and active calories come from Health Connect; your profile, goals and history stay on the phone.

Built for **the Relate by Neo4j Hackathon 2026** (Android). Apache-2.0.


**Try it:** build and install it in a few commands ([Setup](#setup)): arm64, Android 12+, a Snapdragon phone with an NPU. Then tap **Try it with Maya's notes** on the welcome screen.

### Results at a glance

Measured on a realme GT 7 Pro (Snapdragon 8 Elite) with every model on the phone, on synthetic data. **[BENCHMARKS.md](BENCHMARKS.md)**
tells the whole story in one page: what each ability scored first and now, how it was measured, and what didn't work.
The full tables and caveats are under [Benchmarks](#benchmarks-reference-device-synthetic-data).

| On the phone | Result | Compared with |
|---|---|---|
| **Ask:** Maya's 25 questions about her own life | **95%** of the key points (85–98% over the last nine runs), all of them in 18/20; the right note cited for 10 of 20 (16 before her money and contact questions moved to Finance's and Personal's graphs, which quote the note instead); about 3–5 s | 53% on the first complete run |
| **Learning facts** from a message (gold set / held-out set) | facts F1 **0.90 / 0.89**, about 2 s a message (0.86 / 0.80 before cue words: a letterhead was the user's employer) | a 4B model doing it alone: 0.52, 12.7 s |
| **Routing** a message to its agent | **37/39** in about 0.1 s (d1 decides) | LFM3 writing the answer: 32/39 |
| **Phone actions** from new requests, models only | **35–36/37**, never a wrong action | LFM3 alone: 30–31/37 |
| **Reading documents** (text in photos and PDFs) | **0%** of words wrong; 50/50 amounts and dates kept | ML Kit: 11% |
| **Voice** notes and spoken requests | about **4%** of words wrong; under 1 s for 5 s of speech; spoken requests written down, not carried out: **31/31** held out | 6% of words wrong; 25/31 (it wrote a limerick when asked for one) |
| **Sorting a photo**: meal, document or other | **24/24** in under 1 s (d1 looks at it) | ML Kit's labels: 22/24, on meal or not |
| **Health questions** on Maya's lab reports and prescriptions, answered from Health's graph | **100%** of key points (20/20), 5/5 "not recorded" right; 16 held-out questions 12/12, 4/4 | the same answers re-read from the documents: 45%, 1/5 |
| **Finance questions** on her spending, bills, income, debts and savings, answered from Finance's graph | **100%** of key points (20/20), 5/5 "not recorded" right; two held-out sets run once: 83% and 96%, now 100% on all three | the same questions answered from the notes: 60%, 5/5 |
| **Agents' replies**: Finance and Personal write the reply for the question from labelled facts | the answer in the first sentence in 115 of 120, longest 47 words; no rewritten reply false in the last run (0 of 29) | the agents' own replies: 112/120, longest 122 words |
| **Questions that need two agents** ("What's Rosa's number, and how much did I pay her?"): split by a rule, each part answered by its agent, one reply written from both | both agents for **12 of 15**, **93%** of key points (all of them in 13 of 15), nothing false; on 45 held-out messages, routing 34 → 36 of 40 and both agents 0 → 5 of 5, key points 72% → 78%; after fixing what that run found inside Finance and Personal, 30 more held out: 63% → **94%** | the first agent whose words match answered alone: 0 of 15 |
| **Plans and promises** (when, what's on, who promised whom), answered from Plans' graph | **89%** of key points on 23 questions (67% from the notes), "What did I promise Tom?" no longer given Mum's visit; held out, run once: 71% → 71% | the notes: 67% |
| **Did I keep my promises?**, answered from check-in answers and the notes that showed a promise done, in Follow-ups' graph | **94%** of key points on 17 questions (all of them in 16), every "yes" saying what showed it, 0.2 s; held out, run once: 45% → **91%** | the notes and the other agents: 44%, with "yes" for 4 promises only made |
| **Personal details** (ID numbers, passwords and codes, contact details, expiry dates), answered from Personal's graph with every value copied, never retyped | **100%** of key points (20/20), 5/5 "not recorded" right, 0.3 s; two held-out sets run once: 92% and 83%, now 100% on all three | the same questions answered from the notes: 68%, 4/5 (LFM3 changed hyphens and dropped characters) |


---

## Contents

- [Why Relate](#why-relate): what the graph database makes possible, in eight points
- [Why](#why)
- [Nodel as a persistent agent](#nodel-as-a-persistent-agent): always on, a goal of its own, better from past runs, many surfaces, and its limits
- [A tour of the app](#a-tour-of-the-app)
- [Talking to Nodel: eleven agents, one assistant](#talking-to-nodel-eleven-agents-one-assistant)
- [Health: meals, movement and goals](#health-meals-movement-and-goals)
- [Cards: the component catalog](#cards-the-component-catalog)
- [Architecture](#architecture): the big picture, how the app talks to Relate, what the graph holds, one question end to end, the context graph, how a message becomes facts, running on a phone
- [The models: what runs where, and why](#the-models-what-runs-where-and-why)
- [Design system](#design-system)
- [What we learned about small models on a phone](#what-we-learned-about-small-models-on-a-phone)
- [Benchmarks](#benchmarks-reference-device-synthetic-data)
- [Privacy model and honest limits](#privacy-model-and-honest-limits)
- [Setup](#setup)
- [Project layout](#project-layout)
- [Status](#status)
- [Disclosure](#disclosure)

## Why

> **Meet Maya** *(a persona — all demo data is synthetic)*. She's 31, a graphic designer in Brighton, and she has epilepsy. After a seizure she loses time. A man at the café says "good to see you again" and she has no idea who he is. A friend asks if she paid her back. Every three months her neurologist asks what changed — and Maya guesses.
> She won't upload her diary to an AI app: it holds her diagnosis, her friends' secrets, her money, her work. So the gaps stay gaps.
> **Nodel remembers for her — and tells no one.**

Second-brain templates make you the librarian: you file, tag and link every page yourself, and the knowledge just sits there. **Nodel is the librarian, and the assistant.**

| Second brain | What Nodel does | How |
|---|---|---|
| **Capture** | Anything, in seconds, with no organising | Text, voice (written down on the phone by LFM3-Omni), share sheet (text, images, PDFs), photos and documents (LFM3-Omni reads the text, then LFM3 sorts it; a meal photo is read by LFM3-VL) |
| **Organise** | Turns notes into a memory graph automatically | Long-term memory ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file): entities, facts between them and your preferences. GLiNER2.5 marks the names (LFM3 lists them without it), d1 decides which facts the note states; the library keeps a fact only if its quote is found in the note. Queryable in Cypher |
| **Distil** | Knows what's true now and what changed | A changed or corrected fact ends the old one and keeps it as history; Nodel suggests what a document says is coming |
| **Express** | Answers and acts | Cited answers; health, lab-report and medicine cards (A2UI); reminders and calendar events you confirm; everything audited and undoable |

## Nodel as a persistent agent

LangChain's [Building persistent agents](https://www.langchain.com/blog/building-persistent-agents) describes agents that
keep working when nobody is talking to them. Such an agent:
- works toward a goal that outlasts any single run;
- is always on;
- gets better by learning from past runs;
- reaches people on more than one surface.

Nodel does all four on the phone, with no server.

**The constraint.** With the phone locked, its operating system (ColorOS) freezes Nodel within about a minute and gives
a background job a few seconds ([night spike](bench/results/night/spike.md)). So the part that runs by itself uses rules
and graph queries only. Anything that needs a model waits until you open Nodel.

```mermaid
%%{init: {"flowchart": {"htmlLabels": false}}}%%
flowchart LR
  EV["Events<br/>Nodel opens, a note is ready,<br/>a reminder is set,<br/>a timer is due, you answer"] --> IN[("Inbox<br/>loop.db")]
  IN --> RUN["Runner<br/>rules and Cypher,<br/>no model"]
  RUN --> TM["Timers<br/>its next wake-up"]
  TM --> IN
  RUN --> OUT[("Outbox")]
  OUT --> PACE{"Pacing<br/>quiet hours,<br/>1 to 3 a day"}
  PACE --> SURF["Notification,<br/>Home, Ask"]
  SURF -- "Done, Not yet, Drop it,<br/>a tap, a swipe" --> IN
  GOAL["Nodel's goal<br/>scored weekly,<br/>one change at a time"] -.-> RUN
```

| The post's property | In Nodel | Code |
|---|---|---|
| Always on | Check-ins wake on events and schedule their own next run | `agent/loop/` (`Loop`, `LoopRunner`, `LoopRules`) |
| Works toward a goal | Nodel's own goal: no promise you write down slips by, scored every week | `agent/loop/LoopGoal.kt` |
| Gets better from past runs | The daily budget, kinds that pause, the hour it asks, and the changes its goal keeps or undoes, all learned from your answers | `LoopLearning`, `Budget`, `LoopGoal` |
| Many surfaces | The same question and answers on a notification, on Home and in Ask | `LoopNotifier`, `genui/Brief`, `agent/loop/KeptAsk` |

### Always on, by events

**What starts a run.** Nodel doesn't poll. A run starts when something happens:
- Nodel opens;
- a note or document is ready;
- a reminder is set;
- a timer it set comes due;
- you answer a notification;
- you change a setting.

**What a run does.** Each event goes into a small inbox (`loop.db`). The runner takes events one at a time and reads
your records fresh, so it never acts on stale data. It decides by rules what is due and sets its own timers for what
comes next:
- an appointment in a letter: the evening before;
- a repeat prescription: a week before it is due;
- a promise in your notes: the day after it was due;
- a weekly goal of yours that's behind: Thursday evening.

**What goes out.** Messages wait in an outbox. Pacing posts them:
- never between 22:00 and 08:00;
- at most the day's budget (one to start);
- appointments first, then repeats, then questions, then goal nudges.

Just before a message is posted, it's worked out again. One whose item is done or gone is dropped, and one held
overnight says "today", not "tomorrow".

**What closes a promise.** A promise is closed when you answer Done or Drop it. It also closes when a later note says it
was done ("Paid Rosa my half of the holding deposit"), when you tick off a to-do about it ("Send Tom the Leeds deck"), or
when you text that it's done ("The money's sent"). Editing the note keeps its answer
([follow-ups](bench/results/followups/selector.md), [to-dos](bench/results/followups/todos.md)).

### A goal of its own

**The goal.** Nodel's goal is about you, but it is Nodel's to keep: **no promise you write down slips by**.

**The score.** Every week Nodel counts, of the promises that came due, how many were closed within a week of their day.
The aim is 80%.

**What it changes.** When it falls short, it looks at how promises slipped and changes one thing in how it asks:

| How promises slipped | What Nodel changes |
|---|---|
| Never asked: the day's budget went to other check-ins | Questions go before other check-ins |
| Asked, never answered | Asked once more, 2 days later |
| "Not yet", then nothing | Asked again the next day, not 3 days later |

**Judging the change.** After two weeks it keeps the change if the score improved, and undoes it if not. Only one change
is ever on trial. None sends more than the day's budget or posts in quiet hours.

**Seeing and stopping it.** *You → Check-ins → Nodel's goal* shows the score, what it may change, each change it made
with why, **Undo**, and a switch that stops it altogether ([agent goal](bench/results/followups/agent-goal.md)).

### Better from past runs

- **The budget.** It starts at one notification a day. It goes up after you act on three in a row, and down after two
  are put off or ignored, between one and three.
- **A kind you don't want pauses.** Swipe away or leave unanswered 3 of the last 4 of one kind (appointment reminders,
  say) and it stops for two weeks; the others go on.
- **Questions move to your hour.** They are asked at the hour you usually answer them, between 08:00 and 21:00
  ([learning](bench/results/followups/learning.md)).
- **Its goal learns which change helps you,** keeping it or undoing it.
- **Ask remembers a route you corrected** ("I was asking…"), so the same question goes to the right agent next time.
- **An answer you mark wrong isn't given again as it was.** Every answer has thumbs up and down, and "That's wrong" or
  "That's right" said or typed right after one counts too. Each verdict is a reasoning trace in the memory graph. When you
  ask a close rewording of that question, Ask looks in your notes again, leaving out the note and the sentence the wrong
  answer came from, or says it found nothing better; an answer you marked right says so. *You › Answers you marked*
  lists them, with Forget.

### Many surfaces

- **A notification.** A question carries **Done**, **Not yet** and **Drop it**, answered without opening Nodel.
- **Home.** Its first card is the question due today, with the same three answers. When memory can't tell two people,
  places or events apart, Home asks about one pair a day: *Is Tom the same person as Tom Baker?*, with **Same**,
  **Different** and **Not sure**. On Sunday and Monday **Your week** sums up the week, every line from a dated record and
  none from a model:
  - your goals met and missed;
  - promises kept and still to do;
  - what you spent;
  - what's coming up;
  - how many notes you wrote;
  - Nodel's own score.
- **Ask.** It answers *Did I keep my promises?*, *What have I still not done that I said I would?* and *Did I send Tom
  the Leeds deck?* from your answers, in Nodel's own words. It never says yes to a promise that was only made
  ([kept](bench/results/followups/kept.md)).

### Who it acts for, what it may do, how to stop it, what it did

The post asks five things of any agent that runs by itself. Nodel's answers:

| Question | Nodel's answer |
|---|---|
| Which agents exist? | The check-in loop, and the eleven agents in Ask ([the table](#talking-to-nodel-eleven-agents-one-assistant)) |
| Who do they act for? | You alone. Everything runs on your phone, and nothing is sent: the privacy ledger stays at zero |
| What may they do? | Post at most the day's budget, never 22:00–08:00, with rules only while Nodel is closed. In Ask, harmless actions (the flashlight, the volume) run at once with Undo, alarms and calendar events wait for one tap, and calls and texts open prefilled for you to send: Nodel never sends on its own ([three tiers](#talking-to-nodel-eleven-agents-one-assistant)). Nodel's goal may only reorder or re-time its questions |
| How do you stop them? | The **Check-ins** switch, **Ask whether I did what I said I'd do**, and **Let Nodel change how it asks**. Each kind also pauses itself when you keep swiping it away |
| What did they do? | *You → What check-ins did* (each run and why), *Nodel's goal* (each change and why), *What Nodel did for you* (every phone action, with Undo where Android allows) |

### Your goals are a different thing

*You → Goals* is for goals you set yourself, counted from what Nodel already keeps:
- 8,000 steps on 5 days a week;
- 3 notes a week;
- 5 to-dos ticked off;
- calling or texting Mum every week;
- keeping 80% of your promises;
- saving £500 by a day.

Each shows where it stands ("2 of 5 days so far · behind, still possible"). A weekly goal that's behind but still
possible gets one nudge a week, from Thursday evening. These help you; Nodel's goal, above, steers Nodel.

### Limits

- **No model runs in the background.** Learning a note, reading a photo or answering in Ask waits until you open Nodel.
- **A few promises a month make a noisy score.** A change can be kept or undone by chance. Nodel's goal has three
  changes, all about when and how it asks.
- **Nodel only sees what you tell it.** Calls and texts count only when Nodel opened them. A promise done without a
  note, a tick or an answer looks like one that slipped.
- **Tested on synthetic data only.** All of this was measured on Maya's data and on replays with a fake clock, never on a
  real person's weeks.

## A tour of the app

Nodel has four tabs in a floating bottom bar (**Home · Notes · Health · You**) and a round **mascot button** labelled *Ask* beside it that opens the assistant from anywhere. The mascot is Nodel's face throughout: on Home, over each answer in the assistant, and alive in voice mode.

### Home

- **Greeting and date.**
- **An Ask bar**: the mascot's head, *Ask or tell Nodel anything…* and a microphone. Tap the bar to type in Ask; tap the microphone for voice mode.
  - In Ask, type or say anything. Nodel talks with you and learns what you tell it, answers questions and does phone actions, in one conversation.
  - Add a photo there, and Nodel sorts it on the phone (d1 looks at it: a meal, a document or anything else, in under a second). A meal goes to the health agent; anything else is kept as a note, and LFM3-Omni reads its text on the phone. A photo taken for a meal by mistake is kept as a photo once the meal-photo model says it isn't food.
- **Nodel suggests**: one thing at a time (*Show all* for the rest), each with one tap.
  - An appointment found in a letter or ticket in the next 7 days → *Add to calendar*.
  - The meal you haven't logged at this time of day, if you log meals → *Log lunch*.
  - Each tap opens a card in the conversation with exactly what will happen, for *Confirm*. *Done* and *Later* hide an item. The suggestions come from deterministic rules over your documents and the health log, not from a model.
- **One card that looks back**: your week, or what you wrote a month ago (*On this day*), or a pattern in your notes; two lines, with *Show more*.
- **Coming up** (what's due and the next appointment), **Health today** (three rings for eaten, steps and moving), and tiles for **Notes**, **Documents**, **Memory** (the graph browser) and the **Map**. What Home shows follows what you picked when you set Nodel up (You → What Nodel helps with).

### The assistant


- Opens on *What's on your mind?* with a few starters built from your own memory (people, to-dos, money, plans). The box is one light row: +, your words, the microphone, and a round button that opens voice mode (it turns into *Send* when you type).
- **You** type, tap the mic and speak (LFM3-Omni writes down what you said when you stop, about a second later; nothing leaves the phone), or add a photo. Your messages appear in black bubbles on the right.
- **Voice mode** (the round button in Ask's box, or the microphone on Home): talk to Nodel hands-free, on a screen of its own. Nodel's mascot sits in the middle and is alive: it waves hello, leans in while you speak, thinks, moves its mouth with its own voice, and reacts when you tap, long-press or swipe it. Ask it to dance, spin, take a bow, nod, shake its head or shrug, alone or several in one breath. It reacts to the conversation too: a nod when Nodel saves or does something, a head shake when it doesn't have the answer, a shrug at what it didn't catch, a bow at a thank-you, a happy face when someone you're close to comes up (the people your memory graph knows best), dizzy if you shake the phone, and it dozes off after a minute of quiet. It listens until you pause, LFM3-Omni writes down what you said, Nodel answers through the same agents as Ask (memory, phone actions, health…), and LFM3-Omni says the reply out loud in its own voice; then it listens again. Turn the camera on (top right) and the ring around the mascot becomes what Nodel sees. Ask about what it sees ("what is this?", "read this"): LFM3-Omni answers from the camera's picture. Everything you say also appears in Ask, where anything that needs a tap (a confirmation, a meal to log) waits. The big button mutes and unmutes, or stops a reply; the keyboard button goes back to typing, and **End** or Back leaves voice mode. Background noise with no words in it is ignored, and so are words that only fill a pause ("yes", "so", "um") unless Nodel has just asked something; a few words it most likely misheard get "Sorry, I didn't catch that", and "What?" says the last answer again. Dates and times are said the way people say them ("Thursday 17 December at 7:30 pm"), and a list is said as one sentence. A first version: you can't talk over Nodel to stop it (tap **Stop** to interrupt a reply), it speaks English only, replies are a few sentences, and running three models at once warms the phone.
- **Each message goes to the right agent** (see [below](#talking-to-nodel-eleven-agents-one-assistant)): phone actions, notes and to-dos, questions about your life, your health, or general questions; health records, money, personal details, plans and promises, and what you asked Nodel to do each have an agent that answers from its own part of the graph.
- **Nodel** answers under its name (*Nodel answered on this phone in 1.2 s*), straight on the page at full width:
  1. a **cited reply**, where every `[n]` opens the exact note; a health, lab-report or medicine question also gets a card (see the [catalog](#cards-the-component-catalog));
  2. **Looked at**: the notes it used. A meta line says where the answer was made ("Answered on this phone").
  3. **Thumbs up and down**, which Ask learns from (see [Better from past runs](#better-from-past-runs)).
- **Follow-ups you can ask** appear over the box after an answer about places or plans ("Is the first one open?", "How far is the second one?", "What did I promise Priya?").
- Requests to act ("Remind me to call Daniel tomorrow at 6") get a card that says exactly what will happen. Nothing happens until you confirm; reminders are audited and can be undone, and calendar events open in your calendar app for you to save.
- One conversation that keeps going, saved on this phone (`conversation.json` in Nodel's private files; Android backup is off). Close Nodel and it is all there when you reopen Ask; scroll up for the past. **⋯ → Clear conversation** removes it, and *Delete everything* does too. Old answers come back with their citations, documents and screens; a reminder or phone command you never confirmed comes back as a one-line record, not live buttons. The model still reads only the last two exchanges, plus your notes.

<br clear="right">

### Talking to Nodel: eleven agents, one assistant


Every message first goes to a **router** on the phone. Rules decide most messages instantly; **d1** decides the ones the rules can't place, choosing among the agents' descriptions in about 0.1 s. When it routes a message wrong and you correct it (**Search my notes**, **I was asking**), the router remembers: the correction is kept in memory's graph, and a close rewording of that message goes where you said ([how](bench/results/agent/route-memory.md)). A message that **tells** Nodel something instead of asking (*"My name is Pramod, I'm an engineer"*, *"Mum's birthday is 3 March"*, *"Remember that the spare key is under the blue pot"*) is a conversation, not a note. Nodel replies like a person would, and memory learns it as a source of its own: learned like a note, but not in your notes. Under the reply, **Added to your memory** lists what memory learned, read back from its graph: *"You are called Pramod"*, *"You work as an engineer"*, *"You want to work at Google"*. Only an explicit request writes a note (*"Add a note to call my parents"*, *"Note: gate code 4590"*). *Undo* deletes that note and everything learned only from it; *I was asking* does the same, then answers it as a question.

What memory may store is **Nodel's ontology** (`assets/memory/nodel-ontology.yaml`): relate-memory's personal ontology (people, places, organisations, plans, likes, health) plus the user's own life: their name, the work they do and its field, where they studied, what interests them, and what they want to become or where they want to work. Without it, "I'm an engineer" had nowhere to go and memory learned nothing from it. Everything else goes to one agent:

**Summarise, rewrite, translate.** With a note pinned, "summarise it", "rewrite this as a polite email to Tom", "make it more formal", "fix the grammar" or "translate it into Spanish" work on the note's exact text, not on facts remembered about it. Adjustments ("more formal", "now in Japanese") apply to what Nodel just wrote; new pieces (a summary, an email) are made from the note. Text after a colon works too ("translate into French: see you at six"). LFM3 writes it on the phone and the card says "Nothing was sent", with Copy. A text longer than about 4,000 characters is too long for one call on the phone, and the card says so.

The assistant keeps the thread: a follow-up ("What did she pay back?") is searched and answered with the question before it. On a note page, **Ask about this note** pins that note to the conversation (an "Asking about this note" marker appears in the thread; nothing earlier is cleared), so "What did I promise him?" is answered from it first.

| Agent | Handles | Example | Runs on |
|---|---|---|---|
| **Device** | Doing things on the phone | "Turn on the flashlight", "Set an alarm for 6:30", "Text Daniel I'm running late" | Rules; then d1 chooses the action and LFM3 fills in its details |
| **Nodel actions** | Notes and to-dos | "Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced" | Rules and LFM3 |
| **Memory** | Questions about your own life | "Why did I turn down the Leeds job?" | The memory graph (relate-memory) + LFM3 |
| **Health** | Your food, calories, weight, steps and exercise | "I had two slices of pizza for lunch", "How many calories today?", "What should I have for dinner?" | Rules + your health log; LFM3 for open questions; meal photos read by LFM3-VL ([below](#health-meals-movement-and-goals)) |
| **General** | Everything else | "What time is it in San Francisco?" (the phone's clock), "Translate good morning into Spanish" | The **clock** answers times and dates anywhere, with no model. Everything else: LFM3. It never sees your notes, and it has no web search, so it says when a question needs live data. |
| **Health records** | Lab results, prescriptions and medicines from your documents | "What was my ferritin in June?", "Which pharmacy dispensed my levetiracetam?" | Health's own part of the graph (`health-ontology.yaml`); d1 chooses one of eight queries |
| **Finance** | Spending, bills, income and invoices, money owed both ways, regular payments, savings | "Does Jonah still owe me?", "Which invoice hasn't Halcyon paid?" | Finance's part of the graph; d1 chooses among twelve queries; LFM3 writes the reply from labelled facts, its values checked |
| **Personal** | ID numbers, passwords and codes, contact details, addresses, expiry dates | "What's the Wi-Fi password?", "When does my passport expire?" | Personal's part of the graph: values copied from your words, never retyped; in Live an ID or password is shown, not spoken |
| **Plans** | Plans, who promised what to whom, deadlines, the calendar's events | "What did I promise Tom?", "What's on in December?", "When am I seeing Priya?" | Plans' part of the graph: days read by rule against the note's date, d1 says what each is; plus the phone's calendar, read for the question and not kept |
| **Actions** | What you asked Nodel to do on the phone: calls and texts it opened, alarms, calendar events, directions, music | "When did I last ask you to call Mum?", "What time was my alarm for the Leeds train?" | Actions' part of the graph, copied from the Activity log; its own sentences say what Nodel did ("I opened Messages with it for you to send"), never that a call happened |
| **Promises kept** | Whether you did what you said you'd do | "Did I send Tom the Leeds deck?", "What have I still not done that I said I would?" | Follow-ups' part of the graph: your answers to check-ins (Done, Not yet, Drop it) and the notes and texts that showed a promise done; rules write the reply, so it never says yes to a promise only made |

The six graph agents answer before the notes search, Promises kept first, and only when a question matches one of your promises. A message that asks two things ("What's Rosa's number, and how much did I pay her?") is split by a rule, each part goes to its agent, and LFM3 writes one reply from both.

**What the device agent can do: 40 phone tools.**
- **Instant:** flashlight on/off and brighter or dimmer, timer, show alarms, snooze, read the calendar for a day, find free time, battery level, vibrate.
- **The phone itself:** "Find my phone" rings it loudly for 30 seconds, even on silent (tap Stop); ring, vibrate or silent mode; Do Not Disturb, until a time if you say one; the ringtone, alarm and notification volumes; screen brightness and auto-rotate.
- **Maps and settings:** show a place, directions (driving, walking, cycling, transit), Wi-Fi and other settings panels.
- **Media and apps:** play/pause/skip, volume, "Play Coldplay" (in your music app, or Spotify if you say so), open an app by name, take a photo (it becomes a note), record a video.
- **Contacts and sharing:** "What's Tom's number?" (from your contacts, on the phone), copy text or Nodel's last answer, share it through the share sheet, send someone your current location in a text you send.
- **Websites and searches:**
  - "Go to youtube.com", "Open bbc.co.uk in Chrome", "Go to YouTube".
  - "Search YouTube for lo-fi music", "Search Spotify for lo-fi", "Find a kettle on Amazon", "Google flights to Rome". Nodel opens the results in 17 apps and sites, including YouTube, Spotify, Amazon, eBay, Google, the Play Store and Wikipedia.
  - Shopping stops at the results page: you choose and pay. Nodel never buys.
- **Several steps in one message:** "Turn on the flashlight and set a timer for 5 minutes" becomes two cards, "Step 1 of 2" and "Step 2 of 2", run in order.
  - "Open Chrome and go to YouTube" is understood as one action: YouTube, in Chrome.
  - Once a step has opened another app, later steps wait for a tap, because Android doesn't let an app in the background open things.
  - A message or event with "and" in its own words ("Text Daniel I'm late and I'll call later") is never split.
- **Changes your phone:** an alarm (set or turn off), a calendar event (add, move or delete; Undo puts a deleted event back).
- **Involves other people:** a new contact, a call, a text message, an email.

**How it stays safe:**
- **Three tiers.**
  - Harmless or read-only actions run at once, with **Undo** where Android allows it (the flashlight, the volumes, ring mode, Do Not Disturb, brightness, auto-rotate).
  - Alarms and calendar events show the exact details first and need **one tap**.
  - Calls, texts, emails and new contacts open the app **prefilled, and you send**. Nodel never sends, calls or invites on its own.
- **Model proposes, code verifies.**
  - Models copy phrases ("tomorrow at 1pm"); the phone resolves dates and durations.
  - If something is missing, Nodel asks one short question instead of guessing ("What time should the alarm ring?"). Your short reply finishes the request.
  - An action the decision model is less than half sure of runs only when your words name it ("ring", "find my phone", "photo"): a misheard sentence once rang the phone at alarm volume.
  - An alarm for a later day becomes a Nodel reminder, because Android alarms only ring at the next occurrence of a time. The card says so.
- **Permissions only when needed,** with the reason: calendar to add or read events, contacts to find a number, location to share where you are. They are read on the phone and never sent anywhere. If you say no, Nodel opens the system app instead.
- **Two switches you turn on once in Settings:** Android lets an app change Do Not Disturb and silent mode only with "Do Not Disturb access", and brightness and auto-rotate only with "Modify system settings". The first time, the card explains which one and has an **Open settings** button; Nodel never turns them on itself.
- **Phone commands stay out of memory.** Their results ("Battery at 100%") are true only for a moment, so they are not saved to memory's chat.
- **Every action is in the Activity log** with what was understood, by which engine, and Undo where possible.

**How a command is understood (cheapest first):**
1. **Rules**: about 100 phrasings for flashlight, timers, alarms, calendar, calls, texts, email, maps, settings, media, music, volumes, sound modes, Do Not Disturb, the screen, battery, contacts, sharing, location, apps, websites and searches. Instant, no model.
2. **d1 chooses the action.** Each of the 40 actions (and "none of these") is described in a sentence (`DevicePrompts.TOOLS`), and d1 gives each a probability in one pass. Where an action has a closed choice (play or pause, on or off, ring, vibrate or silent, which settings page), d1 chooses that too.
3. **LFM3 fills in the rest**: the person, the message, the time, the place. Its grammar allows only the action d1 chose and JSON of that action's shape, so it can't wander to another tool. An action with nothing left to fill needs no LFM3 call.
4. Without d1 on the phone, LFM3 picks the action and fills it in, in one call.

"Turn on a light" means the phone's flashlight. Smart-home lights need the Google Home APIs (a Google hub and Matter devices) and are planned for later.

### Nodel everywhere

The box isn't only inside the app:

- **Nodel Home: Nodel as your home screen.** Turn it on in *You*, then pick it when Android asks. Your launcher becomes:
  - a clock;
  - the box, which **searches your apps as you type** (tap one to open it) and sends anything else to Nodel;
  - **Nodel suggests**, and a glance at to-dos, food eaten today and what's coming up;
  - a dock of up to five apps (your phone's defaults for calls, messages, camera and browser until you pin your own);
  - **All apps**: swipe up on the dock or tap the grid button. Search them; long-press to add to the dock or see app info.

  The wallpaper shows through a light veil. Turn the switch off to go back to your old home screen. *Preview Nodel Home* shows it without changing anything.
- **Launcher shortcuts**: long-press Nodel's icon for *Tell Nodel*, *Speak to Nodel* or *Snap a photo*.
- **Home-screen widget**: the box on your launcher, with camera and mic.
- **Quick Settings tile**: pull down, tap *Ask Nodel*, speak. If the phone is locked, it asks you to unlock first.
- **Your digital assistant**: pick Nodel in *Settings › Default apps › Digital assistant app*, and the phone's assist gesture opens Nodel, already listening.
- **Morning brief** (off until you turn it on in *You*): at 8:00, one notification with what Nodel suggests today. It is made on the phone, and stays silent when there's nothing to say.
- **Check-ins** (off until you turn it on in *You*): Nodel's always-on loop (see above). One inbox, one WorkManager worker, timers, and an outbox with quiet hours and a daily budget, in its own small database (`loop.db`).

Nodel never adds these on its own: *You › Nodel everywhere* opens Android's own prompt for each one, and you confirm there.

### Notes and the note page

- **Notes** lists every note as a card, grouped by day: how it was captured (text, voice, photo, shared) with a coloured icon, the time, a title from its first sentence, the rest with Nodel's highlights, and a status ("3 remembered", "Organising on this phone", or "Couldn't organise · tap to retry").
- **The note page** has two tabs:
  - **Details**: a big title; property rows for date, how it was captured, the people, places and things in it, and status; then your full text with the exact phrases Nodel relied on highlighted. Voice notes have a play button.
  - **What Nodel learned**: each fact memory took from the note, as a card. Tap a fact to highlight its words in the note.
- Edit a note and Nodel re-organises it. Notes can be moved to the trash.

### Documents and photos: keeping them, and finding them again

Receipts, clinic letters, prescriptions, tickets, bills and warranties are the things you need again at the worst moment. Nodel keeps them, works out what each one is, and finds the right one when you ask.


**Keeping them**
- **Ways in:** take a photo, pick one from the gallery, **Add a document** (a PDF or a scan), or **share** images and PDFs from any app, one or several at a time.
- **Storage:** everything is copied into Nodel's private storage on the phone. Nothing is uploaded, and *Delete everything* removes it.
- **Reading:** every page is read on the phone by **LFM3-Omni**, which copies the text line by line, with a table's cells on one line joined with " | ". PDF pages are rendered with Android's PdfRenderer first. About 5–7 s a page.

**Working out what it is** (on the phone, at capture)
- **Rules first.** Weighted cue words decide the **type**: receipt, medical, prescription, ticket, invoice or bill, warranty, letter, ID, photo, or other.
- **Then LFM3**, which reads the recognised text (the first pages of a PDF), fills in the shop or clinic, the printed date and a one-line title. It decides the type only when the rules are unsure.
- **Totals and appointments are taken by rules**, not by the model. Text recognition can read a receipt's prices as a column of their own after the word TOTAL (ML Kit did, before LFM3-Omni), and the model then took the first price for the total; a rule takes the total line's amount, or the amount that is exactly the sum of the prices before it. Appointments a document mentions ("Blood test: Friday 4 December 2026 at 9:15") are found by rules and resolved on the phone; only future ones are kept.
- **The details are stored in their own table,** and a caption line is added to the note, so the item is findable by meaning and by keywords. People, places and organisations in it join the memory graph as with any note.

**How the agent knows what to retrieve**

A request like "show me the receipt for the kettle" or "find my medical checkup letter" is split into three parts. Rules do the splitting, so there's no model call:

| Part | Example | Used for |
|---|---|---|
| **What** | *receipt* → receipts; *medical checkup letter* → medical letters and prescriptions; *photos*, *voice notes*, *documents* → those kinds | A filter: only items of that type are considered |
| **About** | *kettle*, *Argos*, *Okafor* | Ranking: words found in the item's text, title or shop |
| **When** | *last week*, *in October*, *yesterday*, *last 3 days* | A filter on the printed date (or the day it was kept) |

Within the filter, items are ranked by the content words, by Nodel's hybrid search (meaning, keywords and the memory graph) and by recency. If nothing of that type mentions the words, the type filter is relaxed, so a letter read as "other" is still found.

**What you get back**
- Result cards with a thumbnail, *why this one* ("Receipt · 22 Nov 2026 · mentions “kettle”"), the matching words highlighted, and **Open**.
- If the document mentions a future appointment, a button such as **Add blood test to calendar · 4 Dec, 9:15 am**. It hands the details to the device agent, which shows its usual one-tap card.
- **Answering questions:** "How much was the energy bill?" and "When is my train?" are answered from the document's own fields, with its card; other questions from the notes, with citations.
- **Routing:** find / show me / where's / I need / do I have plus a receipt, letter, scan, photo and similar always go to memory, never to a phone action.

Documents are sorted from their text, not from the picture: LFM3-Omni copies the text, then LFM3 and the rules read it. Meal photos go to LFM3-VL. Video isn't supported yet.

### Health: meals, movement and goals

Nodel keeps a private health log next to your memory, and the assistant can talk about it.

**What it tracks**
- **Profile and goals:** height, weight, age, activity level; lose, keep or gain weight (¼, ½ or ¾ kg a week), a target weight and a daily step goal.
  - The daily calorie target is computed in code: resting energy (Mifflin-St Jeor) × activity, ± the weekly rate.
  - It never goes below 1,200 kcal (1,500 for men), whatever the goal, and the screen says why.
  - You can type your own target instead.
- **Meals:** snap a photo, pick one, type it ("two eggs on toast and a latte"), or tell the assistant ("I had porridge with a banana for breakfast").
- **Movement:** steps, active calories, workouts and weight from **Health Connect** (read only). If Health Connect has no steps, the phone's own step counter is used.
- **Weight:** log it ("I weigh 68 kg" works in the assistant, with Undo) and see the trend.
- **The day:** eaten vs target, a calorie range, protein, carbs and fat; burned = resting energy + movement; the last 7 days as a chart.

**Health cards in the assistant**
- Ask a health question and a card from Nodel's A2UI catalogue appears under the answer, with the Health tab's own numbers:

  | Card | Shows | Example question |
  |---|---|---|
  | **HealthToday** | eaten vs target as a ring, what's left, the macro split, steps and movement | "How many calories have I had?" |
  | **MealList** | each meal with its time and calories, and the day's total | "What did I eat yesterday?" |
  | **Macros** | protein, carbs and fat, then fibre, sugar and salt | "How much protein today?" |
  | **HealthWeek** | seven days of calories against the target, average steps, days logged | "How was my week?" |
  | **WeightTrend** | weigh-ins as a line, the latest, and the distance to your goal | "How's my weight?", "I weigh 72 kg" |

- These cards are **laid out on the phone**, chosen from the kind of question.

**Blood tests from your lab reports**
- Add a lab report to Documents (a PDF or a photo). Nodel reads it on the phone: LFM3-Omni copies the text with each table row on one line, and **rules** (no model) take each test, value, unit and printed reference range. (Not yet measured on a real lab report since LFM3-Omni replaced ML Kit.) A row without a unit or a range isn't taken as a result.
- **High, low or in range is worked out in code** from the report's own range. The numbers are copied from the page, never written by a model. Common OCR misreads of units ("mlUL" for mIU/L) are corrected.
- Nothing is stored apart from the document: each report is read again when needed, so adding or deleting one shows at once.
- In the assistant, or from **Blood tests** on the Health tab:
  - "Show my blood test results" gives **LabReport**: how many results are high, low and in range, with the ones outside the range first, each with its range and the value last time (↑ or ↓).
  - Tap one, or ask "What's my TSH?", for **LabTest**: the latest value against the lab's range and every earlier report as bars.
  - "Explain my TSH result" (or the button on the card) has **LFM3 explain it on the phone**: what the test measures, and that the result is above or below the lab's range. The facts in the prompt come from the report and code. Nodel says plainly that it doesn't diagnose, and ends with "Ask your doctor what it means for you."
- The sample reports used in the demo are fictional and say so on the page.

**Medicines from your prescriptions**
- Prescriptions and repeat slips in Documents (photo or PDF) are read on the phone. **Rules** take each medicine's name, strength, form, the directions as printed, the quantity and any printed repeat date. A line is a medicine only on a document recognised as a prescription, and only with a form or directions.
- **Code works out the rest:** doses a day from the directions ("one tablet twice daily" is 2; "as directed" stays unknown), and when the supply runs out (date dispensed + quantity ÷ doses a day). "Repeat due" is shown only when the prescription prints one; otherwise it says "runs out about".
- Health has a **Medicines** tile (days left for the next one, a bar per medicine) and page. Each medicine shows its directions in quotes, how much of the supply is left, and **Remind me to order it on …**: a week before it's due, as a Nodel reminder you confirm.
- In Ask: "what medicines am I on?", "when is my levetiracetam repeat due?". Nodel only repeats what the prescription says; for questions about a medicine it points to the pharmacist or GP.

**How a meal photo is estimated**
1. **LFM3-VL-2B reads the photo on the phone** (an optional 2 GB download, at onboarding or in You). The photo is shrunk to 768 px and re-encoded, which drops the location and camera data, and it goes to the model's engine on the phone, nothing else. With a grammar for `FoodAnalysis`, the model names each food, estimates portions and returns kcal with a low–high range, protein, carbs, fat, fibre, sugars, sodium and a one-line note, or says it isn't food.
   - Its engine starts on the first photo and stops a minute and a half after the last one, so the 2 GB model isn't kept in memory next to the others. The first photo takes about 17 s, later ones 10–25 s on the reference phone.
2. **Without the vision model**, LFM3 estimates the meal from your words; it can't see the photo, so Nodel asks you to describe it.
3. **Code checks the estimate** before you see it:
   - the total must match the items;
   - protein, carbs and fat must add up to the calories (if not, the estimate is marked low confidence);
   - the range must contain the estimate;
   - absurd values are clamped.
4. You choose how much you ate (¼ to 2×) and which meal, then tap **Log**. Nothing is logged before that. The card also says how the meal fits your day ("After this, about 640 kcal left").

**Talking about it**
- **Logging and totals are answered by code** from your log: "How many calories have I had today?", "Did I hit my step goal this week?", "How much protein yesterday?", "Have I lost any weight?".
- **Open questions go to LFM3 on the phone** with a health context built from your log: "What should I have for dinner?", "How's my diet this week?".
  - The context holds your profile, target, today's meals and macros, the last 7 days, steps and the weight trend. Every number is computed in code.
  - The prompt rules out medical advice, diagnoses and extreme diets.
- Questions that name a person ("What did Priya eat at the party?") or ask about your past ("When did I last go to the gym?") go to memory, answered from your notes.

Estimates are for everyday tracking, not medical advice. Photo estimates can be 20–40% off, which is why every meal shows a range.

### Memory: the graph, and a Cypher browser

The Memory screen opens on **Graph**: relate-memory's own memory graph viewer, styled like the rest of Nodel. People, places and things are linked by the facts about them. Tap one to see what memory knows and the exact words each fact came from (a note by its name, a chat by its date), with changed facts kept as history. Search, filter by kind or topic, and step the **timeline** back to see memory as it was after an earlier note. The agents' own records are drawn there too, as small squares in each agent's colour (Health red, Money blue, Personal brown, Plans gold): "Promise: send the Leeds deck" linked to Tom, "£150 paid · your half of the holding deposit" linked to Rosa, a lab report linked to its lab. A record that names no one is linked to you ("planned by", "belongs to"). The **Note** filter shows each note an agent read, linked to what was read in it. A password, code or ID number appears by what it is ("Wi-Fi password"), never its value. It runs offline in a WebView with network loads blocked.

**Cypher** switches to a small **graph browser over the stored graph**, in the manner of the Neo4j Browser: you write a Cypher query, and it draws the nodes and relationships that come back, exactly as they are stored.

- **A Cypher box with Run.** It opens with your conversations, message by message. Ready-made queries sit below it: Chats and what they taught, Entities and facts, Messages and facts, Preferences, No longer true, Reasoning traces, Health, Finance and Personal records, Everything.
- **Fast enough on a phone.** Queries run off the screen's thread, and nodes come back without their search vectors, which the browser never shows: Relate's Android client reads a vector a number at a time, about 31 ms for each node's 1,024 numbers. The first query took 38 s; it takes 1.7 s now.
- **The result is the graph.** A node is a circle coloured by its label (`Entity`, `Fact`, `Message`, `Preference`, `Conversation`…); a relationship is an arrow labelled with its stored type (`SUBJECT_OF`, `OBJECT`, `STATES`, `MENTIONS`…). A name is a property of a node; it is only used as the circle's caption.
- **Node details.** Tap a node to see its label, its `<id>` and every stored property. A grey ring offers **expand** and **hide**; a Message node can also open the note it came from.
- **Relationship details.** Tap an arrow to see its type, the pattern `(a)-[:TYPE]->(b)`, its `<id>` and properties.
- **Results overview**: how many nodes of each label and relationships of each type came back. Tap a label to hide or show it.
- **Expand** (or double-tap) runs a neighbours query for that node and adds what it is connected to. Expand again to collapse.
- **A live force layout** settles the graph; drag a node to move and pin it, pinch or use **+ / − / fit** to zoom.
- **A query that returns values** (`RETURN count(n)`) shows its rows instead of a graph.
- **A query that changes memory** (`CREATE`, `SET`, `DELETE`…) asks first: it happens at once and can't be undone.

### You


- A privacy summary with the mascot.
- **Export my memory**: one Relate file, made of the blocks you choose. Memory's people, places and facts always go in; Health, Money, Plans and Actions are switches, on; **Personal details** (ID numbers, passwords and codes, contact details, addresses) are a switch, off. "Memories only" leaves out your notes' text and their vectors; "Everything" puts them in.
- **Your name**: your notes rarely say it, but your letters do. Given your name, Nodel folds every person memory learned under it ("Ms Maya Hart" on a policy, with or without a title) into you, and later documents addressed to you are yours. Maya's demo fills in "Maya Hart". Only the whole name counts; someone with exactly your name would be counted as you too.
- **What left this phone**: the privacy ledger (below), **To-dos and activity** (reminders Nodel set and every action, with undo), and the **Memory graph**.
- **Answers you marked**: every thumbs up or down, with its question, answer and day, and Forget to take it back.
- **The AI on this phone**: the status of each model (LFM3-1.7B, d1-2B, LFM2.5-Embedding, LFM3-Omni-2B, LFM3-VL-2B) with a download button for any that is missing, and of the pipeline. Debug builds also have **Demo mode** there: Maya's calendar, place and Health instead of yours, with learning from your calendar and contacts paused (memory forgets them until it's off); off puts everything back.
- **Delete everything**: type DELETE to confirm. Notes, memories and the ledger are wiped; models are kept.

<br clear="right">

### The privacy ledger

*What left this phone* lists every request Nodel sends off the phone, word for word, with a headline count of identifying text sent. In this build nothing is sent (every model runs on the phone), so it shows zero. It stays for any future feature that uses the network, which must record each request there.

<br clear="right">

## Cards: the component catalog

Answers come with a card when a card shows it better: a person, how two people are connected, what you still need to do, what you spent, what happened last week, why you decided something, and health, lab-report and medicine answers. A request to do something gets an editable form: *"Remind me to call Priya tomorrow at 6pm"*, *"Plan dinner with Priya on Friday"*, *"Log £12.50 for lunch"*, *"Make a note that…"*. Nothing happens until you tap the form's button.

How a card is made, all on the phone:

1. **Gather.** `Gatherer` collects the records the question could need, from memory's graph (people, facts with your own words and the note each came from) and Nodel's records (to-dos, receipts, notes).
2. **Lay out.** Rules pick the components for the kind of question and the data found (`GenUiWriter.onPhone`); no model writes a card, so every name, number and quote on it is copied from your data.

A card is sent as **A2UI v0.9** messages and rendered natively by Jetpack `androidx.a2ui` with Nodel's own Compose catalog (`NodelCatalog`, id `https://github.com/pramodthe/nodel/a2ui/catalogs/nodel/v2`). Each component takes one `data` binding and an optional `title`. The footnote under a card says who laid it out. In debug builds, `--ez catalog_tour true` shows all 29 components in Ask, filled from the phone's data.

| Group | Components | What they show |
|---|---|---|
| Layout | `Column`, `Heading` | Stacks and section headings |
| People | `PersonCard`, `PersonHeader`, `RelationChips`, `PeopleTable`, `PathView` | One person from memory with each fact and the words it came from; a compact header; how they're linked to others; everyone you know; how two people are connected |
| Memories | `FactList`, `Timeline`, `QuoteCard`, `DecisionCard`, `StatTiles` | Dated memories as a list or a timeline; your own words as evidence; a decision with its reason and what it led to; headline numbers |
| To-dos | `PromiseList` | Open to-dos and reminders, each with a remind button |
| Money | `MoneySummary`, `BarChart`, `PurchaseList` | Spending from receipts and "spent £…" notes: total, by week, each purchase |
| Forms | `ReminderForm`, `EventForm`, `NoteForm`, `ExpenseForm` | Editable drafts; submitting one is the confirmation (a reminder gets the usual Done card with Undo; an event opens your calendar filled in) |
| Home | `DailyBrief` | The suggestion cards on Home |
| Health | `HealthToday`, `MealList`, `Macros`, `HealthWeek`, `WeightTrend` | One day of eating and movement, the meals logged, protein / carbs / fat, seven days, weight over time |
| Documents | `LabReport`, `LabTest`, `MedicineList` | One blood-test report, one result over time, the medicines on your prescriptions |

A tap inside a card (open a note, explain a result, set a repeat reminder) goes back to the phone as an event, where code decides what happens. A card saved in an old conversation that uses a component no longer in the catalogue is not drawn; its answer text stays.

## Architecture

Nodel is one Android app with no server of its own. Everything it knows lives in two files on the phone: a Room database (notes, documents, to-dos, the health log, the privacy ledger) and a **context graph** (`memory.rl`, an embedded graph database). Every model runs on the phone; the network is used only to download them.

### The big picture

Everything is one Android app. What you capture is saved first in a Room database, then each note and document becomes
a **source** of the context graph, a single [Relate](https://github.com/relatedb/relate) file (`memory.rl`), Neo4j's
embedded graph database, queried in Cypher. Memory's people, places and facts and six agents' own records (Health,
Finance, Personal, Plans, Actions, Follow-ups) live side by side in that file, each part under its own ontology, all joined to the
source they were read from. Learning a note: GLiNER2.5 marks the names, code lists every fact the ontology allows, d1
answers yes or no to each, and relate-memory keeps a fact only if its quote is in your exact words. Ask's router (a route
you corrected, then rules, then d1) sends each message to one agent: the graph agents, tried in turn (Follow-ups, Actions, Health,
Finance, Personal, Plans), answer with fixed Cypher functions, chosen by rule or by d1; memory answers a person with a card from
the graph, and anything else from the notes (vectors and full text), with the graph showing where to look; the device
agent shows what it will do and waits for you; the general agent answers the time and dates in code, the rest with LFM3.

```mermaid
%%{init: {"flowchart": {"htmlLabels": false}}}%%
flowchart TB
  subgraph UI["What you use"]
    direction LR
    CAP["Capture<br/>type, speak,<br/>share, snap"]
    ASK["Ask<br/>text, voice,<br/>a photo"]
    LIVE["Voice mode<br/>hands-free<br/>talk, camera"]
  end

  CAP --> Q[("Job queue<br/>in Room")]
  Q --> PIPE["Read photos<br/>and PDFs,<br/>embed pieces"]
  PIPE --> ROOM[("Room<br/>notes, docs,<br/>vectors, logs")]
  ROOM --> SYNC["SourceSync<br/>each note is<br/>a source"]
  SYNC --> LX["Extraction<br/>GLiNER2.5<br/>names; d1<br/>says yes/no"]
  LX --> RM["relate-memory<br/>keeps facts<br/>quoted from<br/>your words"]
  RM --> MEMB
  ROOM --> REB["Rebuilds<br/>rules and d1<br/>read records"]
  REB --> AGB

  LIVE -- "speech written down;<br/>not English: ignored" --> ASK
  ASK --> RT{"Router<br/>rules, d1"}
  RT -- "your records" --> GA["Graph agents<br/>d1 picks a<br/>Cypher query"]
  GA <-->|Cypher| AGB
  RT -- memory --> MEM["Memory<br/>person card<br/>or notes"]
  MEM <-->|"who links<br/>to whom"| MEMB
  MEM --> NS["Notes search<br/>vectors and<br/>full text;<br/>cites notes"]
  RT -- "phone action" --> DEV["Device agent<br/>you confirm,<br/>undo"]
  DEV --> ROOM
  RT -- "everyday" --> GEN["General<br/>clock, LFM3"]

  subgraph REL["memory.rl · Relate 1.6.0 · one embedded graph file"]
    direction LR
    MEMB["Memory<br/>people,<br/>places,<br/>facts with<br/>quotes"]
    AGB["Agents'<br/>records<br/>Health,<br/>Finance,<br/>Personal,<br/>Plans,<br/>Actions,<br/>Follow-ups"]
    AGB -- "FROM_SOURCE,<br/>people, places" --> MEMB
  end
  REL -- "Export: the<br/>blocks you choose" --> RL[(".rl file<br/>on a laptop")]

  subgraph ENG["Models: llama.cpp, one app process each, on the NPU"]
    direction LR
    LFM["LFM3-1.7B<br/>writes"]
    D1["d1-2B<br/>decides"]
    EMB["LFM2.5-<br/>Embedding<br/>finds"]
    OMNI["LFM3-Omni<br/>reads, hears,<br/>speaks"]
    VL["LFM3-VL<br/>meal photos"]
  end
```

### How the app talks to Relate

Nodel has no graph server: Relate runs inside the app's own process. relate-memory (the author's memory library, pure
Kotlin) and the agents' code (`HealthGraph`, `FinanceGraph`, `PersonalGraph`, `PlansGraph`, `ActionsGraph` write;
`HealthAsk`, `FinanceAsk`, … read) both reach the same file through Relate's Java client
(`ai.relatedb:relate-android` 1.6.0) and its native engine, built for arm64. One writer holds the file at a time
(`memory/NodelMemory`). Each agent's ontology (a YAML file in the Neo4j Ontology Graph Spec format) is translated in a
scratch file and added to the graph type; the Memory screen is relate-memory's own graph viewer; an export is a fresh
`.rl` file with the blocks you choose, which a laptop's `relate` tool or Relate's read-only MCP server opens.

```mermaid
%%{init: {"flowchart": {"htmlLabels": false}}}%%
flowchart LR
  subgraph APP["Nodel's process · Kotlin"]
    direction TB
    NM["NodelMemory<br/>one writer"]
    LIB["relate-memory<br/>0.3.1"]
    AG["Agents'<br/>graphs"]
    ONT["Ontology<br/>rules, one<br/>per agent"]
    ASKS["Agents'<br/>answers"]
    VIEW["Memory<br/>screen"]
    EXP["Export"]
  end
  JAVA["Relate Java<br/>client 1.6.0"]
  ENGINE["Relate<br/>engine<br/>native, arm64"]
  FILE[("memory.rl")]
  OUT[("export.rl")]
  LAPTOP["A laptop<br/>relate CLI,<br/>MCP"]

  NM --> LIB --> JAVA
  AG -- "MERGE, CREATE" --> JAVA
  ASKS -- "fixed queries" --> JAVA
  ONT -- "ALTER CURRENT<br/>GRAPH TYPE ADD" --> JAVA
  VIEW --> LIB
  EXP --> JAVA
  JAVA -- JNI --> ENGINE --> FILE
  EXP --> OUT --> LAPTOP
```

Relate enforces each ontology: a medicine without a name, a lab result that isn't a number, or a `PRESCRIBES` that
doesn't end at a medicine is refused. Adding an agent's ontology to the graph type, rather than applying it, keeps
relate-memory's own uniqueness rules.

### What the graph holds

Memory's part is relate-memory's schema; the agents' records are joined to it by two kinds of link: the source they were
read from, and the people, places and organisations memory already knows.

```mermaid
%%{init: {"flowchart": {"htmlLabels": false}}}%%
flowchart LR
  U(("User")) -- HAS_CONVERSATION --> S["Source<br/>a note or<br/>a document"]
  U -- HAS_PREFERENCE --> P["Preference"]
  S -- HAS_MESSAGE --> M["Message<br/>one part"]
  M -- HAS_CHUNK --> C["Chunk<br/>+ vector"]
  M -- MENTIONS --> E["Entity<br/>a person,<br/>place, thing"]
  M -- STATES --> F["Fact<br/>type, quote,<br/>valid, ended"]
  E -- SUBJECT_OF --> F
  F -- OBJECT --> E2["Entity"]
  F -- SUPERSEDED_BY --> F2["Newer fact"]

  subgraph AGENTS["The agents' records"]
    direction TB
    H["Health<br/>Medicine,<br/>LabResult …"]
    FI["Finance<br/>Spending,<br/>Bill, Loan …"]
    PE["Personal<br/>Identifier,<br/>Secret …"]
    PL["Plans<br/>Plan,<br/>Promise …"]
    AC["Actions<br/>Action, Tool"]
  end
  AGENTS -- FROM_SOURCE --> S
  AGENTS -- "AT, WITH,<br/>INVOLVES …" --> E2
```

Ask's chat is a conversation of its own beside the sources. The agents' labels in full: Health `Medicine`,
`Prescription`, `LabReport`, `LabResult`; Finance `Spending`, `Bill`, `Income`, `Payment`, `Loan`, `Regular`, `Saving`,
`Warranty`; Personal `Identifier`, `Secret`, `ContactPoint`, `Address`, `Expiry`, `MedicalDetail`; Plans `Plan`,
`Promise`, `Deadline`; Actions `Action` and its `Tool` (the 40 phone tools). So a note, what memory learned from it and
what each agent read in it are one path apart: "which notes did Finance read
Halcyon's invoices from, and who else do they mention?" is one Cypher query.

### How one question is answered

```mermaid
sequenceDiagram
  autonumber
  participant U as You
  participant R as Router
  participant A as Ask
  participant G as Context graph
  participant N as Notes (vectors + full text)
  participant L as LFM3-1.7B
  U->>R: "What's the phone number for Daniel's sister?"
  R->>A: a memory question (rules, then d1 when the rules can't tell)
  A->>G: who do the people it names link to?
  G-->>A: Daniel → Rosa
  A->>N: search the question, plus "Rosa"
  N-->>A: note pieces, numbered: "His sister is called Rosa" [3], "Rosa's number is 07700 900123" [5]
  A->>L: the question + the numbered sources (+ what you told Nodel in the chat about it)
  L-->>A: "The phone number for Rosa (Daniel's sister) is 07700 900123 [5]."
  A-->>U: the answer, kept only because it cites a source
```

The graph finds the way and the notes give the words: a fact a small model learned can be wrong, so the answer is
written from the notes themselves. A question about a person memory knows goes straight to the graph and comes back as
a person card. On Maya's 25 test questions, Ask gets 95% of the key points in its latest run (85–98% over the last nine runs;
18 of 20 fully), cites the right note for 10 of 20, and answers in 4–5 s on the phone (`bench/results/memory/maya-questions.md`). Each sentence of an answer must name only people and things its cited notes write: "Priya's surname is Maya [8]" cited a note whose only "maya" was in an email address, and is now left out (`Verifier.unnamed`). A sentence LFM3 adds after the answer with "also" is left out too: it was where most false statements were ("You also texted Daniel about it but he said no", when Maya said no), and LFM3's replies stating something false went from 19 to 10 of 28, with no key point lost (`Verifier.addOns`, `bench/results/memory/notes-add-ons.md`). A "Who is" card opens with
one sentence from the notes that name the person ("Aunt Carol is Mum's younger sister."), above the graph's facts.

### The context graph: every note is a source

Nodel's long-term memory is [relate-memory](https://github.com/pramodthe/relate-memory) 0.3.1, the author's open-source memory library, on [Relate](https://github.com/relatedb/relate) 1.6.0, an embedded graph database (`memory.rl`, Cypher), from Neo4j's official Android package (`ai.relatedb:relate-android`). Relate 1.6.0 upgraded the 1.4.0 memory file it was given, one way; a laptop's `relate` tool must be 1.6.0 or newer to open it.

- **Sources.** Every note and document is a *source* (`addSource`): searchable at once, then learned one part at a time (`learnSource`). Calendar events and starred contacts are sources too, each behind a switch in Settings (off by default). A `Connector` interface (`memory/sources/`) adds more; Gmail is the interface only so far.
- **Facts quote their words.** The models propose entities, facts and preferences; the library keeps a fact only if its type is in the ontology and its evidence quote is found in the source's exact words. Each fact links to the source it came from.
- **Memory follows your notes.** Editing a note forgets what its old text taught and learns the new text; a fact it had ended becomes current again. Deleting a note forgets only its facts (what something else also said stays). A source with an author (an email from Anna) never changes *your* facts or preferences. These behaviours are checked on the phone by `SourceEvidenceTest`.
- **Where learning runs.** On the phone, while Nodel is open and in a background job that shows a "learning your notes" notification while it works. A new capture is sorted first (its type, title and dates), and learning waits for it, so a document is filed within seconds.
- **Export.** `memory/MemoryExport.kt` closes the memory file for a moment, copies it, and writes a fresh Relate file with only what is live (Relate leaves deleted data in a file's free space, so a plain copy could carry deleted notes); the user chooses its blocks (memory's people, places and facts always; Health, Money, Plans and Actions on; Personal details off unless switched on); "memories only" leaves out the notes' full text and the vectors made from it, keeping each fact's quote (about 15 s on the phone), "everything" puts them in (about 20 minutes: 190 MB of vectors). Opening it on a laptop and over MCP: [`docs/memory-on-laptop.md`](docs/memory-on-laptop.md).
- **Health has its own part of the graph.** Medicines, prescriptions and lab results from the user's documents are typed nodes (`Medicine`, `Prescription`, `LabReport`, `LabResult`) under Health's own ontology ([`assets/memory/health-ontology.yaml`](app/src/main/assets/memory/health-ontology.yaml), in the Neo4j Ontology Graph Spec format), linked to the organizations memory already knows: on Maya's documents, Levetiracetam 500 mg `DISPENSED_BY` Boots Pharmacy, three reports `FROM_LAB` Sussex Pathology, and TSH 3.9 → 5.1 → 6.8 mIU/L in one Cypher query. **Relate enforces the ontology:** a medicine without a name, a result that isn't a number, or a `PRESCRIBES` that doesn't end at a medicine is refused. Relate's `db.ontology.apply` replaces a database's whole graph type, which on the memory file dropped relate-memory's own 8 uniqueness rules; so Relate translates the ontology in an empty scratch file, and the resulting graph type is *added* to the memory file (`ALTER CURRENT GRAPH TYPE ADD`): memory's 8 rules kept, Health's 31 added. The nodes are rebuilt from the documents whenever they change, by the same parsers as the Health screen (`health/HealthGraph`). **Health answers from it** (`health/HealthAsk`): d1 picks one of eight fixed graph functions (a result at a time, a result over time, what was out of range, the reports, one medicine, what came from a place…), code fills its arguments from the graph's own names and writes the answer from the rows, and when nothing matches it says so ("I don't have a Potassium result from November"). On a health question set written from Maya's documents, 45% of key points became 100%, and 1 of 5 traps became 5 of 5 ([details](bench/results/health/health.md)). Health was the first agent with its own ontology; Finance, Personal, Plans and Actions are the second to fifth (below).
- **Finance has its own part of the graph too.** Every amount in a note is found by rule with its sentence, and d1 says what it is (bought, a price someone else paid, regular, income, received, lent, owed, paid back, paid out, saved); code reads who it is with (a name memory knows, from the amount's own sentence first), when it is due, an invoice's number, "a month", "cancelled". Receipts, bills and warranty cards come from the documents' fields. They become `Spending`, `Bill`, `Income`, `Payment`, `Loan`, `Regular`, `Saving` and `Warranty` nodes under Finance's ontology ([`assets/memory/finance-ontology.yaml`](app/src/main/assets/memory/finance-ontology.yaml), 90 rules, added like Health's), linked to the shops, clients and people memory knows, and Cypher settles them: Maya's £40 back to Priya `REPAYS` her debt, Halcyon's £1,800 `PAYS` invoice #014, so invoice #017 shows as unpaid. **Finance answers from it** (`finance/FinanceAsk`): d1 chooses one of twelve functions among those the question has words for ("pay me back" can only mean money owed to the user), code fills it in and quotes the note's own sentence. On 25 questions written before any finance code, 60% of key points became 100%; two held-out sets, each run once, scored 83% and 96%, and what they caught was fixed ([details](bench/results/finance/finance.md)).
- **Personal details are copied, never written.** ID and reference numbers, passwords and codes, phone numbers and emails, addresses, expiry dates, blood group and allergies are found by rules on the value's shape and the label written next to it ("My NHS number is 999 123 4567", "Policy number: HM-55821-C", "changed the lock combination to four seven one nine", "Mum, on 07700 900456"), and kept as the exact words of the note or document: `Identifier`, `Secret`, `ContactPoint`, `Address`, `Expiry` and `MedicalDetail` nodes under Personal's ontology ([`assets/memory/personal-ontology.yaml`](app/src/main/assets/memory/personal-ontology.yaml)), linked to who issued them or whose they are. **Personal answers from it** (`personal/PersonalAsk`): the question's words say the kind of detail, whose ("Daniel's sister" is Rosa, through memory's links) and about what; d1 chooses only when several records fit. A detail that isn't recorded is refused, and in Live an ID number or password is shown, not read aloud. On 25 questions, 68% of key points became 100%; LFM3 had answered from the right notes but changed the values (non-breaking hyphens in a Wi-Fi name, a frame number missing its end). Two held-out sets run once: 92% and 83% ([details](bench/results/personal/personal.md)).
- **Plans has its own part of the graph too.** Each sentence with a day ("Saturday 14th at 11", "sunday the thirteenth of december", "by the thirtieth") or promise words is found by rule and its day read against the note's own date; d1 says what it is (a plan, the user's promise, someone's promise to the user, a deadline); rules decide who promised whom ("he asked me to…" is a promise to whoever asked). `Plan`, `Promise` (by, to) and `Deadline` nodes under [`plans-ontology.yaml`](app/src/main/assets/memory/plans-ontology.yaml), linked to people and places and to the note (`plans/PlansGraph`, `plans/PlansAsk`). With calendar access, Plans also reads the phone's calendar for the question, without keeping it (`core/time/PhoneCalendar`), so "When am I seeing Priya?" gets the calendar's exact day and time; tests use Maya's made-up calendar (`--es calendar maya`, [`testdata/maya/calendar.jsonl`](testdata/maya/calendar.jsonl)), never the phone's. 23 questions: 67% from the notes → **89%**; held out, run once: 71% → 71% ([plans](bench/results/plans/plans.md)).
- **Actions has its own part of the graph too.** Every entry of the Activity log is an `Action` (its tool, what was written or set, who, when, done, opened or undone), linked to the `Tool` it used (the 40 phone tools are `Tool` nodes: the graph holds what Nodel can do as well as what it did) and to the person memory knows, under [`actions-ontology.yaml`](app/src/main/assets/memory/actions-ontology.yaml) (`actions/ActionsGraph`, `actions/ActionsAsk`). It answers only questions about what you asked it to do, with its own sentences: Nodel opens a call or a text for you to finish, so it never says one happened. 20 questions: 2% → **100%**; held out, run once: 21% → 83% ([actions](bench/results/actions/actions.md)).
- **Follow-ups have their own part of the graph too.** Each promise or deadline a check-in follows up is an `Outcome` node (what Nodel asks, your answer or the note or text that showed it done, when), linked to the person it concerns (`CONCERNS`) and to its note, under [`outcomes-ontology.yaml`](app/src/main/assets/memory/outcomes-ontology.yaml) (`agent/loop/OutcomesGraph`). The answers themselves are kept in Nodel's database, so a rebuilt graph never loses one. Ask answers "Did I keep my promises?" from it with one Cypher query and rules (`agent/loop/KeptRules`): a question about paying goes to Finance first, one about a text or call to Actions. 17 questions: 44% → **94%**; held out, run once: 45% → **91%**; the notes had said "yes" to 4 promises only made ([kept](bench/results/followups/kept.md)). Not on the graph screen yet.
- **The graph screen** is relate-memory's own viewer (`graphData` + `graphPage`) in a WebView with network loads blocked, restyled to Nodel's look from outside the library (`GraphSkin`). `AgentLayer` adds the agents' 98 records (lab results are counted on their report, not drawn) and the notes they came from to the viewer's data, and teaches the page their kinds by exact text changes; `AgentLayerTest` fails if a new version of the library moves one.

### How a message becomes facts

`memory/LfmExtraction` splits the work by what each model is good at. LFM3-1.7B, asked to write all the facts of a message as JSON, named the right things but stated almost none of them (0.22 facts F1). d1 can't write, but it answers a yes-or-no question well and fast, many at a time. GLiNER2.5 can't write either, but it marks the names in a text better than a writer lists them.

1. **GLiNER2.5 base marks the things** the message names (people, organisations, places, things), as spans of its words: "rang Daniel" gives "Daniel", never "Rang Daniel". Code joins a title to its name ("Dr" + "Okafor"), drops pronouns, possessives and short codes ("MCV"), and asks d1 whether a one-word "place" is a person ("drinks with priya"). Without GLiNER, LFM3 lists them under a grammar that allows only words of the message or names memory already knows.
2. **Preferences, only when there are some.** d1 is asked whether the message states one of the writer's own preferences, allergies, limits (such as a budget) or habits; only then does LFM3 write them, with exact quotes.
3. **Code lists the candidates.** For every pair of things, every fact type relate-memory's ontology allows between their kinds ("Rosa SIBLING_OF Daniel", "Rosa LIVES_IN Lisbon"…), each as a plain sentence.
4. **d1 answers yes or no to each**, and to whether each fact memory already holds about them has ended. Up to 16 questions go in one pass.
5. **Rules keep one fact per pair**: a specific fact at d1 ≥ 0.6 wins over a vague one, which needs ≥ 0.8; dates, amounts, feelings and generic words are never things. A family tie the message names ("my mother Rosa") sets that fact's direction, and a family tie or "manages" needs a word for it in the message.
6. **The library checks** each fact's type and quote, as above.

For 23 fact types, d1's yes counts only with a cue word near the fact's other end, in its sentence or document line (`memory/FactCues`): on Maya's documents d1 had made every letterhead the user's employer, her lab results things she owns, and "Messaged Tom" (in a note that said "Mum" elsewhere) the user Tom's parent. With the rule, gold 0.86 → 0.90 and held-out 0.80 → 0.89, no gold trap left; the 173 such facts already in Maya's memory were removed after reading each ([fact-cues](bench/results/memory/fact-cues.md)).

Without d1 on the phone, one LFM3 call extracts everything, as before (much worse). On the phone, GLiNER2.5 + d1 with cue words scores facts F1 0.90 on relate-memory's gold set and 0.89 on a held-out set (0.86 and 0.80 without them), in 1.5–2 s a message; LFM3 + d1 scored 0.79 and 0.80 in 4–4.5 s. The sets, every variant tried and how to rerun them are in [`bench/extraction`](bench/extraction/summary.md); the whole flow is in [`docs/extraction-pipeline.md`](docs/extraction-pipeline.md).

### Running on a phone

- **llama.cpp inside the app.** Each model runs as llama.cpp's server (release b13024, Snapdragon build) in an app process of its own: a foreground service with `android:process`, where a small JNI bridge calls the server library in-process, because Android doesn't let a separate program load the NPU's vendor library. Nodel reaches each engine on 127.0.0.1 with a key made at each start. An engine ends itself when Nodel is gone.
- **On the NPU.** LFM3-1.7B loads in about 2 s and writes about 24 tokens a second; d1 chooses among a handful of options in about 0.1 s; an embedding takes about 23 ms. Each engine falls back to the CPU if the NPU can't load it.
- **Heat.** Running three language-sized models at full load heated the reference phone to a battery temperature of 52 °C, so Nodel uses at most two at a time; the vision engine starts only for a meal photo and stops when idle.
- **Typed answers by grammar.** Every structured answer (a phone action's fields, a document's details, a meal estimate, the things in a message) is a Kotlin class; `core/ai/Schema.kt` turns it into a GBNF grammar, so a model can only write JSON of that shape. d1's answers are probabilities over the options it was given, so it can't invent one.
- **Learning in the background.** Started while Nodel is open, learning continues as foreground work with a notification until every note is learned. Some phones' battery managers freeze background apps anyway (ColorOS does, until *Allow background activity* is on for Nodel); then learning continues the next time Nodel is open.
- **The pipeline is durable:** notes are saved first, then processed by a Room job queue that survives process death and backs off when the model is busy.
- **arm64-v8a only:** llama.cpp's NPU build and Relate are built for it.

More: [How a note becomes memory](docs/extraction-pipeline.md) · [What memory may store](docs/ontology.md) · [Your memory on your laptop](docs/memory-on-laptop.md).

## The models: what runs where, and why

### Five small models, each for what it does well

| Model (Liquid AI) | Size | Does | Used for |
|---|---|---|---|
| **LFM3-1.7B** | 1.8 GB (Q8_0) | Writes | Names in a message, the fields of a phone action, a document's details, answers from memory and the notes, general and health questions, summaries and translations |
| **d1-2B** | 1.8 GB (Q8_0) | Decides: answers yes/no and choice questions with a probability each, without writing | Which facts a message states and which have ended; which agent gets a message; which phone action, and its closed choices |
| **LFM2.5-Embedding-350M** | 380 MB (Q8_0) | Turns text into 1,024 numbers | Finding notes and memories by meaning |
| **LFM3-Omni-2B** | 1.5 GB with its image and audio part (4-bit Q4_0) | Copies the text in a picture; writes down speech; speaks | Photos and PDF pages, voice notes, speaking to Ask, Live mode (hearing, the camera's picture, its voice) |
| **LFM3-VL-2B** | 2 GB with its image part (Q8_0), optional | Looks at a picture | Meal photos |

One more, not a Liquid model: **GLiNER2.5 base** (`fastino/gliner2.5-base-v1`, 194M parameters, 780 MB, Apache 2.0,
optional) marks the people, organizations, places and things a note names, for memory. LFM3 used to list them and stored
names such as "Rang Daniel" (from "rang Daniel"); GLiNER only marks words of the note. With d1 deciding the facts as
before, in the app on the phone, it found the names at F1 0.97 against LFM3's 0.89, and scored facts F1 0.86 against
0.79 on relate-memory's gold set and 0.80 against 0.80 on a held-out set (0.87 against 0.84 when a near-miss name such
as "Dr Patel" for "Dr. Patel" counts), in under half the time: 2.0 s a message against 4.5 s. Learning Maya's 40 demo
notes took under 5 minutes instead of 10 (`bench/extraction/summary.md`). It runs on four CPU cores through gliner-rs, in
Nodel's own native library (`native/nodel-gliner`), about 0.4 s a sentence, and is freed after 90 s without a note;
without it, LFM3 lists the names as before.

No Google model is left: d1, with its image part (200 MB, downloaded with it), tells a meal photo from a document or anything else in one pass of about 0.7 s; on 24 test photos it sorted all 24, where ML Kit's image labels, which it replaced, got 22 (`bench/results/vision/photo-sort.md`). LFM3-Omni also looked at meal photos, at 4-bit and at 8-bit, but its calories were far off (a sushi platter at 120 kcal) and it took a receipt for breakfast, so meals stay with LFM3-VL.

**Why not one bigger model?** The phone had a 4B model before (Qwen3.5-4B, 2.6 GB): it scored 0.52 facts F1 at 12.7 s a message, and routing or choosing a phone action meant generating text. A decision model answers those questions in one pass, with a probability per option, in about a tenth of a second; the small writer only writes what needs writing. Measured on the same phone, the pair learns facts better (0.79; 0.86 with GLiNER2.5 naming the things; 0.90 with cue words) and faster (4.5 s, and 2.0 s), and routes 37 of 39 test messages right (LFM3 alone: 32).

### How each task is routed

`core/ai/AiClient.kt` is the one door to the models. Nothing is sent off the phone.

| Task | Rules first? | Model |
|---|---|---|
| Route a message (device, memory, health, save, general; the graph agents for health records, money, personal details, plans and promises kept) | yes | rules, then d1 (LFM3 without d1) |
| Split a message that asks two things ("What's Rosa's number, and how much did I pay her?") | no | a rule; each part to its agent, one reply written by LFM3 |
| Learn a note, document or chat message | | GLiNER2.5 marks the names (LFM3 without it), d1 decides the facts |
| Answer from the notes | month names, "why" needs a reason | LFM3, from the notes found by meaning, by words and by memory's links |
| Answer an amount or a time from a document ("How much was the energy bill?") | yes | none: the document's own fields |
| Understand a phone command | yes | d1 chooses the action and its closed choices; LFM3 fills in the rest |
| Sort a photo (a meal, a document or anything else) | | d1 with its image part, one choice question |
| Read the text in a photo or PDF page | | LFM3-Omni |
| Write down a voice note or what you say to Ask | | LFM3-Omni |
| Read a document or receipt | type, total, dates, appointments | LFM3 (shop, title, printed date) |
| Estimate a meal photo | | LFM3-VL; without it, LFM3 from your words |
| Estimate a typed meal, health and general questions | logging and totals | LFM3 |
| Find notes and memories by meaning | | LFM2.5-Embedding |

Every answer says where it was made: **Answered on this phone**.

## Design system

The UI is native Jetpack Compose with one set of tokens (`core/ui/Theme.kt`), shared by the app screens and the generated-screen catalog:

| Token | Value | Used for |
|---|---|---|
| Canvas | `#F2F3F5` | Page background |
| Card | `#FFFFFF`, 28 dp corners, soft shadow | Every card, the bottom bar, round buttons |
| Ink | `#16181D` | Text, primary buttons, the selected tab, your chat bubbles |
| Accent | `#3D6BFF` | The assistant, links, focus rings, "true now" |
| Kinds | violet `#8B5CF6`, amber `#F59E0B`, mint `#10B981`, red `#E5484D` | Icon discs for people, due items, money and time, overdue items |
| Highlight | `#FFF1B8` | The exact words of yours that Nodel relied on |
| Graph labels | Person `#4C8EDA`, Place `#57C7E3`, Organization `#F79767`, Project `#C990C0`, HealthItem `#F16667`, Thing `#8DCC93` | Graph nodes, avatars, legend |

- **Type:** Inter for everything. Large two-tone headlines (ink plus grey), 18/16/14 titles, 15/22 body.
- **Shapes:** cards at 28 dp, tiles and fields at 18 dp, pills fully round.
- **Motion:** only the mascot moves (a gentle float and glow, faster while Nodel is thinking), and it stays still when the system turns animations off.
- **Light only.**

## What we learned about small models on a phone

Nodel moved from one 4B model doing everything to small models that each do one job. These are the findings that
shaped it. Each was measured on the phone, and every run, including the ones that failed, is in [`bench/`](bench).

- **Split a hard task into the parts each model does well.** Asked to write every fact in a message as JSON,
  LFM3-1.7B scored 0.22 facts F1: it named the right people, then stated almost no facts. With the same model naming
  the things, code listing every fact the ontology allows between them and d1 answering yes or no to each, it scored
  0.79: above the 4B model it replaced (0.52), in about a third of the time.
- **A decision model beats a writer at choosing.** d1 gives each option a probability in one pass, so it can't invent
  an option or drift. It routed 37 of 39 messages in about 0.1 s; LFM3, writing the agent's name, got 32 in about
  0.35 s. For phone actions, d1 choosing and LFM3 filling in only the details got 36 of 37 new requests, with no wrong
  action; LFM3 alone got 30.
- **For names, use a model that can only point at words.** Listing names, LFM3 stored "Rang Daniel" (from "rang
  Daniel") and "I'm" as people. GLiNER2.5 base, 194M parameters on the CPU, marks spans of the text, so a name is always
  words the user wrote. Names F1 went from 0.89 to 0.97, facts F1 from 0.79 to 0.86 (the held-out set stayed at 0.80),
  and learning took under half the time: 2.0 s a message instead of 4.5 s.
- **Let the graph find the way, and the notes give the words.** A fact a small model learned can be wrong: the graph
  once held "you are Rosa's parent". So Ask doesn't answer from the graph's facts. It uses the graph's links to widen
  the search ("Daniel's sister" also searches Rosa), then LFM3 answers from the notes themselves and must cite them.
  Ask now gets 95% of the key points on Maya's 25 questions (85–98% over its last nine runs); the runs that took it there from 53% are in
  [the report](bench/results/memory/maya-questions.md).
- **At 1.7B, the prompt's wording matters more than more context.** Replayed on the same sources, rewording the
  answer prompt ("answer first; connect only what a source connects") took key points from 37% to 60%. Cutting the
  sources from 12 to 8 cost 8 points. LFM3 also found an answer and then wrote NOT_FOUND after it, so code keeps a cited
  answer that ends in a stray NOT_FOUND.
- **Give code everything code can be sure of.** The model proposes; code checks quotes, dates and phone actions.
  LFM3 read "in October" as a range around today, so a rule now reads a named month. A rule takes a receipt's total. An
  answer to "why" must give a reason, or it counts as not found. "How much was the energy bill?" is answered from the
  document's own fields in 0.2 s; before, it went to the general agent, which said it had no access.
- **One small multimodal model replaced ML Kit's text recognition and the phone's speech recognizer.** LFM3-Omni at
  4-bit reads documents with 0% of words wrong, where ML Kit got 11% (it read a receipt's prices as a column after
  TOTAL). It writes down speech with about 4% of words wrong, in under a second for 5 s of speech, and speaks Live's
  replies. 8-bit was no more accurate, and slower. How it is asked matters: told by an instruction to write speech
  down, it did what a third of spoken requests said ("What's the capital of Peru?" came back as "Lima", "Write a
  haiku" as a haiku); sent as plain speech recognition ("Perform ASR."), it wrote all of them down, but it writes
  "Thank you." for a fan's hum, so a text of four words or fewer gets a second look
  ([voice/verbatim](bench/results/voice/verbatim.md)). It isn't a nutritionist, though: it put a sushi platter at 120 kcal,
  so meal photos stay with LFM3-VL.
- **A decision model can also look, and a smaller picture is enough.** d1, with its 200 MB image part, sorted 24 of
  24 photos into meal, document or other; ML Kit's labels, which it replaced, got 22 of 24 on meal-or-not alone.
  Sending the photo at 384 px instead of 768 px was just as accurate, and cut the time from 3.8 s to under 1 s.
- **Similar words aren't the same request.** To make the router remember corrections, a new message should follow a
  corrected route only if it needs the same route. By LFM2.5-Embedding's similarity, "how long do I boil an egg" and
  "how long did I boil the egg" score 0.97, yet one is a general question and the other is about the user's life; pairs
  that need the same route scored 0.78–0.99, look-alikes that don't 0.51–0.97. Requiring the same sentence shape too
  (question or command, about the user or not, past or present) rejected all 10 look-alikes; a corrected route is reused
  only for close rewordings ([details](bench/results/agent/route-memory.md)).
- **A typed subgraph answers what a template can't.** Health re-read the documents with one answer template ("your TSH was 6.8, last
  time 5.1"), so "ferritin in June", "which labs" or "TSH in 2025" got the latest value: 45% of key points, 1 of 5
  traps. With Health's records as typed nodes, d1 picking one of eight fixed Cypher functions and code filling it from
  the graph's own names, the same questions score 100% and 5 of 5, and 16 held-out questions 12/12 and 4/4; when nothing
  matches, the query returns nothing and the answer says so ([details](bench/results/health/health.md)).
- **Which way the money went is the hard part.** Searching the notes answered most money questions but said "You owe Jonah £60" when Jonah owes Maya, and couldn't join Halcyon's payment in one note to the invoice in another. In Finance's graph the direction is a property (`lent`, `received`) and the join is a link (`PAYS`, `REPAYS`): 60% → 100%. The held-out sets still found faults the main set hadn't (a debt read the wrong way round, one shared word matching the wrong record), so each fix was checked on a new set ([details](bench/results/finance/finance.md)).
- **A model shouldn't write a number down.** Asked for Maya's Wi-Fi name, LFM3 found the right note and answered "Hart‑Home‑5G" with non-breaking hyphens; her bike's frame number lost its last part. Personal's values are cut from the note by code, so they can't change: 68% → 100%. GLiNER2.5 found every value too, but also names as ID numbers, at 5 s a text ([details](bench/results/personal/personal.md)).
- **A decision model can choose one agent, not two.** Asked to route questions among descriptions of Nodel's eight agents, d1 chose right about as often as the word rules already in Ask (211 against 213 of 229), but on different questions, and its misses lost answers. For questions that need two agents it was no use: its choice is one probability shared among the agents. Every miss of today's chain was traced to a cause instead: agents answering requests ("Remind me… to take the Keppra refill" got the medicines list), a general question with an agent's words ("Is it rude to text after 10pm"), and two questions in one. A rule splits the two questions; d1 is asked only whether a question that names no one is about the user at all ([details](bench/results/agent/router.md)).
- **What a small model is given decides what it says.** Asked to rewrite the agents' replies for the question, LFM3 made 8 of 62 of them false ("he lent it", "her half", "2 tablets") while every number stayed right. Changing one thing at a time in its input traced each error to the input's form, not the prompt: facts that didn't say who did what, a date next to an amount, records that answered a different question, the notes' own wording. With labelled facts, only the records that answer, and what each amount was for, it went to 0 of 29 ([details](bench/results/agent/agent-replies.md)).
- **A question isn't a fact.** Every Ask turn used to be learned from, and a question's assumptions became facts: "How much was my Netflix subscription?" taught "user MEMBER_OF Netflix". Now only a turn that tells Nodel something is learned from; the 53 facts benchmark questions had left on the test phone were removed.
- **Heat sets the budget, not RAM.** Three language-sized models at full load took the phone's battery to 52 °C.
  Nodel keeps at most two busy at a time, starts the photo-reading and meal engines only when they are needed, and pauses
  learning while Live speaks: with memory learning in the background, speech was made 3–4 times slower than it plays.

## Benchmarks (reference device, synthetic data)

Measured on this build, with every model on the phone: a realme GT 7 Pro (Snapdragon 8 Elite), 6–9 December 2026. The summary of what improved, run by run, is [BENCHMARKS.md](BENCHMARKS.md).

**How they were run.** Each benchmark is a debug-build hook that drives the app's own code, as a tap or a spoken
request would (`--es spike <name>`, listed under [Setup](#setup)). They ran one at a time, at a battery temperature
under about 40 °C, and stopped at 45 °C. The extraction variants were first tried on a Mac against the phone's
llama.cpp build and model files, then confirmed in the app on the phone. Every run's raw output is committed next to
its report in [`bench/results`](bench/results) and [`bench/extraction`](bench/extraction/summary.md).

### Memory and Ask

| Benchmark | This build | Compared with |
|---|---|---|
| **Ask: Maya's 25 questions** (`memory`): 20 the notes answer, scored by key points; 5 they don't | **95%** of key points (98% the run before); all of them in 18/20; the right note cited in 10/20 (16/20 in run 16, before money and contact questions moved to Finance's and Personal's graphs, whose answers quote the note rather than cite it); "not in your notes" right in 5/5 (q05, "What is Priya's surname?", was answered with a made-up surname until a sentence naming someone its notes don't write was left out); median 3.3 s (9 December, on Relate 1.6.0; runs 13 onwards: 85–98%) | first complete run: 53% / 9/20 / 6/20 / 1/5, 14.4 s ([16 runs](bench/results/memory/maya-questions.md)) |
| **Notes questions** (`notes`, `notes-heldout2`, `notes-heldout3`): asked of the notes search, scored by key points | **94%** of key points (35 answerable; "not in your notes" right in 5/5) / **87%** (15) / held out, run once: **83%** (12; 3/3) | |
| … LFM3's replies from the notes that state something false (read against the notes) | **10 of 28** (sentences added on with "also" left out) | 19 of 28 in the same run without that ([notes-add-ons](bench/results/memory/notes-add-ons.md)) |
| **Learning facts, F1**: relate-memory's gold set (28 messages) / a held-out set written for this (28) | **0.90 / 0.89** (GLiNER2.5 + d1 + cue words; 0.86 / 0.80 without them) | LFM3 + d1: 0.79 / 0.80 · LFM3 alone: 0.22 · Qwen3.5-4B: 0.52 / not run |
| … precision / recall (gold) | 0.90 / 0.90 (0.82 / 0.90 without cue words) | LFM3 + d1: 0.76 / 0.83 · Qwen3.5-4B: 0.52 / 0.53 |
| … names found, entities F1 (gold / held-out) | **0.97 / 0.97** | LFM3 + d1: 0.89 / 0.87 |
| … ended facts recorded / false facts kept / preferences (gold) | 5/6 / 0 of 7 / 3/4 (held-out: 4/5 / 1 of 6 / 3/3) | LFM3 + d1: 4/6 / 1 of 7 / 3/4 · Qwen3.5-4B: 3/6 / 1 of 7 / 4/4 |
| … seconds per message (gold / held-out) | **2.0 / 1.5** | LFM3 + d1: 4.5 / 3.9 · Qwen3.5-4B: 12.7 |
| Learning Maya's 40 demo notes (53 parts) | 217–295 s | 596 s with LFM3 listing the names |
| Retrieval by meaning, Maya's 10 notes and 8 questions: top-1 / top-3 | 6/8 / 7/8 | |

### Agents, phone actions and Live

| Benchmark | This build | Compared with |
|---|---|---|
| **Router** (`router`): 39 messages with a known right agent, the model step alone | d1 **37/39**, about 0.1 s | LFM3 32/39, about 0.35 s |
| **Which agent answers** (`route-chain`): 244 labelled messages (229 for one agent, 15 for two) | **214/229**; both agents chosen for 12/15 | 213/229, 0/15 before the two-part rule |
| **Two-agent questions** (`two-agent`): both parts answered, one reply | **93%** of key points, all of them in 13/15, nothing false | the first agent alone: 0/15 |
| **B14 phone actions** (`b14`) as Nodel runs them, rules first: 54 requests / 18 held out / non-device messages sent to the device agent | **54/54** / 17–18/18 / 0/28 | Qwen3.5-4B: 54/54 (alone: 17 of the first 18) |
| B14's 54 requests, models only (no rules) | d1 + LFM3 **48–51/54** over three runs, never a wrong action (it asks instead) | LFM3 alone: 45–47/54 |
| Phone actions, models only, two sets of new requests written for this build: 37 / 20 | d1 + LFM3 **35–36/37** / **20/20** (first runs: 27/37, 17/20) | LFM3 alone: 30–31/37 / 14/20 |
| **Live mode** (`live`): 9 spoken clips, heard, answered and spoken back: 5 requests, 2 of filler words ("Yes. Yes. So."), a misheard command, thanks | 9/9 (run 5); 8/9 in runs 6–7, after Maya's new notes: the misheard fragment was answered from a note about Tom instead of "Sorry, I didn't catch that"; a phone action takes about 2.5 s a turn, including the spoken reply; filler gets no reply; first sound about 0.1 s after the answer | first run: 3/5 (a who-is question went to the general agent; a form waiting in Ask was called "Done."), 4.3–25.8 s a turn |
| **Routing memory** (`routes`): a message corrected once, then close rewordings and look-alikes | 6/6: both rewordings follow the correction; a look-alike that needs another route (0.84 similar) and unrelated messages don't | before: a correction fixed only that one turn |
| Live with the camera (`live-camera`): "What is this?", "Read this."… about a picture | 4/4 described or read, in 1.0–2.3 s | |

### Documents, voice and photos

| Benchmark | This build | Compared with |
|---|---|---|
| **B16 documents** (`b16`, 8): types / appointments / totals | **8/8** / **2/2** / **4/4** | the same with ML Kit reading them |
| … retrieval top-1 / top-3 / held-out top-1 | 11/12 / 12/12 / 6/6 | |
| … time until all 8 captures were sorted | 84 s with LFM3-Omni reading them | 25–36 s with ML Kit; 581 s before learning waited for sorting |
| **Health questions** (`health`, 25 on Maya's health documents: values, a value at a date, trends, out of range, which lab or pharmacy, medicines; 5 not recorded) / held out (`health-heldout`, 16, run once) | **100%** of key points in the reply, 5/5 "not recorded" / **12/12**, 4/4; median 0.5 s | the same questions answered by re-reading the documents: 45% (85% counting the card), 1/5 |
| **Finance questions** (`finance`, 25 on Maya's notes and documents: spending, bills, income and invoices, money owed both ways, regular payments, savings, a warranty; 5 not recorded) / two held-out sets (`finance-heldout`, `finance-heldout2`, 16 each, each run once) | **100%** of key points in the reply, 5/5 "not recorded" right, median 0.6 s / run once: **83%**, 2/4 and **96%**, 3/4; after the fixes they showed: 100%, 4/4 both | the same questions answered from the notes: 60%, 5/5, median 2.7 s |
| **Personal details** (`personal`, 25 on Maya's notes and documents: ID and reference numbers, passwords and codes, contact details, expiry dates, an address, blood group and allergy; 5 not recorded) / two held-out sets (`personal-heldout`, `personal-heldout2`, 16 each, each run once) | **100%** of key points, 5/5 "not recorded" right, median 0.3 s / run once: **92%**, 3/4 and **83%**, 3/4; after the fixes they showed: 100%, 4/4 both | the same questions answered from the notes: 68%, 4/5, median 1.7 s |
| **Plans questions** (`plans`, 28 on Maya's notes: when, what's on a day, who promised what, to-dos; 5 not in the notes) / held out (`plans-heldout`, 16, run once) | **89%** of key points (23 answerable) / 71% | the same answered from the notes: 67% / 71% |
| **Actions questions** (`actions`, 24 on Maya's synthetic action history; 4 not in it) / held out (`actions-heldout`, 14, run once) | **100%** of key points (20 answerable), 4/4 "not in the history", 0.24 s / 83%, 2/2 | Ask from the notes: 2%, 3/4 / 21%, 0/2 |
| **Maya's 16 documents** (`maya-docs`): types / lab results / medicines / questions | **16/16** / 50/50 results from 4 reports, each high, low or in range as printed / 3/3 / **8/8** | first run: 6/8 questions |
| **Reading documents** (B16's 8, first pages): words wrong / amounts, dates, times and codes kept | LFM3-Omni **0%** / **50/50**, about 5 s a page | ML Kit: 11%, mostly prices out of order / 50/50 |
| **Voice** (`voice`, 9 clips: 5 sentences by macOS voices, a recorded 14 s note, a 43 s note, 2 of room noise): real mistakes / time for a 5 s clip | LFM3-Omni **4%** of words / 0.8–0.9 s; the 43 s note in 5.3 s; no words from the noise | 6% when it was told to write the words down |
| **Spoken requests written down, not carried out** (`voice-verbatim`, 38 / 31 held out: requests, questions, commands, notes, short phrases; 8 / 6 recordings of noise) | **38/38** / **31/31**; noise left empty 8/8 / 5/6; 0.3% / 0% of words wrong | before: 29/38 / 25/31 (a haiku, "Lima", a sick-day email signed "Nodel") |
| **Photo sorting** (`photo-sort`, 24: 7 meals, 9 documents, 8 other) | d1 at 384 px **24/24**, 0.7–1.0 s | ML Kit's labels: 22/24 on meal or not; d1 at 768 px: 24/24 in 3.8 s |
| **Meal photos** (`vision`, 7 stock photos and 2 pictures that aren't food): dishes named / non-food taken for food / per photo | LFM3-VL **7/7** / 1 of 2 (a blank wall) / about 13 s | LFM3-Omni: 7/7, but 2 of 2, and calories far off |
| Engines: LFM3 load / writing speed; d1 choice; one embedding; GLiNER2.5 | 2.0 s / 24.5 tokens a second; about 0.1 s; 23 ms; 1.1 s to load, about 0.4 s a sentence | Qwen3.5-4B: about 5 s / 14 tokens a second |

**Read these honestly:**
- The data is synthetic and small, and most fixes were made while looking at the same sets. They are general mechanisms (a rule, a grammar, a description, a prompt), not per-case answers, but treat the numbers as optimistic.
- Maya's 25 questions were run more than twenty times, each change made after reading the misses, and one question's key points were changed (q17: either date, since her clinic letter gives a later appointment than her note). Runs differ by about one question (5 points). The questions were written before her documents, so one expects a note's appointment where her clinic letter now gives a later one. The one "not in your notes" miss left is arguable: "Dr Okafor's first name is A." (the letter says "Dr A Okafor").
- The memory held-out set was written before any run on it; one rule ("a specific fact wins over a vague one") then came from its errors, so 0.80 is after that change (its first run scored 0.74). With GLiNER2.5, d1's preference question was reworded on the gold set's messages, so the held-out set's 3/3 is the fair check. The held-out set's remaining misses are mostly name forms ("Dr Patel" for "Dr. Patel"; 0.87 when those count).
- For phone actions, neither new set is untouched any more. The first (37 requests) was written before any change; its misses were used to reword the action descriptions and change how fields are filled. The second (20) was written after that, before its first run, which scored 17/20 with d1 + LFM3; its three misses were closed choices ("all the way up", silent, do not disturb off), one reason d1 now makes those choices. Over the same changes, B14's own 54 requests went from 46/54 (4 wrong actions) to 48–49/54 (none).
- Known misses: d1 reads only the new message, so "My friend Ingrid works there" loses its fact when "there" was in an earlier message; a role word can become a thing of its own ("Dr Patel OWNS GP"); the router sends "what was the name of that ramen place" to general questions, and its rules send "how long do I boil an egg" to memory; Daniel's card doesn't say he is Priya's friend.
- The models can answer differently between runs; the router and Live results are single runs.
- Photos, documents and voice are a best case: the photos are clean and well lit, the documents are rendered images rather than camera shots of paper, and the speech is mostly synthetic. Voice misses are names it hasn't heard and spoken digits ("ends in two three nine" became "ends in 039").
- B16's appointments were 0/2 on 6 Dec because its documents carried fixed dates that had passed, and Nodel keeps only future appointments; the dates are now set from the day of the run. Its one retrieval miss: "the receipt for the groceries" finds Waitrose second, because LFM3's caption doesn't say what was bought. Its held-out requests were already seen in November. Details in [`bench/results/documents`](bench/results/documents/b16.md).
- Meal photos: an earlier prompt that called every photo a meal named 6 of 7 dishes in about 11 s, but found meals in both non-food pictures; the details are in [`bench/results/vision`](bench/results/vision/meals.md).

**Earlier measurements** (November 2026, with Google's on-device and cloud models, on pipelines since replaced; kept as a record in `bench/results`): retrieval Recall@5 95% (hybrid) vs 90% (keyword) vs 80% (vectors); answers 72% key-point coverage, 90% valid citations, 5 of 5 refusals; receipts 15/15 fields; memory facts F1 0.37 (on the phone) and 0.90 (cloud, names hidden).

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the health log, the ledger, and every model. Backups are disabled. *Delete everything* wipes it all (the models are kept).
- **Nothing you write leaves the phone.** Every model runs on it. The network is used only to download the models from Liquid AI's public Hugging Face repositories (and GLiNER2.5 from Fastino's, at a pinned revision) and, if you turn on maps for your places, OpenStreetMap's region list and the regions your places are in (from Geofabrik): plain file downloads, with nothing about you in them. A region is found on the phone, so the request names a county, never a place.
- **Checkable:** the [privacy ledger](#the-privacy-ledger) would list any request sent off the phone, word for word; in this build it stays at zero.
- **The phone is the boundary.** Anyone who can open your unlocked phone can open Nodel; the data is as safe as the phone.
- **Models can be wrong.** Every fact carries the quote it came from, and every answer its citations, so you can check. A small model can cite the wrong note or miss a fact a sentence implies.
- **Answers LFM3 writes from the notes are the weakest part.** When d1 isn't sure that one sentence of your notes answers (then it quotes it), LFM3-1.7B rewords the notes, and on Maya's notes about a third of those answers still say something false, nearly always who did what ("Rang Daniel told you he'd say yes after all"). Leaving out its added-on sentences halved that; giving it who-did-what lines, quoting more often and having d1 check each sentence were measured and didn't help ([notes-add-ons](bench/results/memory/notes-add-ons.md), [who-did-what-lines](bench/results/memory/who-did-what-lines.md), [quote-more](bench/results/memory/quote-more.md)). The agents' answers (health, money, personal details, plans, actions) are built from typed records and don't have this problem.
- **No medical claims.** Nodel records what you wrote and reads what your documents print; it does not interpret health information. Meal estimates can be 20–40% off, which is why each shows a range.

## Setup

Requirements:
- an Android phone with a **Snapdragon NPU** (tested on a Snapdragon 8 Elite; elsewhere the models fall back to the CPU, much more slowly), Android 12+ (minSdk 31), and about 6 GB free for the models (9 GB with the optional meal-photo model and GLiNER2.5);
- JDK 21;
- the Android SDK (compileSdk 37.2). Android Studio is optional.

```bash
git clone https://github.com/pramodthe/nodel.git && cd nodel
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # your SDK path
scripts/fetch-llama-android.sh                                 # llama.cpp's Snapdragon build (37 MB) into jniLibs, once
scripts/build-gliner-android.sh                                # optional: the GLiNER bridge (Rust; needs rustup, cargo-ndk, an NDK)
./gradlew :app:installDebug
```

Nodel's memory library, relate-memory, comes as a pinned package from its own repository's Maven folder, and the graph database under it, Relate, as Relate's own Android package from Maven Central (`ai.relatedb:relate-android`), so the build above needs nothing else. To build against a local checkout of the library instead:

```bash
git clone https://github.com/pramodthe/relate-memory ../relate-memory
echo "relateMemory.dir=../relate-memory/kotlin" >> local.properties
```

**Release build:** `./gradlew :app:assembleRelease` gives `app/build/outputs/apk/release/app-release.apk`. It is signed with your own key when a `keystore.properties` file sits at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed), otherwise with the debug key, which is fine for installing and judging but not for a store. Release builds ignore the `adb` test hooks (adding notes, loading the demo, benchmarks) unless they come from Nodel's own screens.

1. **First run:** no account, nothing to configure.
   - Open Nodel. Onboarding downloads **LFM3-1.7B, d1-2B (with its image part) and LFM3-Omni-2B** together (5.5 GB, once; Wi-Fi recommended) and **LFM2.5-Embedding** (380 MB), and offers **LFM3-VL-2B** for meal photos (2 GB, optional). All come from Liquid AI's public Hugging Face repositories and resume if interrupted. Each can also be downloaded later in You → The AI on this phone.
   - Recommended: in You → The AI on this phone, download **GLiNER2.5 base** (780 MB, optional, needs the native library from `scripts/build-gliner-android.sh`). Memory then learns notes in under half the time, with cleaner names.
   - Optionally, tap **Try it with Maya's notes** on the welcome screen (or You → The AI on this phone → **Load Maya's demo memory**).
   - For documents and health records, add Maya's synthetic documents from [`testdata/maya/documents`](testdata/maya/documents) (a clinic letter, lab reports, prescriptions, receipts) in **Documents → Add document**.
   - Learning your notes takes a few seconds a note. It runs while Nodel is open and carries on in the background with a notification. On ColorOS (realme, OPPO, OnePlus), turn on **Settings → Battery → App battery management → Nodel → Allow background activity**, or learning pauses whenever Nodel is closed.
2. **Tests:** `./gradlew :app:testDebugUnitTest` runs 427 JVM tests:
   - memory: fact learning with GLiNER2.5, LFM3 and d1 (GLiNER's spans, the candidates, the keep rules, family roles), "Who is" cards (which facts come first, the sentence from the notes), the graph's links for a question, name spotting, health-note rules, the graph browser's model and read-only check;
   - Ask: answers from the notes (a stray NOT_FOUND, quoted sources, "why" needs a reason, a named month), and amounts and times answered from a document's fields;
   - health: calorie targets and the safe floor, the meal-estimate checks, health message rules and routing;
   - finance: amounts and the sentences around them (also said in words: "fifty pounds"), due dates ("within 30 days", "on payday, the 28th", a bill's due date line), invoice numbers, a question's names and topic, and which way a debt runs; chat turns learned from only when they tell something;
   - agents' replies: every value of a reply one of the facts' (whole values: "2" isn't "2026"), refusals kept, notes said to the user as "you"; what a Finance amount was for, from the words around it;
   - plans: days read against a note's own date ("Saturday 14th at 11", "the thirteenth of december", "by the thirtieth", "this week" on a Sunday), what a promise is and to whom ("I promised I'd send it" → "send the Leeds deck", "told tom"), and a voice note's "sixtieth" as "60th";
   - routing: a message that asks two things split into its two questions (he/she given the person the first part names), and a question told from a request or a statement;
   - personal details: values and their labels from notes and documents (numbers, codes, spoken digits, phone numbers and whose, expiry dates, a blood group, allergies), and what a question asks (kind, whose, topic; a request isn't a question);
   - document reading (types, totals, appointments, dates) and typed retrieval;
   - device rules, the device validator, the action descriptions and router rules;
   - the models' typed answers (the grammar built from each answer class) and photo sorting.
3. **Launch shortcuts** (useful for demos and benchmarks):

   | Command | Does |
   |---|---|
   | `adb shell am start -n app.nodel/.MainActivity --es ask "'Who is Priya?'"` | Opens the assistant and asks |
   | `adb shell am start -n app.nodel/.MainActivity --es screen ledger` | Opens a screen (`ask`, `notes`, `memory`, `settings`, `ledger`, `actions`…) |
   | `adb shell am start -n app.nodel/.MainActivity --es spike memory` | Debug builds: loads Maya's notes, learns them and asks her 25 questions through Ask |
   | `adb shell am start -n app.nodel/.MainActivity --es spike b14` | Debug builds: phone actions; also `router`, `b16` and `maya-docs` (documents), `voice`, `live`, `live-camera`, `photo-sort`, `vision` (meal photos); the agents: `health`, `finance`, `personal`, `plans` (each with `-heldout` sets), `route-chain`, `two-agent`, `notes` |
   | `adb shell am start -n app.nodel/.MainActivity --es memory_gold phone` | Debug builds: relate-memory's fact-learning gold set (`gold.json` in the app's external files folder) on the phone's models |
   | `adb shell am start -n app.nodel/.MainActivity --es spike hello` | Loads LFM3 and asks it for one word |

   Results go to logcat under the tag `Nodel`. Run them one at a time with the phone cool: the long ones (`memory`, `b14`) keep the NPU busy for minutes.

   Or use You → The AI on this phone → *Model lab*.

The build is arm64-v8a only (llama.cpp's NPU build and Relate are built for it). The debug APK is about 130 MB; the models are downloaded, never in the APK.

## Project layout

```
app/src/main/java/app/nodel/         packaged by feature; core/ knows no feature (CoreImportsTest checks it)
  AppGraph.kt            wiring: database, queue, models, memory
  MainActivity.kt        navigation, launch shortcuts
  core/ai/               AiClient (the one door to the models): LocalLlm (LFM3), Decider (d1, and its image part), Embedder
                         (LFM2.5-Embedding), MediaModel: LocalOmni (LFM3-Omni), LocalVlm (LFM3-VL); Gliner (GLiNER2.5 through
                         JNI); Schema (typed answers as a grammar), ModelInstaller (downloads), fillPrompt
  core/ai/engine/        llama.cpp's server in an app process per model: Engine, EngineService (+ cpp/server_bridge.cpp)
  core/data/             the Room database: notes, to-dos, audit log, ledger, health log
  core/privacy/          NameSpotter (names in text), HealthWords
  core/time/             DateResolver, WorldClock
  core/ui/               Theme (tokens), Pages, Components, Highlight
  agent/                 Router (+ RouterModel: rules, then d1; RouteMemory: corrected routes), Reminders, Parts (a message that asks two things), AgentReplyModel (the agents' replies)
  agent/tasks/           the Nodel-action agent: notes and to-dos (allowlist, dates, audit, undo)
  agent/general/         GeneralAgent: the clock and LFM3
  agent/device/          phone actions: DeviceTools (registry, tiers), DeviceRules, DeviceModel (d1's descriptions, LFM3's
                         fields), DeviceValidator, DeviceExecutor, DeviceAgent
  agent/loop/            check-ins: the always-on loop and its rule-based follow-ups
  memory/                relate-memory: the one memory file, LfmExtraction (GLiNER2.5 or LFM3, then d1), FactCues (a word near the fact), YourName, WhoIs and
                         WhoIsModel (people cards), NodelChatModel, MemoryAgent, KnownNames, Cypher queries, export
  memory/sources/        the context graph's sources: Connector, SourceSync (save, forget, learn a part at a time),
                         notes and documents, calendar and starred contacts (Settings switches), the learning job
  chat/                  the assistant: ChatViewModel (each message to the right agent), AskScreen (layout only),
                         the turn cards, the saved conversation
  retrieval/             hybrid ranker over note pieces, AskEngine (answers from the notes, with citations), answer
                         verifier, DocFinder (typed document retrieval), DocFacts (amounts and times from a document)
  pipeline/              ProcessingQueue (durable), foreground drainer, OCR and embedding workers, Chunker, DocReader
  capture/               the widget, the tile, the share target, voice, the capture sheet, photo sorting
  notes/                 the notes list, a note's page, documents, photos
  finance/               Finance's part of the graph: MoneyText (amounts and what for), FinanceGraph, FinanceAsk
  personal/              Personal's part of the graph: PersonalText (values by rule), PersonalGraph, PersonalAsk
  plans/                 Plans' part of the graph: PlanText (days against the note's date), PlanWords, PlansGraph, PlansAsk
  actions/               Actions' part of the graph: ActionsGraph (from the Activity log), ActionsAsk
  live/                  Voice mode: LiveSession (listening), LiveReplies (spoken lines), VoiceScreen, MascotStage
  health/                Health (meals, weight, answers), HealthMath (targets, energy), FoodCheck (estimate checks),
                         HealthRules, HealthContext (the log for the phone's model), lab-report and prescription parsers;
                         ui/ (the Health screen, the meal card, the health answer card)
  graph/                 the Memory screen: MemoryViewer (relate-memory's graph viewer) + AgentLayer (the agents' records in it) + GraphSkin (Nodel's look for it),
                         MemoryScreens (Cypher), GraphExplorer (Neo4j-style explorer)
  genui/                 A2UI: compile, the catalog and surface host (NodelA2ui), health / lab / medicine surfaces, the brief
  home/                  Home, the bottom bar, the mascot
  settings/              You and onboarding: settings, the models and their downloads, privacy, the activity log
  demo/                  Maya's demo memory
  launcher/              Nodel Home (the optional launcher)
Each feature keeps its prompts, answer schema and model calls in one *Model.kt next to its code.
app/src/debug/           adb test hooks (DebugHooks), memory checks, the catalogue tour, the benchmarks and model lab
native/nodel-gliner/     the GLiNER2.5 bridge: Rust, gliner-rs on candle, built into libnodel_gliner.so
scripts/                 fetch-llama-android.sh (llama.cpp's Snapdragon build, not in git), build-gliner-android.sh
docs/                    how a note becomes memory, what memory may store, your memory on a laptop
bench/                   results/ (each benchmark's report and every run's raw output); extraction/ (the memory sets,
                         the variants tried, scoring)
testdata/maya/           the synthetic golden set
```

## Status

| Area | State |
|---|---|
| **Models (this build)** | Five Liquid AI models on the NPU through llama.cpp, inside the app: LFM3-1.7B, d1-2B, LFM2.5-Embedding-350M, LFM3-Omni-2B and (optional) LFM3-VL-2B; plus (optional) GLiNER2.5 base on the CPU. No cloud tier and no Google model. Measured on the reference phone on 6–9 Dec (see [Benchmarks](#benchmarks-reference-device-synthetic-data)) |
| Ask over your notes, people cards | Working on the reference device: 95% of the key points on Maya's 25 questions (85–95% over the last six runs), with citations; a "Who is" card opens with a sentence from the notes |
| Voice mode (talking, the mascot, the camera) | Working on the reference device: LFM3-Omni hears, reads what the camera sees, and speaks; the mascot reacts to touch and moves its mouth with its voice |
| Capture, durable pipeline, memory learning (GLiNER2.5 or LFM3, then d1, with cue words), memory graph, suggestions from documents | Working on the reference device |
| Assistant with cited answers, cards, reminders, privacy ledger | Working on the reference device |
| Router (rules, then d1) + device agent (40 phone tools, several steps per message, three tiers, undo) + general agent + voice input | Working on the reference device |
| Health: profile and goals, meals from a photo (LFM3-VL) or words (LFM3), Health Connect + step counter, weight, health agent, lab reports, prescriptions | Working on the reference device |
| Finance: spending, bills, income and invoices, money owed both ways, regular payments, savings, warranties, from the notes and documents into Finance's part of the graph | Working on the reference device, in Ask (no screen of its own yet); pounds only |
| Personal details: ID numbers, passwords and codes, contact details, addresses, expiry dates, blood group and allergies, copied into Personal's part of the graph | Working on the reference device, in Ask and Live (shown, not read aloud); UK phone numbers; a detail must be written with its label |
| Plans and promises: plans with their day and time, who promised what to whom, deadlines, from the notes and documents into Plans' part of the graph | Working on the reference device, in Ask (no screen of its own yet) |
| Actions: what you asked Nodel to do on the phone, from the Activity log into Actions' part of the graph | Working on the reference device, in Ask; the demo history is synthetic |
| UI: Home, Notes, note page, assistant, Cypher graph browser, You, onboarding with model downloads | Working on the reference device |
| Context graph | Built on [relate-memory](https://github.com/pramodthe/relate-memory) 0.3.1 sources: every note and document is a source, learned a part at a time; editing a note updates what memory knows, deleting it forgets only its facts. Calendar and starred contacts behind Settings switches. Health, Finance, Personal and Plans keep typed records under their own ontologies, enforced by Relate 1.6.0 |
| Export my memory | Working on the reference device: one fresh `.rl` file through the share sheet, made of the blocks you choose (Personal details off by default); "memories only" about 15 s, "everything" about 20 minutes (190 MB of vectors); opened with `relate` 1.6.0 or newer and served read-only over MCP on a Mac |
| Check-ins (always-on loop) | Working on the reference device, rules only: appointment and repeat-prescription follow-ups, follow-up questions about your own promises and deadlines (Done / Not yet / Drop it), answered in Ask ("Did I keep my promises?", [kept](bench/results/followups/kept.md)), quiet hours and a daily budget; 30 days of Maya replayed with a fake clock (B15.7, and the follow-ups' own replay) |
| Removed when Nodel moved to the phone only (December 2026) | The optional cloud tier (Fireworks with the user's key, Google ADK agents, name sealing and leak checks), Think ahead and Connect the dots (cloud agents that asked questions about new notes), the evening look-ahead and web search, Google's function-calling model; ML Kit's text recognition and image labels and Android's speech recognizer (replaced by LFM3-Omni and d1) |
| Not done | Tests on real camera shots of paper and real speech in noise (the benchmarks use clean pictures and mostly synthetic voices); web search and live data; plans that mix agents ("plan dinner and remind me to buy flowers"); connectors to outside tools (MCP); smart-home lights; check-ins that use a model; adding or re-typing an edge by hand |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Models: Liquid AI's LFM3-1.7B, d1-2B, LFM2.5-Embedding-350M, LFM3-Omni-2B and LFM3-VL-2B (GGUF, LFM Open License v1.0), and Fastino's GLiNER2.5 base (Apache 2.0), downloaded at runtime from Hugging Face, never bundled.
- Libraries:
  - [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT), release b13024's Snapdragon Android build, which runs the models on the NPU; fetched by `scripts/fetch-llama-android.sh`, not in git;
  - [gliner-rs](https://github.com/apiplant/gliner-rs) (Apache 2.0, on Hugging Face's candle), which runs GLiNER2.5; built into `libnodel_gliner.so` by `scripts/build-gliner-android.sh`, not in git. The model, [GLiNER2.5 base](https://huggingface.co/fastino/gliner2.5-base-v1) by Fastino (Apache 2.0), is downloaded at runtime, never bundled;
  - [relate-memory](https://github.com/pramodthe/relate-memory) (the author's own agent-memory library) on [Relate](https://github.com/relatedb/relate) 1.6.0 (Apache 2.0), an embedded graph database, from its official Android package `ai.relatedb:relate-android`: Neo4j built it from the recipe and loader change the author gave in [relatedb/relate#957](https://github.com/relatedb/relate/issues/957), and it replaced the author's own build of Relate 1.4.0 in December 2026;
  - Jetpack A2UI (`androidx.a2ui`), Jetpack Compose / Material 3, Room, WorkManager;
  - kotlinx.serialization.
- Font: Inter (SIL Open Font License 1.1), bundled in `app/src/main/res/font`.
- The mascot is a small robot astronaut, modelled in Blender with a build script and rendered from one fixed camera (version XI). The app has its head (`mascot_avatar.png`), one still (`mascot.png`, also the picture at the top of this README) and two of its animations, idle and thinking (`mascot_anim_*.webp`), in `app/src/main/res/drawable-nodpi/`. The app icon (`app/src/main/res/drawable/ic_launcher_*.xml`) is its head on a sky-blue-to-pink background, with a one-colour helmet outline for themed icons. The 3D model, its script and the full set of renders are kept out of the repository. Until December 2026 the mascot was a teal plush character made with an AI image generator, and the icon a teal lowercase n.
- Design references: the graph explorer follows the Neo4j Browser and FalkorDB Browser conventions (start from a node, expand neighbours, the ring of node actions, captioned nodes, labelled relationships, label overview with counts); the catalog started from the A2UI / Lynx GenUI catalogs.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`. The meal photos used to test the vision model are public-domain or freely licensed pictures from Wikimedia Commons and are not in the repository.

## License

Apache License 2.0 — see [LICENSE](LICENSE). The models are downloaded at runtime and are under Liquid AI's LFM Open License v1.0; GLiNER2.5 base is under Apache 2.0.
