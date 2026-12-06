<img src="app/src/main/res/drawable-nodpi/mascot.png" width="120" alt="Nodel, a teal plush mascot with a white belly">

# Nodel — Remembers for you. Tells no one.

*A node for your noodle.* Nodel was called Brain2 until December 2026; you'll still see that name in the code (the package `app.brain2`, classes such as `Brain2Database`).

**Nodel is a private second brain for Android: it decides with you, and shows why.** Speak, type, share or photograph anything, with no titles, folders or tags. **Qwen3.5-4B, running on the phone's NPU**, organises it into a **memory graph** stored only on the device ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file you can query in Cypher). That graph holds:

- who and what is in your notes: people, places, organisations and things, and the facts between them, like "Rosa is Daniel's sister";
- what is true now, and what it replaced;
- your preferences.

Every fact is backed by an exact quote from your own note.

Every note and document is a **source** of that graph: edit a note and memory follows, delete it and memory forgets only what it taught. Ask, and Nodel answers from the graph on the phone, with citations ([how it works](#architecture), [the models](#the-models-what-runs-where-and-why)).

**On the phone by default; the cloud only if you ask for it:**

- **The phone does everything out of the box.** Qwen3.5-4B (Qualcomm GenieX, on the Snapdragon NPU) reads your notes, learns the facts and names in them, routes each message and answers. Phone actions are understood and run on the phone too, so "turn on the flashlight" works at once, with no network. Without a cloud key, nothing leaves the phone.
- **The cloud is optional, with your own key.** Add a [Fireworks AI](https://fireworks.ai) key in *You* and a bigger model can organise notes, answer from memory (a **Google ADK agent**) and *Think ahead*, but only after every name in the text was replaced by a token.
- **The phone makes the cloud safe.** Nodel can hide your names from the cloud only because the model on the phone found them first. Every cloud request that carries your text goes through one function, `CloudPayload.seal()`, which swaps names for tokens and blocks the request if anything leaks. Each one is listed, word for word, in a ledger you can read.
- **We don't trust the model.** A model proposes; code keeps a fact only if its quote is found in your exact words.
- **Your memory is one file you own.** **You → Export my memory** hands it to the share sheet as one Relate `.rl` file; on a laptop, the `relate` tool queries it in Cypher, and Relate's read-only MCP server lets an assistant such as Claude Desktop answer from it without being able to change it ([how](docs/memory-on-laptop.md)).

**Keep things, then ask.** Home opens on what Nodel is for; adding and asking happen in **Ask** (the mascot button), where you type, speak or snap, and Nodel works out what you meant. Tell it something ("Mum's birthday is 3 March") and it keeps it. Ask ("When is Mum's birthday?") and it answers. Tell the phone to do something and it does it. A photo is sorted on the phone first (ML Kit reads its text and labels): a meal goes to the health log, while a receipt or a letter is read on the phone and never leaves it. Ask is also on the launcher, in Quick Settings, and behind the phone's assist gesture.

Nodel then brings things back to you. **Nodel suggests** what's due, what a letter says is coming and the meal you haven't logged, each with one tap: *Remind me*, *Add to calendar*, *Log lunch*. Ask anything and get a cited answer. When you want something done (a reminder, a to-do), Nodel shows exactly what it will do and waits for you to confirm.

Turn on **Check-ins** and Nodel also wakes by itself, the way an always-on agent does: it sleeps, wakes for a short run when a timer is due, a note arrives or you answer it, and then sends one nudge, nothing, or a question. The evening before an appointment in a letter, or a week before a repeat prescription is due, a notification asks *Add to calendar?* or *Remind me?*. Its button opens the usual preview, so nothing happens until you confirm. It starts at one nudge a day and only sends more if you act on them, never between 22:00 and 08:00, and drops a nudge if you already did the thing. In the background it uses rules only, so nothing leaves the phone. *You → What check-ins did* lists what's coming up and every time it woke.

With a cloud key saved, turn on **Think ahead** as well, and Nodel thinks about each new thing you add, on its own: a reminder, an appointment in a letter, or a note about something coming up. A small agent on the cloud model looks at it **with your memory at hand**: what the context graph knows about it is put in first, and the agent searches memory itself for what this kind of thing depends on (for a trip: your passport; for a test: what you were told). It decides whether there is one thing you'll probably need to do or know before it that nobody wrote down, and usually decides there's nothing. Examples from the reference phone (with the earlier cloud model, Gemini; not yet re-run on Fireworks):
- **Maya's clinic letter:** *"Did the clinic say whether you need to fast before the blood test?"*
- **A flight reminder, with a passport note somewhere else in memory:** *"Your passport expires on 20 January 2027. Have you checked if it meets Portugal's validity requirements for your trip?"* Without memory it only asked about online check-in.
- **Maya's letter, read against the calendar:** *"The letter says Thursday 4 December, but 4 December is Friday. Have you checked with the clinic which day it is?"*

You can also **ask for it in the chat**. *"Is there anything I should sort out before my flight to Lisbon?"* finds the reminder and runs the same agent with your memory: *"Have you checked if your passport is valid long enough for the trip? Your note says your passport expires on 20 January 2027, which is less than six weeks after your flight."*

(An evening look-ahead that checked tomorrow's plans against the news with Google Search is switched off in this build: the Fireworks tier has no search tool. See [Status](#status).)

The principle: **noticing is the AI's to do on its own; acting needs your tap.** The question comes as a check-in, so it follows the same quiet hours and daily budget, and it is dropped if the reminder is done first. Each request is in *What left this phone*.

**Connect the dots.** A second brain doesn't need to watch your whole life. It needs to remember the small things you tell it, connect them, and ask when something is missing. Each time you write or save a note, the same agent searches memory for earlier pieces that connect with it. Usually it says nothing. When two or more pieces from different days add up to something you haven't said, it asks one gentle question. On the reference phone (with the earlier cloud model), three notes on three days gave:

> *"Since you're unhappy with your job, are you thinking of turning your freelance work into a startup or starting something new?"*
> • Monday 23 November: you said you really want to start your own business
> • Wednesday 25 November: you saved an article about how startups are being built
> • Friday 27 November: you said you're unhappy with your current job

It is a guess, so it asks, with **Yes** and **No** on the notification. Your answer is kept as a note, so memory learns it: asked afterwards *"What am I planning to do about my work?"*, Nodel answered from it. A new piece that sharpens a question still waiting replaces it; one you already answered isn't asked again. It never guesses about health, sexuality, religion, politics or other people's private lives, looks at no more than 12 notes a day, and runs only with Think ahead on.

Nodel also **controls the phone** when you talk to it: "turn on the flashlight", "set an alarm for 6:30", "what's on my calendar tomorrow?", "text Daniel I'm running late". A router on the phone sends each message to the right agent: device, memory, notes and to-dos, **health**, or general questions.

It also keeps a **private health log**: describe a meal (or, with a cloud key, snap it) and Nodel estimates its calories and nutrition; steps and active calories come from Health Connect; your profile, goals and history stay on the phone.

Without a cloud key, nothing leaves the phone. With one, names still never leave: the cloud only ever sees text with every name replaced by a token, or no content at all. Notes about health are never sent (unless you turn on *Think ahead*, which sends each new item, health ones included, with every name hidden), and organising stays on the phone unless you switch on **You → Organise notes with the cloud model**. The one deliberate exception is a **meal photo**, which, with a key, you send to the cloud model to estimate its calories (only the photo; it's listed in the privacy ledger).

Built for **the Relate by Neo4j Hackathon 2026** (Android). Apache-2.0.


**See it:**
- **APK:** [Releases](https://github.com/pramodthe/nodel/releases/latest) (arm64, Android 12+, needs a Snapdragon phone with an NPU; see [Setup](#setup)).


---

## Contents

- [Why](#why)
- [A tour of the app](#a-tour-of-the-app)
- [Talking to Nodel: five agents, one assistant](#talking-to-nodel-five-agents-one-assistant)
- [Health: meals, movement and goals](#health-meals-movement-and-goals)
- [Cards: the component catalog](#cards-the-component-catalog)
- [Architecture](#architecture): the big picture, one question end to end, the context graph, the ADK agent, the privacy layer
- [The models: what runs where, and why](#the-models-what-runs-where-and-why)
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
> **Nodel remembers for her — and tells no one.**

Second-brain templates make you the librarian: you file, tag and link every page yourself, and the knowledge just sits there. **Nodel is the librarian, and the assistant.**

| Second brain | What Nodel does | How |
|---|---|---|
| **Capture** | Anything, in seconds, with no organising | Text, voice (on-device speech-to-text), share sheet (text, images, PDFs), photos and documents (on-device OCR, then Qwen reads the text) |
| **Organise** | Turns notes into a memory graph automatically | Long-term memory ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file): entities, facts between them and your preferences. A model proposes them; the library keeps a fact only if its quote is found in the note. Queryable in Cypher |
| **Distil** | Knows what's true now and what changed | A changed or corrected fact ends the old one and keeps it as history; Nodel suggests what a document says is coming |
| **Express** | Answers and acts | Cited answers; health, lab-report and medicine cards (A2UI); reminders and calendar events you confirm; everything audited and undoable |

## A tour of the app

Nodel has four tabs in a floating bottom bar (**Home · Notes · Health · You**) and a round **mascot button** labelled *Ask* beside it that opens the assistant from anywhere. The mascot is Nodel's face throughout: on Home, in the assistant, and next to every answer.

### Home

- **Greeting and date.**
- **Nodel remembers for you**: the mascot and one line on what Nodel does. There's no text box on Home, so it's never mistaken for a chat; typing and asking live in one place, **Ask** (the mascot button).
  - In Ask, type or say anything. Nodel talks with you and learns what you tell it, answers questions and does phone actions, in one conversation.
  - Add a photo there, and Nodel sorts it on the phone (ML Kit reads its text and labels). A meal goes to the health agent; anything else is kept as a note and read on the phone.
- **Nodel suggests**: up to three things, each with one tap.
  - An appointment found in a letter or ticket in the next 7 days → *Add to calendar*.
  - The meal you haven't logged at this time of day, if you log meals → *Log lunch*.
  - Each tap opens a card in the conversation with exactly what will happen, for *Confirm*. *Done* and *Later* hide an item. The suggestions come from deterministic rules over your documents and the health log, not from a model.
- **Bento tiles**, each opening its page:
  - **Today**: what's due today and the next appointment.
  - **Health**: three rings for eaten, steps and moving.
  - **To-dos** (tick them off in place), **Notes**, **Documents**, **Memory** (the graph browser) and **Privacy** (what left this phone).
- **Recent notes**.

### The assistant


- Opens on a pastel hero with the animated mascot: "What should we remember today?", plus suggestion chips built from your own memory (people, to-dos, money, plans).
- **You** type, tap the mic and speak (on-device speech recognition, nothing leaves the phone), or add a photo. Your messages appear in black bubbles on the right.
- **Each message goes to the right agent** (see [below](#talking-to-nodel-five-agents-one-assistant)): phone actions, notes and to-dos, questions about your life, your health, or general questions.
- **Nodel** answers on the left in white cards:
  1. a **cited reply**, where every `[n]` opens the exact note; a health, lab-report or medicine question also gets a card (see the [catalog](#cards-the-component-catalog));
  2. **Looked at**: the notes it used. A meta line says where the answer was made ("Answered on this phone").
- Requests to act ("Remind me to call Daniel tomorrow at 6") get a card that says exactly what will happen. Nothing happens until you confirm; reminders are audited and can be undone, and calendar events open in your calendar app for you to save.
- One conversation that keeps going, saved on this phone (`conversation.json` in Nodel's private files; Android backup is off). Close Nodel and it is all there when you reopen Ask; scroll up for the past. **⋯ → Clear conversation** removes it, and *Delete everything* does too. Old answers come back with their citations, documents and screens; a reminder or phone command you never confirmed comes back as a one-line record, not live buttons. The model still reads only the last two exchanges, plus your notes.

<br clear="right">

### Talking to Nodel: five agents, one assistant


Every message first goes to a **router** on the phone. Rules decide most messages instantly; Qwen decides only the ones the rules can't place. A message that **tells** Nodel something instead of asking (*"My name is Pramod, I'm an engineer"*, *"Mum's birthday is 3 March"*, *"Remember that the spare key is under the blue pot"*) is a conversation, not a note. Nodel replies like a person would, and memory learns it as a source of its own: learned like a note (on the phone if it's about health), but not in your notes. Under the reply, **Added to your memory** lists what memory learned, read back from its graph: *"You are called Pramod"*, *"You work as an engineer"*, *"You want to work at Google"*. Only an explicit request writes a note (*"Add a note to call my parents"*, *"Note: gate code 4590"*). *Undo* deletes that note and everything learned only from it; *I was asking* does the same, then answers it as a question.

What memory may store is **Nodel's ontology** (`assets/memory/brain2-ontology.yaml`): relate-memory's personal ontology (people, places, organisations, plans, likes, health) plus the user's own life: their name, the work they do and its field, where they studied, what interests them, and what they want to become or where they want to work. Without it, "I'm an engineer" had nowhere to go and memory learned nothing from it. Everything else goes to one agent:

**Summarise, rewrite, translate.** With a note pinned, "summarise it", "rewrite this as a polite email to Tom", "make it more formal", "fix the grammar" or "translate it into Spanish" work on the note's exact text, not on facts remembered about it. Adjustments ("more formal", "now in Japanese") apply to what Nodel just wrote; new pieces (a summary, an email) are made from the note. Text after a colon works too ("translate into French: see you at six"). Qwen writes it on the phone and the card says "Nothing was sent", with Copy. If the text is too long for the phone, the card offers the cloud model (with a key): names are hidden before it goes and put back on the phone, and it's listed in What left this phone.

The assistant keeps the thread: a follow-up ("What did she pay back?") is searched and answered with the question before it. On a note page, **Ask about this note** pins that note to the conversation (an "Asking about this note" marker appears in the thread; nothing earlier is cleared), so "What did I promise him?" is answered from it first.

| Agent | Handles | Example | Runs on |
|---|---|---|---|
| **Device** | Doing things on the phone | "Turn on the flashlight", "Set an alarm for 6:30", "Text Daniel I'm running late" | Rules, FunctionGemma or Qwen on the phone; the cloud model only if you tap for it (with a key) |
| **Nodel actions** | Notes and to-dos | "Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced" | Qwen on the phone |
| **Memory** | Questions about your own life | "Why did I turn down the Leeds job?" | Your notes and memory + Qwen (as above) |
| **Health** | Your food, calories, weight, steps and exercise | "I had two slices of pizza for lunch", "How many calories today?", "What should I have for dinner?" | Rules + your health log on the phone; Qwen for open questions; meal photos estimated by the cloud model with a key ([below](#health-meals-movement-and-goals)) |
| **General** | Everything else | "What time is it in San Francisco?" (the phone's clock), "Translate good morning into Spanish" | The **clock** answers times and dates anywhere on the phone, with no model. Everything else: Qwen on the phone. It never sees your notes. (Web search is off in this build: the cloud tier has no search tool.) |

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
  - An alarm for a later day becomes a Nodel reminder, because Android alarms only ring at the next occurrence of a time. The card says so.
- **Permissions only when needed,** with the reason: calendar to add or read events, contacts to find a number, location to share where you are. They are read on the phone and never sent anywhere. If you say no, Nodel opens the system app instead.
- **Two switches you turn on once in Settings:** Android lets an app change Do Not Disturb and silent mode only with "Do Not Disturb access", and brightness and auto-rotate only with "Modify system settings". The first time, the card explains which one and has an **Open settings** button; Nodel never turns them on itself.
- **Phone commands stay out of memory.** Their results ("Battery at 100%") are true only for a moment, so they are not saved to memory's chat.
- **Every action is in the Activity log** with what was understood, by which engine, and Undo where possible.

**How a command is understood (cheapest and most private first):**
1. **Rules**: about 100 phrasings for flashlight, timers, alarms, calendar, calls, texts, email, maps, settings, media, music, volumes, sound modes, Do Not Disturb, the screen, battery, contacts, sharing, location, apps, websites and searches. Instant, no model.
2. **FunctionGemma 270M** on LiteRT-LM: Google's function-calling Gemma, in its "Mobile Actions" fine-tune. Optional: see [Setup](#setup).
   - Real on-device function calling for its seven tools.
   - Because its training data contains no "no action" examples, it always calls a tool. So it is never the router; Nodel only asks it about requests the router already classified as phone actions in its domain.
3. **Qwen** with structured output: a grammar lets it pick one tool and copy the arguments, and nothing else.
4. **The cloud model with native function calling**, only when you tap "Try with the cloud model" (with a key). The request is redacted (names become tokens) and listed in the privacy ledger.

"Turn on a light" means the phone's flashlight. Smart-home lights need the Google Home APIs (a Google hub and Matter devices) and are planned for later. The full design and the decisions behind it are in [`spec/agent-architecture.md`](spec/agent-architecture.md).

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
- **Check-ins** (off until you turn it on in *You*): Nodel's always-on loop (see above, and [`spec/agent-v2.md` §3.8](spec/agent-v2.md)). One inbox, one WorkManager worker, timers, and an outbox with quiet hours and a daily budget, in its own small database (`loop.db`).

Nodel never adds these on its own: *You › Nodel everywhere* opens Android's own prompt for each one, and you confirm there.

### Notes and the note page

- **Notes** lists every note as a card, grouped by day: how it was captured (text, voice, photo, shared) with a coloured icon, the time, a title from its first sentence, the rest with Nodel's highlights, and a status ("3 remembered", "Organising on this phone", or "Couldn't organise · tap to retry").
- **The note page** has two tabs:
  - **Details**: a big title; property rows for date, how it was captured, the people, places and things in it, and status; then your full text with the exact phrases Nodel relied on highlighted. Voice notes have a play button.
  - **What Nodel learned**: each extracted fact as a card with its type (Event, Decision, Commitment, Purchase…), the date, the people in it, an *On-device* or *Cloud · redacted* badge, and a quick action such as *Remind me*. Uncertain facts ask **Keep** or **Forget**. Tap a fact to highlight its words in the note.
- Edit a note and Nodel re-organises it. Notes can be moved to the trash.

### Documents and photos: keeping them, and finding them again

Receipts, clinic letters, prescriptions, tickets, bills and warranties are the things you need again at the worst moment. Nodel keeps them, works out what each one is, and finds the right one when you ask.


**Keeping them**
- **Ways in:** take a photo, pick one from the gallery, **Add a document** (a PDF or a scan), or **share** images and PDFs from any app, one or several at a time.
- **Storage:** everything is copied into Nodel's private storage on the phone. Nothing is uploaded, and *Delete everything* removes it.
- **Reading:** every page is read on the phone. PDF pages are rendered with Android's PdfRenderer, then read with ML Kit text recognition, which is bundled and on-device.

**Working out what it is** (on the phone, at capture)
- **Rules first.** Weighted cue words decide the **type**: receipt, medical, prescription, ticket, invoice or bill, warranty, letter, ID, photo, or other.
- **Then Qwen**, which reads the recognised text (the first pages of a PDF), fills in the shop or clinic, the total, the printed date and a one-line title. It decides the type only when the rules are unsure.
- **Appointments** a document mentions ("Blood test: Friday 4 December 2026 at 9:15") are found by rules and resolved on the phone.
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
- **Answering questions:** "How much was the kettle?" is answered from the receipt by the memory agent.
- **Routing:** find / show me / where's / I need / do I have plus a receipt, letter, scan, photo and similar always go to memory, never to a phone action.

Video isn't supported yet. The model on the phone reads text only, so there's no on-device image or video understanding; a later version could keep a video with its audio transcript and the text from a few frames.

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

- These cards are **laid out on the phone only**, chosen from the kind of question. They're left out of the catalogue menu the cloud layout writer sees, so the cloud model never learns a health screen exists (a unit test checks this).

**Blood tests from your lab reports**
- Add a lab report to Documents (a PDF or a photo). Nodel reads it on the phone: ML Kit finds the text, the lines are put back into table rows by their position on the page, and **rules** (no model) take each test, value, unit and printed reference range. A row without a unit or a range isn't taken as a result.
- **High, low or in range is worked out in code** from the report's own range. The numbers are copied from the page, never written by a model. Common OCR misreads of units ("mlUL" for mIU/L) are corrected.
- Nothing is stored apart from the document: each report is read again when needed, so adding or deleting one shows at once.
- In the assistant, or from **Blood tests** on the Health tab:
  - "Show my blood test results" gives **LabReport**: how many results are high, low and in range, with the ones outside the range first, each with its range and the value last time (↑ or ↓).
  - Tap one, or ask "What's my TSH?", for **LabTest**: the latest value against the lab's range and every earlier report as bars.
  - "Explain my TSH result" (or the button on the card) has **Qwen explain it on the phone**: what the test measures, and that the result is above or below the lab's range. The facts in the prompt come from the report and code. Nodel says plainly that it doesn't diagnose, and ends with "Ask your doctor what it means for you." Lab results never go to the cloud.
- The sample reports used in the demo are fictional and say so on the page.

**Medicines from your prescriptions**
- Prescriptions and repeat slips in Documents (photo or PDF) are read on the phone. **Rules** take each medicine's name, strength, form, the directions as printed, the quantity and any printed repeat date. A line is a medicine only on a document recognised as a prescription, and only with a form or directions.
- **Code works out the rest:** doses a day from the directions ("one tablet twice daily" is 2; "as directed" stays unknown), and when the supply runs out (date dispensed + quantity ÷ doses a day). "Repeat due" is shown only when the prescription prints one; otherwise it says "runs out about".
- Health has a **Medicines** tile (days left for the next one, a bar per medicine) and page. Each medicine shows its directions in quotes, how much of the supply is left, and **Remind me to order it on …**: a week before it's due, as a Nodel reminder you confirm.
- In Ask: "what medicines am I on?", "when is my levetiracetam repeat due?". Nodel only repeats what the prescription says; for questions about a medicine it points to the pharmacist or GP.

**How a meal photo is estimated**
1. The photo is shrunk to 1,024 px. Re-encoding it drops the location and camera data.
2. **The cloud model** (Fireworks, with your own key; structured output `FoodAnalysis`) names each food, estimates portions and returns kcal with a low–high range, protein, carbs, fat, fibre, sugars, sodium and a one-line note.
   - Only the photo and a fixed prompt are sent: never your profile, weight, goals or history.
   - Every request is in the privacy ledger.
3. **Without a key** (or when the cloud isn't reachable), Qwen on the phone estimates the meal from your words; it can't see the photo, so Nodel asks you to describe it.
4. **Code checks the estimate** before you see it:
   - the total must match the items;
   - protein, carbs and fat must add up to the calories (if not, the estimate is marked low confidence);
   - the range must contain the estimate;
   - absurd values are clamped.
5. You choose how much you ate (¼ to 2×) and which meal, then tap **Log**. Nothing is logged before that. The card also says how the meal fits your day ("After this, about 640 kcal left").

**Talking about it**
- **Logging and totals are answered by code** from your log: "How many calories have I had today?", "Did I hit my step goal this week?", "How much protein yesterday?", "Have I lost any weight?".
- **Open questions go to Qwen on the phone** with a health context built from your log: "What should I have for dinner?", "How's my diet this week?".
  - The context holds your profile, target, today's meals and macros, the last 7 days, steps and the weight trend. Every number is computed in code.
  - It never goes to the cloud.
  - The prompt rules out medical advice, diagnoses and extreme diets.
- Questions that name a person ("What did Priya eat at the party?") or ask about your past ("When did I last go to the gym?") stay with the memory agent.

Estimates are for everyday tracking, not medical advice. Photo estimates can be 20–40% off, which is why every meal shows a range.

### Memory: the graph, and a Cypher browser

The Memory screen opens on **Graph**: relate-memory's own memory graph viewer, styled like the rest of Nodel. People, places and things are linked by the facts about them. Tap one to see what memory knows and the exact words each fact came from (a note by its name, a chat by its date), with changed facts kept as history. Search, filter by kind or topic, and step the **timeline** back to see memory as it was after an earlier note. It runs offline in a WebView with network loads blocked.

**Cypher** switches to a small **graph browser over the stored graph**, in the manner of the Neo4j Browser: you write a Cypher query, and it draws the nodes and relationships that come back, exactly as they are stored.

- **A Cypher box with Run.** It opens with the entities and the facts between them. Ready-made queries sit below it: Entities and facts, Messages and facts, Preferences, No longer true, Everything.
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
- **What left this phone**: the privacy ledger (below), **To-dos and activity** (reminders Nodel set and every action, with undo), and the **Memory graph**.
- **On this phone**: the status of each model (Qwen3.5-4B, EmbeddingGemma, speech to text, ML Kit text recognition, the optional cloud model), the Fireworks key and of the pipeline.
- **Delete everything**: type DELETE to confirm. Notes, memories and the ledger are wiped; models are kept.

<br clear="right">

### The privacy ledger


Every request that *could* reach the cloud is listed with its exact payload, its route (stayed on the phone, sent redacted, or blocked), its size and the model. The headline **"Unredacted text sent: N characters"** is recomputed from every sent payload. It counts:

- names of **people, places, organisations and health items** Nodel knows *today* (so it also catches a name learned after a request was sent);
- phone numbers, emails, addresses, postcodes, card and ID numbers.

Generic "things" Nodel learned later (a sofa, a kettle) are not counted, because they don't identify anyone.

<br clear="right">

## Cards: the component catalog

Answers come with a card when a card shows it better: a person, how two people are connected, what you still need to do, what you spent, what happened last week, why you decided something, and health, lab-report and medicine answers. A request to do something gets an editable form: *"Remind me to call Priya tomorrow at 6pm"*, *"Plan dinner with Priya on Friday"*, *"Log £12.50 for lunch"*, *"Make a note that…"*. Nothing happens until you tap the form's button.

How a card is made (generative UI, R30):

1. **Gather, on the phone.** `Gatherer` collects the records the question could need, from memory's graph (people, facts with your own words and the note each came from) and Nodel's records (to-dos, receipts, notes).
2. **Lay out at once, on the phone.** A default card appears straight away.
3. **Write, in the cloud** (with a key). The cloud model sees only the data's *shape* (paths, kinds, counts), with names hidden as tokens, and writes which components show which records, e.g. `who = PersonHeader(d.person)`. It never writes a value: the phone fills every name, number and quote. The request is in *What left this phone* as "genui".
4. **Check.** `Gate` refuses any component that isn't listed or doesn't accept that data, with one repair round. Health, lab and medicine cards are never offered to the writer.

A card is sent as **A2UI v0.9** messages and rendered natively by Jetpack `androidx.a2ui` with Nodel's own Compose catalog (`Brain2Catalog`, id `https://kept.app/a2ui/catalogs/brain2/v2`). Each component takes one `data` binding and an optional `title`. The footnote under a card says who laid it out. In debug builds, `--ez catalog_tour true` shows all 29 components in Ask, filled from the phone's data.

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

Nodel is one Android app with no server of its own. Everything it knows lives in two files on the phone: a Room database (notes, documents, to-dos, the health log, the privacy ledger) and a **context graph** (`memory.rl`, an embedded graph database). Without a cloud key nothing leaves the phone. With one, the only things that leave are model requests, and every one of them passes through one privacy layer first.

### The big picture

```mermaid
flowchart TB
  subgraph Phone["On the phone"]
    direction TB
    CAP["Capture<br/>text · voice · share · photos · PDFs"] --> Q[("Durable job queue<br/>Room")]
    Q --> OCR["OCR, typing, embeddings<br/>(on the phone)"]
    OCR --> SRC["Sources<br/>notes and documents · calendar · starred contacts"]
    SRC --> SYNC["SourceSync<br/>save · learn a part at a time · forget"]
    SYNC --> CG[("Context graph<br/>relate-memory · one graph file · Cypher<br/>sources · facts with quotes · history · preferences")]
    ASK["Ask<br/>text or voice"] --> RT{"Router<br/>rules, then Qwen"}
    RT -->|memory| MA["Memory agent<br/>Google ADK + relate-memory"]
    RT -->|find a document| DOC["Document finder<br/>typed fields + hybrid search"]
    RT -->|phone action| DEV["Device agent<br/>rules · FunctionGemma · Qwen<br/>validator · tiers · undo"]
    RT -->|health| HL["Health agent<br/>code + Qwen"]
    RT -->|general| GEN["General agent<br/>clock · Qwen"]
    CG <--> MA
    MA -.->|nothing found| NOTES["Notes search<br/>answers on the phone"]
    subgraph PRIV["Privacy layer: the only way out"]
      SEAL["CloudPayload.seal / PrivateModel<br/>names → tokens · health lines dropped · leak checks"]
      LED[("Privacy ledger<br/>every request, word for word")]
    end
    SYNC -.->|ordinary part, cloud on| SEAL
    MA -.->|cloud on| SEAL
    SEAL --> LED
    QWEN["Qwen3.5-4B<br/>(Snapdragon NPU, GenieX)"]
    SYNC -->|every part by default · health always · names| QWEN
    MA --> QWEN
    HL --> QWEN
    GEN --> QWEN
  end
  SEAL -.->|"text with names as tokens"| FB["Fireworks AI<br/>optional · your own key"]
  FB -.->|"answer with tokens; names put back on the phone"| SEAL
```

### How one question is answered

By default the memory agent answers on the phone: Qwen reads what memory recalled for the question and answers, with no tools and nothing sent. With a cloud key saved and **Organise notes with the cloud model** on, the same question goes to the ADK agent in the cloud, names hidden:

```mermaid
sequenceDiagram
  autonumber
  participant U as You
  participant R as Router (phone)
  participant M as Memory agent (phone)
  participant P as PrivateModel (phone)
  participant F as Fireworks (your key)
  U->>R: "How much does Jonah owe me?"
  R->>M: a memory question (rules)
  M->>M: Qwen checks the names in it<br/>closest matches from health notes? → answer on the phone instead
  M->>P: ADK request: question + what memory recalled + last 6 turns + memory tools
  P->>P: names → [PERSON_4] … · health lines dropped · leak checks · ledger entry
  P->>F: sealed request (OpenAI-compatible chat completion)
  F-->>P: answer or a tool call, with tokens
  P-->>M: names put back
  M->>M: tool calls run on the phone graph (at most 3 rounds)
  M-->>U: "Jonah owes you £60 … pay you back on the 28th" (cloud · names hidden)
```

### The context graph: every note is a source

Nodel's long-term memory is [relate-memory](https://github.com/pramodthe/relate-memory) 0.2.0, the author's open-source memory library, on an embedded Relate graph file (`memory.rl`, Cypher), built for Android arm64.

- **Sources.** Every note and document is a *source* (`addSource`): searchable at once, then learned one part at a time (`learnSource`). Calendar events and starred contacts are sources too, each behind a switch in Settings (off by default). A `Connector` interface (`memory/sources/`) adds more; Gmail is the interface only so far.
- **Facts quote their words.** A model proposes entities, facts and preferences; the library keeps a fact only if its evidence quote is found in the source's exact words. Each fact links to the source it came from.
- **Memory follows your notes.** Editing a note forgets what its old text taught and learns the new text; a fact it had ended becomes current again. Deleting a note forgets only its facts (what something else also said stays). A source with an author (an email from Anna) never changes *your* facts or preferences. These six behaviours are checked on the phone by `SourceEvidenceTest`.
- **Where learning runs.** Every part is learned by Qwen on the phone, one model call per part (about 35 s on the reference phone). With a cloud key and cloud organising on, ordinary parts are learned by the cloud model after the phone has hidden every name in them; health sources stay on the phone either way. Learning runs while Nodel is open and in a background job that shows a "learning your notes" notification while it works.
- **Export.** `memory/MemoryExport.kt` closes the memory file for a moment, copies it, and writes a fresh Relate file with only what is live (Relate leaves deleted data in a file's free space, so a plain copy could carry deleted notes); "memories only" leaves out the notes' full text and the vectors made from it, keeping each fact's quote. Checked by reading the exported files' bytes: no note-only text in a "memories only" export. Opening it on a laptop and over MCP: [`docs/memory-on-laptop.md`](docs/memory-on-laptop.md).
- **The graph screen** is relate-memory's own viewer (`graphHtml`) in a WebView with network loads blocked, restyled to Nodel's look from outside the library (`GraphSkin`).

### Ask's memory agent: Google ADK + relate-memory

The memory agent (`memory/adk/AdkMemoryAgent.kt`) is a **Google ADK for Kotlin** `LlmAgent` built from relate-memory's ADK memory service (`RelateMemoryService`):

| Piece | What it does |
|---|---|
| Recall | ADK's `PreloadMemoryTool`: the 10 closest memories (facts, preferences, past answers, source parts, each named) go into the request before any tool call |
| Tools | relate-memory's (`search_memory`, `get_entity_relations`, `get_entity_mentions`, `find_entities`, `get_preference_history`) and Nodel's `find_documents` (typed, read-only; medical letters and prescriptions left out) |
| Limits | a model wrapper applies them to every request: the last 6 chat turns, at most 3 rounds of tool calls, little "thinking" (ADK ignores requests changed in a callback, so they can't live there) |
| Model | ADK's OpenAI-compatible model, pointed at Fireworks with your own key; used only with a key and cloud memory on |
| Privacy | `PrivateModel` around that model: every part sealed, health lines dropped, each request in the ledger, names put back in the answer and in tool arguments |
| Learning | `remember()` saves the turn and a reasoning trace (for 👍/👎); it learns facts from the turn only when the message tells something ("I moved to Osaka"), not from a plain question |

**When the cloud can't help, the phone answers.** If the closest matches are health notes (which the cloud never sees), or the cloud agent finds nothing, Ask answers from the notes on the phone instead: a hybrid search (vectors + full text + graph) over note pieces, answered with `[n]` citations. Health questions, and everything when cloud use is off (the default), go to Qwen on the phone.

Typical answers take **8–12 s** on the reference phone; sealing a request takes under a second.

### The privacy layer

- **One door out.** Cloud-capable calls accept only a `CloudPayload`, whose constructor is private; `CloudPayload.seal()` is the only way to make one. The ADK agent's requests go through `PrivateModel`, which seals every part the same way.
- **Which names are hidden.** Every person, place, organisation and health item in the graph, plus every name found in your words (Qwen lists them on the phone, and a rule adds capitalised words it missed). Names are tidied first ("Called Daniel" is Daniel; "Desk lamp" is not a name), and each distinctive part of a name is hidden too ("Carol" of "Aunt Carol").
- **Health stays on the phone.** `HealthGuard` drops every line that came from a health note, has a health word, names something only health notes mention, or is a preference filed under health.
- **Leak checks block, not warn.** Before sending: no known name or name part (A1), no phone number, email, address or card number (A3), a size cap (A4). If one fails, the request is not sent and the ledger records it as stopped.
- **The ledger.** Every request is recorded with its route and its exact payload, and **You → What left this phone** shows it. Its headline rechecks everything ever sent against every name Nodel knows today (see the [honest limits](#privacy-model-and-honest-limits)).

### Running on a phone

- **Qwen3.5-4B on the NPU.** A 2.6 GB GGUF (Q4_0) model, downloaded once at setup, run by Qualcomm GenieX on the Snapdragon NPU (GPU, then CPU, as fallbacks): it loads in about 5 s and writes about 14 tokens a second. One call at a time; a time limit stops a call that stalls.
- **Typed answers by grammar.** Every structured answer (a route, a phone action, memory's facts) is a Kotlin class; a GBNF grammar built from it means the model can only write JSON of that shape (`core/ai/Schema.kt`).
- **Learning in the background.** Started while Nodel is open, learning continues as foreground work with a notification until every note is learned. Some phones' battery managers freeze background apps anyway (ColorOS does, until *Allow background activity* is on for Nodel); then learning continues the next time Nodel is open.
- **The pipeline is durable:** notes are saved first, then processed by a Room job queue that survives process death and backs off when the model is busy.
- **arm64-v8a only:** GenieX, Qualcomm's NPU libraries and Relate are built for it.

Specs: [`spec/requirements.md`](spec/requirements.md) · [`spec/design.md`](spec/design.md) · [`spec/agent-architecture.md`](spec/agent-architecture.md) · [`spec/agent-v2.md`](spec/agent-v2.md) (the context graph and the ADK agent).

## The models: what runs where, and why

### Why the phone first

Nodel has two hard requirements: **your raw words stay on the phone**, and **it works with no account, no server and no network**. So the model that reads your notes runs on the phone, and the cloud is something you add, not something Nodel needs:

- **Qwen3.5-4B on the NPU does the work.** Qualcomm GenieX runs it on the Snapdragon's NPU: about 5 s to load and about 14 tokens a second on the reference phone. Out of the box every model call is answered there, and nothing is sent.
- **Typed answers by grammar.** Each structured answer is a Kotlin class; `core/ai/Schema.kt` turns it into a GBNF grammar, so the model can only write JSON of that shape (no stray keys, no invented relation types), and the same grammar is sent to the cloud model.
- **A bigger model is optional, with your own key.** Paste a [Fireworks AI](https://fireworks.ai) key in *You → Cloud model*. There is no Nodel backend holding keys or data: the app calls Fireworks directly with your key, and only with requests that `CloudPayload.seal()` has stripped of names. Remove the key and Nodel is phone-only again.
- **The agent framework speaks OpenAI-compatible chat.** Google ADK's OpenAI model runs the memory agent and Think ahead on Fireworks, behind the same privacy wrapper (`PrivateModel`).
- **What it costs.** The phone's model is slower than a cloud one (about 35 s to learn a note, about 6 s to answer from your notes) and reads text only: photos are sorted by ML Kit, and a meal photo needs the cloud model. Web search is off: the cloud tier has no search tool.

### How each task is routed

`core/ai/AiClient.kt` is the one door to both models. **Rule: raw text only reaches Qwen on the phone; anything sent to the cloud is sealed first, or is a photo you chose to send.**

| Task | Input | Where | Output |
|---|---|---|---|
| Memory: list the names in a new source part or question | raw text | Qwen | `SpottedNames` |
| Memory: learn a part of a note or document | raw text | **Qwen** (default) | `MemExtraction`: entities, facts, preferences |
| Memory: learn an ordinary part, cloud organising on | the part with every name replaced by a token | Fireworks | the same; names put back on the phone |
| **Memory agent** (Ask) | raw question + what memory recalled | **Qwen**, no tools (default) | text |
| Memory agent, cloud on | the question, what memory recalled, the last 6 turns and tool results, all sealed by `PrivateModel` | Fireworks through ADK, up to 3 tool rounds | answer; names put back on the phone |
| Answer from the notes (when memory finds nothing) | redacted numbered pieces of your notes | Qwen | text with `[n]` citations |
| Read a document or receipt | OCR text | Qwen | `DocFields` |
| Sort a photo | the photo | ML Kit on the phone (text + image labels), no language model | meal / document / other |
| Parse a question | raw question | Qwen | `ParsedQuery` |
| **Route a message** (only when rules can't) | raw message | Qwen | `RouteDecision`: device / memory / health / save / general |
| **Understand a phone command** | raw request | rules → FunctionGemma → Qwen | `DeviceIntent` → validated on the phone |
| **Phone command, cloud fallback** (on tap) | redacted request + the phone tools | Fireworks | a native tool call, arguments restored and validated on the phone |
| **General question** | raw message (+ the last two exchanges) | Qwen | text |
| **Estimate a meal photo** (with a key) | the **photo only** (downscaled, no location data) + a fixed prompt | Fireworks | `FoodAnalysis` → checked on the phone |
| **Estimate a typed meal** | your words | Qwen, or Fireworks sealed with a key | `FoodAnalysis` |
| **Health question** | your health log, summarised in code | Qwen | text |
| **Think ahead** (with a key, opt-in) | each new item, names hidden | Fireworks through ADK | one question, or nothing |

Every answer shows where it was made (**Answered on this phone** / **the cloud model, names hidden**).

Alongside Qwen, phone commands can also use **FunctionGemma 270M** on Google's LiteRT-LM runtime (on-device, optional), which gives real on-device function calling for the most common phone actions.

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

## Benchmarks (reference device, synthetic data)

> **These numbers were measured before the switch to Qwen and Fireworks,** with Gemini Nano on the phone and cloud Gemini; they are kept as a record and have not been re-run on this build yet. On this build, on the same phone: Qwen loads in about 5 s, learns a note in about 35 s, answers "Who is Priya?" from the memory graph in under 3 s, and scores **0.52 facts F1** on the 28-message memory gold set (Gemini Nano: 0.37; cloud Gemini with names hidden: 0.90), with entities F1 0.92, 4/4 preferences, 3/6 changed facts recorded as ended and 1 of 7 false facts kept.

Measured on a realme GT 7 Pro (Snapdragon 8 Elite, Gemini Nano 4 Fast via `STABLE`). Golden set: [`testdata/maya`](testdata/maya) — 40 notes, 25 questions, 10 action requests, 5 receipts, 23 gold relationships. Details: [`bench/results`](bench/results).

**This branch replaced Nodel's own extraction, context graph and screen writer with relate-memory.** The rows marked † were measured on that earlier pipeline (branch `main`) and are kept as its record; they do not describe this branch. Memory extraction here was measured on a 28-message gold set: **0.90** facts F1 with cloud Gemini and names hidden, **0.37** with Gemini Nano alone.

| Benchmark | Result | Target |
|---|---|---|
| † B1 extraction: valid structured output / exact-quote evidence | 100% / 96% | ≥ 90% / ≥ 75% |
| † B2 retrieval Recall@5 — hybrid vs keyword-only vs vector-only | **95%** vs 90% vs 80% | ≥ 75%, hybrid > keyword |
| † B3 answers: key-point coverage / citation validity / refusals | 72% / 90% / 5 of 5 | ≥ 80% / ≥ 90% / 5 of 5 — coverage **not met** |
| B4 agent: exact tool + arguments | 10/10 | ≥ 90% |
| B6 receipts: merchant, date, total | 15/15 | ≥ 85% |
| † **B10.1 relationships: precision / recall** (Nano alone: 6.5% / 17.4%) | **93.3%** / 60.9% | ≥ 85% / ≥ 70% — recall **not met** |
| † **Supersession**: gold chains found / false links (102 facts) | **3/3** / 0 | — |
| † **Decision traces**: kept promises found / wrong (4 on device) | **4/4** / 0 | — |
| † **B13 generated screens**: valid / relevant / data values in the writer's input | **100%** / **95%** / **0** | — |
| **B16 documents**: types / appointments / top-1 retrieval / held-out top-1 (run 1) | **8/8** / **2/2** / **12/12** / 5/6 | — |
| **B14 phone actions**: exact tool + args, full pipeline / held-out / Gemini Nano alone; non-device messages routed to the device agent | **54/54** / 18/18 (17/17 still held out) / 51/54 (0 wrong tools); **0/28** | ≥ 90%, 0 wrong executions |
| † Latency p50: extraction / Ask / screen writer / graph path query | 7.7 s / 5.4 s / 2.0 s / ~30 ms | ≤ 10 s / ≤ 6 s |
| Privacy: unredacted characters sent, recomputed over every real payload (25 Nov) | **10** ("Carol", twice, before the fix below); 0 in the outline after it | 0 |

**Read these honestly:**
- The notes below about extraction, relationships, answers, supersession, traces and Reflect are about the earlier pipeline (the † rows).
- The data is synthetic and small.
- Several fixes were made while looking at the same sets. They are general mechanisms, not per-case rules, but treat the numbers as optimistic.
- Answer quality (B3) is the weakest area. Gemini Nano sometimes misreads a completed promise as open; Nodel now catches that one on the device.
- Relationship recall misses facts that need reasoning across sentences.
- The deterministic supersession and trace rules were checked pair by pair, and every false link found was turned into a unit test.
- The benchmarks and the first real Reflect also found privacy bugs. Those were **blocked by our own assertions before anything was sent**. One later leak was not, and is described below.
- B14's main set was used to find and fix phrasing gaps (run 1: 87%). The held-out set was written before the fixes and never tuned on. In run 3 one held-out phrase went to the memory agent, because Gemini Nano's routing differs between runs. After the `save` route was added (25 Nov), the first rerun scored 53/54: Nano filed "Book a haircut…" as something to keep. Requests and questions are now never kept (Nano is asked again without that option), and run 4 scored 54/54.
- The health rules added on 23 Nov read four B14 calendar and contact phrases as food to log. A check before run 3 caught it; it is fixed and covered by tests. See [`bench/results/agent/b14.md`](bench/results/agent/b14.md).
- **A real Reflect payload leaked a first name.** On 25 Nov we read the outline sent that day: the graph knew "Aunt Carol", but a fact said just "Carol", and the redactor only matched whole names. The same outline also carried a shop name from a receipt ("Waitrose") and a café name the graph never learned. The assertions passed because they checked whole names too. Now every distinctive part of a known name is hidden and checked, shop names from documents and other capitalised names in the outline become tokens, and leaving out health also leaves out facts that mention a known health item or involve a doctor. Unit tests cover each case with different names, and the ledger metric now counts name parts too, which is why it shows 10 characters for the earlier runs. Still a limit: a line can hint at something sensitive without naming it ("driving is not permitted").
- The ledger metric counts identifying names (people, places, organisations, health items) and their distinctive parts, plus PII patterns. An earlier version also counted generic things learned later, such as "sofa" and "£950"; those appeared in one redacted Reflect outline sent before they became known entities. They identify no one, so they are no longer counted.

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the ledger. Backups are disabled. *Delete everything* wipes it all.
- **Without a cloud key, nothing leaves the phone.** Every model call is answered by Qwen on the phone.
- **With your own Fireworks key, these can leave the phone (redacted):**
  - a **meal photo** when you log a meal from a photo (your choice, no consent step: a plate identifies no one). Only the photo goes, never your profile, weight, goals or food history;
  - a typed meal description, redacted;
  - a phone command you send to the cloud with "Try with the cloud model", redacted;
  - with **Organise notes with the cloud model** on: the text of an ordinary note, for memory's fact extraction, and Ask's memory questions, **with every name replaced by a token**: Qwen lists the names on the phone, a rule adds capitalised words it missed, and a note the phone can't check is not sent;
  - with **Think ahead** on: each new item, names hidden.
- **Never leaves the phone:** your health profile, goals, food log, weight, steps and Health Connect data. Health questions are answered by code or by Qwen on the phone. A note that mentions health (a wide word list, plus medical and prescription documents) is organised on the phone only.
- **Checkable:** the [privacy ledger](#the-privacy-ledger) shows every payload, exactly as sent.
- **What we don't claim:** anonymity of topic. The cloud can learn that *someone* asked about spending. Redaction relies on names Nodel knows.
- **Rate limits:** with a key, cloud extraction can hit your Fireworks account's limits. The queue then rests and carries on later.
- **No medical claims.** Nodel records what you wrote; it does not interpret health information.
- **The ledger's recheck is strict, and finds older leaks.** It rechecks every payload ever sent against every name Nodel knows *today*. On the reference phone it finds 419 characters, all in requests sent before memory had learned those names (lower-case places from Maya's notes such as "seafront" and "old boathouse", learned later); the requests sent after the 30 Nov fixes contain none. Until 30 Nov this headline was computed on the main thread and never finished, so it showed 0.
- **Answers vary.** The same question can be answered from memory in one run and fall back to the notes in another; a small model on the phone can cite the wrong note (seen once on 30 Nov: "What do I need to do for Mum's 60th?" answered with an invoice note). Names learned from a sentence's opening verb ("Lent Jonah") still appear as extra people in the graph.

## Setup

Requirements:
- an Android phone with a **Snapdragon NPU** (tested on a Snapdragon 8 Elite; Qwen falls back to the GPU and then the CPU elsewhere, much more slowly), Android 12+ (minSdk 31), and about 3 GB free for the model;
- JDK 21;
- the Android SDK (compileSdk 37.2). Android Studio is optional.

```bash
git clone https://github.com/pramodthe/nodel.git && cd nodel
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # your SDK path
./gradlew :app:installDebug
```

Nodel's memory library, relate-memory, comes as pinned packages from its own repository's Maven folder, so the build above needs nothing else. To build against a local checkout of the library instead:

```bash
git clone https://github.com/pramodthe/relate-memory ../relate-memory
(cd ../relate-memory/kotlin && scripts/build-relate-android.sh)   # once, about 10 minutes: NDK r30, rustup and cargo-ndk
echo "relateMemory.dir=../relate-memory/kotlin" >> local.properties
```

**Release build:** `./gradlew :app:assembleRelease` gives `app/build/outputs/apk/release/app-release.apk`. It is signed with your own key when a `keystore.properties` file sits at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed), otherwise with the debug key, which is fine for installing and judging but not for a store. Release builds ignore the `adb` test hooks (adding notes, loading the demo, benchmarks) unless they come from Nodel's own screens.

1. **On the phone only:** works out of the box, with no account.
   - Open Nodel. Onboarding downloads **Qwen3.5-4B** (2.6 GB, once, from Hugging Face: `unsloth/Qwen3.5-4B-GGUF`, resumable; Wi-Fi recommended) and **EmbeddingGemma** (184 MB, from Google's MediaPipe model storage, SHA-256 verified).
   - Optionally, tap **Try it with Maya's notes** on the welcome screen (or You → The AI on this phone → **Load Maya's demo memory**).
   - For documents and health records, add Maya's synthetic documents from [`testdata/maya/documents`](testdata/maya/documents) (a clinic letter, lab reports, prescriptions, receipts) in **Documents → Add document**.
   - Learning your notes takes about 35 s a note. It runs while Nodel is open and carries on in the background with a notification. On ColorOS (realme, OPPO, OnePlus), turn on **Settings → Battery → App battery management → Nodel → Allow background activity**, or learning pauses whenever Nodel is closed.
2. **Optional: the cloud model (cloud organising with names hidden, meal photos, Think ahead, cloud fallback):**
   - Get an API key at [fireworks.ai](https://fireworks.ai).
   - In Nodel, **You → Cloud model**: paste the key (and, if you like, another model; the default is `accounts/fireworks/models/qwen3p8-max`). It is stored only on the phone.
   - Then switch on **Organise notes with the cloud model** and **Think ahead** in You if you want them.
3. **Optional: FunctionGemma for phone actions.** The model is gated on Hugging Face (Gemma terms), so Nodel can't download it for you. Phone actions work without it.
   - Accept the terms on [litert-community/functiongemma-270m-ft-mobile-actions](https://huggingface.co/litert-community/functiongemma-270m-ft-mobile-actions).
   - Download `mobile_actions_q8_ekv1024.litertlm` (about 290 MB).
   - Add it to the phone in one of two ways:
     - Nodel → **You → Add the FunctionGemma model**; or
     - `adb push mobile_actions_q8_ekv1024.litertlm /sdcard/Android/data/app.brain2/files/models/`.
4. **Tests:** `./gradlew :app:testDebugUnitTest` runs 345 JVM tests:
   - health: calorie targets and the safe floor, the meal-estimate checks, health message rules and routing;
   - document reading and typed retrieval;
   - device rules, the device validator and router rules;
   - the brief, redaction, the names to hide, the answer verifier, dates;
   - memory: name spotting, restoring names in the note's own spelling, health-note rules, the graph browser's model and read-only check;
   - the models' typed answers (the grammar built from each answer class) and photo sorting.
5. **Launch shortcuts** (useful for demos and benchmarks):

   | Command | Does |
   |---|---|
   | `adb shell am start -n app.brain2/.MainActivity --es ask "'Who is Priya?'"` | Opens the assistant and asks |
   | `adb shell am start -n app.brain2/.MainActivity --es screen ledger` | Opens a screen (`ask`, `notes`, `memory`, `settings`, `ledger`, `actions`…) |
   | `adb shell am start -n app.brain2/.MainActivity --es spike b14` | Phone actions and routing benchmark (also `b16` for documents) |
   | `adb shell am start -n app.brain2/.MainActivity --es spike hello` | Loads Qwen and asks it (and the cloud model, if a key is saved) for one word |

   Or use Home → ⋯ → *Model lab*.

The build is arm64-v8a only (GenieX, Qualcomm's NPU libraries and Relate are built for it). The debug APK is about 250 MB, most of it Qualcomm's NPU runtime; the model itself is downloaded, never in the APK.

## Project layout

```
app/src/main/java/app/brain2/        packaged by feature; core/ knows no feature (CoreImportsTest checks it)
  AppGraph.kt            wiring: database, queue, models, memory
  MainActivity.kt        navigation, launch shortcuts
  core/ai/               AiClient (building blocks only): LocalLlm (Qwen3.5-4B on the NPU through GenieX), Fireworks
                         (the optional cloud tier), Schema (typed answers as a grammar), ModelInstaller, fillPrompt
  core/data/             the Room database: notes, to-dos, audit log, ledger, health log
  core/privacy/          Redactor, PII scanner, CloudPayload.seal, CloudScope (the names to hide), HealthWords
  core/time/             DateResolver, WorldClock
  core/ui/               Theme (tokens), Pages, Components, Highlight
  agent/                 Router (+ RouterModel), Reminders
  agent/tasks/           the Nodel-action agent: notes and to-dos (allowlist, dates, audit, undo)
  agent/general/         GeneralAgent: the clock and web search
  agent/device/          phone actions: DeviceTools (registry, tiers), DeviceRules, DeviceValidator, DeviceExecutor,
                         DeviceAgent, FunctionGemma (LiteRT-LM)
  memory/                relate-memory: the one memory file, Brain2ChatModel (Qwen on the phone, or the cloud model with
                         names hidden, through MemoryModels), MemoryAgent (Qwen on the phone, or ADK in the cloud), Cypher queries
  memory/sources/        the context graph's sources: Connector, SourceSync (save, forget, learn a part at a time),
                         notes and documents, calendar and starred contacts (Settings switches), the learning job
  memory/adk/            Ask's memory agent on Google ADK with relate-memory's RelateMemoryService; PrivateModel
                         (names hidden, health left out, ledger); find_documents
  chat/                  the assistant: ChatViewModel (each message to the right agent), AskScreen (layout only),
                         the turn cards, the saved conversation
  retrieval/             hybrid ranker over note pieces, AskEngine, answer verifier, DocFinder (typed document retrieval)
  pipeline/              ProcessingQueue (durable), foreground drainer, OCR and embedding workers, Chunker, DocReader
  capture/               the widget, the tile, the share target, voice, the capture sheet, photo sorting
  notes/                 the notes list, a note's page, documents, photos
  health/                Health (meals, weight, answers), HealthMath (targets, energy), FoodCheck (estimate checks),
                         HealthRules, HealthContext (the log for the phone's model), lab-report and prescription parsers;
                         ui/ (the Health screen, the meal card, the health answer card)
  graph/                 the Memory screen: MemoryViewer (relate-memory's graph viewer) + GraphSkin (Nodel's look for it),
                         MemoryScreens (Cypher), GraphExplorer (Neo4j-style explorer)
  genui/                 A2UI: compile, the catalog and surface host (Brain2A2ui), health / lab / medicine surfaces, the brief
  home/                  Home, the bottom bar, the mascot
  settings/              You: settings, privacy, the activity log
  demo/                  Maya's demo memory
  launcher/              Nodel Home (the optional launcher)
Each feature keeps its prompts, answer schema and model calls in one *Model.kt next to its code.
app/src/debug/           adb test hooks (DebugHooks), memory checks, the catalogue tour, the benchmarks and model lab
docs/                    how a note becomes memory, what memory may store, your memory on a laptop
bench/results/           benchmark reports
spec/                    requirements, design, tasks
testdata/maya/           the synthetic golden set
```

## Status

| Area | State |
|---|---|
| **Models (this build)** | Qwen3.5-4B on the NPU (GenieX) for everything by default; Fireworks with your own key as an optional cloud tier. Tested on the reference phone on 4–5 Dec: Qwen loads in about 5 s, learns notes (about 35 s each, also in the background), answers from the memory graph and from the notes with citations, scores 0.52 facts F1 on the memory gold set (Nano: 0.37), and understands phone commands (54/54 with the full pipeline; 17 of the first 18 with Qwen alone). **The Fireworks path (cloud organising, the ADK agent, Think ahead, meal photos) is built but not yet tested on the phone.** Rows below marked ‡ were last verified with Gemini, before the switch |
| Capture, durable pipeline, memory extraction (on the phone, or in the cloud with names hidden), memory graph, suggestions from documents | Working on the reference device; extraction re-tested with Qwen |
| ‡ Assistant with cited answers, cards, agent, reminders, privacy ledger | Working on the reference device (answers from notes re-tested with Qwen) |
| ‡ Router + device agent (40 phone tools, several steps per message, three tiers, undo) + general agent + voice input | Working on the reference device (FunctionGemma path built; needs the model file to run) |
| ‡ Health: profile and goals, meals from a photo (the cloud model, with a key) or words (on the phone), Health Connect + step counter, weight, health agent | Working on the reference device; photo estimates not yet benchmarked |
| UI v3: Home, Notes, note page, assistant, Cypher graph browser (expand / collapse / hide, ring actions, live layout, node and relationship details), You | Working on the reference device |
| Removed in the relate-memory rewrite | Reflect, Deep look, the person page and people list, the review screen, answer screens written by the cloud model (person, path, timeline, promise, money and decision cards, and the reminder / event / note / expense forms), to-dos and decisions extracted from notes |
| Context graph | Built on [relate-memory](https://github.com/pramodthe/relate-memory) 0.2.0 sources: every note and document is a source, learned a part at a time (health ones on the phone only); editing a note updates what memory knows, deleting it forgets only its facts. Calendar and starred contacts behind Settings switches. Spec: [`spec/agent-v2.md`](spec/agent-v2.md) |
| Export my memory | Working on the reference device (6 Dec): one fresh `.rl` file through the share sheet, "memories only" (610 KB for 99 facts) or with the notes' text; opened with the `relate` CLI and served read-only over MCP (`read_cypher`, `get_schema`; writes refused) on a Mac |
| Ask's memory agent | On the phone by default (Qwen, no tools). With a key and cloud memory on: Google ADK for Kotlin with relate-memory's ADK memory service on Fireworks, every request sealed (names as tokens, health left out); typical answers were 8–12 s with cloud Gemini (not yet measured on Fireworks); questions whose answer is in a health note are answered on the phone from the notes |
| ‡ Think ahead | Needs a cloud key. A small ADK agent on the cloud model thinks with the context graph (preloaded, plus up to 3 memory searches) and asks a question only when it finds one, e.g. a passport expiring before a trip or a letter's wrong weekday; verified with Gemini 4 Hydrogen, not yet on Fireworks. Names of people are hidden in every request. The evening look-ahead with Google Search is off: the cloud tier has no search tool |
| Check-ins (always-on loop) | Working on the reference device: woke by itself with Nodel in the background, posted one merged nudge, its button opened the preview, *Not now* and the budget recorded; 30 days of Maya replayed with a fake clock (B15.7) |
| Not done | Web search and the evening look-ahead (they need a search tool behind the cloud model); images on the phone (Qwen reads text only, so photos are sorted by ML Kit); plans that mix agents or need a model to plan them ("plan dinner and remind me to buy flowers"); connectors to outside tools (MCP); smart-home lights; background check-ins that use a model (today they use rules only), money-owed follow-ups, and medicine-dose and fall watches (agent-v2.md §3.3–3.6); adding or re-typing an edge by hand |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Libraries:
  - Qwen3.5-4B (Apache-2.0), run on the phone by Qualcomm GenieX (`com.qualcomm.qti:geniex-android`); the model is downloaded at runtime from Hugging Face, never bundled;
  - Google ADK for Kotlin and its OpenAI-compatible model, for the optional Fireworks AI tier (the user's own key);
  - [relate-memory](https://github.com/pramodthe/relate-memory) (the author's own agent-memory library) on Relate 1.4.0, an embedded graph database, built from source for Android (see relate-memory's `kotlin/scripts/build-relate-android.sh`);
  - Jetpack A2UI (`androidx.a2ui`), Jetpack Compose / Material 3, Room, WorkManager;
  - MediaPipe Tasks Text (EmbeddingGemma), ML Kit Text Recognition and Image Labeling, kotlinx.serialization;
  - LiteRT-LM (`com.google.ai.edge.litertlm`) for FunctionGemma. The model itself is not bundled: it is subject to the Gemma Terms of Use and added by the user.
- Font: Inter (SIL Open Font License 1.1), bundled in `app/src/main/res/font`.
- The mascot is a teal plush character. Its picture in the app (`app/src/main/res/drawable-nodpi/mascot.png`) was made by the author with an AI image generator, and a 3D version was modelled in Blender from it with a procedural build script. The picture is also the app icon (`app/src/main/res/drawable/ic_launcher_*.xml`), on a navy background, and the picture at the top of this README. The 3D model, its script and renders are kept out of the repository.
- Design references: the graph explorer follows the Neo4j Browser and FalkorDB Browser conventions (start from a node, expand neighbours, the ring of node actions, captioned nodes, labelled relationships, label overview with counts); the GenUI writer follows the "writer + gate" approach described by the OpenUI Sports project; the catalog started from the A2UI / Lynx GenUI catalogs.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`.

## License

Apache License 2.0 — see [LICENSE](LICENSE). EmbeddingGemma is downloaded at runtime and is subject to the Gemma Terms of Use.
