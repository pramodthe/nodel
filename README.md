<img src="docs/logo/brain2-logo.png" width="88" alt="Brain2 app icon: the furry mascot on a blue-to-violet tile">

# Brain2 — Remembers for you. Tells no one.

**Brain2 is a private second brain for Android: it decides with you, and shows why.** Speak, type, share or photograph anything, with no titles, folders or tags. Gemini, through **Firebase AI Logic hybrid inference**, organises it into a **memory graph** stored only on the device ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file you can query in Cypher). That graph holds:

- who and what is in your notes: people, places, organisations and things, and the facts between them, like "Rosa is Daniel's sister";
- what is true now, and what it replaced;
- your preferences.

Every fact is backed by an exact quote from your own note.

Every note and document is a **source** of that graph: edit a note and memory follows, delete it and memory forgets only what it taught. Ask, and a **Google ADK agent** answers from the graph in about 10 seconds, with every name hidden from the cloud and every request in a ledger you can read ([how it works](#architecture), [why Firebase](#firebase-what-it-does-here-and-why)).

**Why hybrid, and why Brain2 needs both halves:**

- **The phone does what must stay private, or must touch the phone.** Gemini Nano reads your raw notes and learns the names in them. Phone actions are understood and run on the phone too, so "turn on the flashlight" works at once, with no network.
- **The cloud does what needs a bigger model.** Cloud Gemini reads a note for its facts only after every name in it was replaced by a token, estimates a meal from its photo and searches the web.
- **The first half makes the second one safe.** Brain2 can hide your names from the cloud only because the model on the phone learned them first. Every cloud request that carries your text goes through one function, `CloudPayload.seal()`, which swaps names for tokens and blocks the request if anything leaks.
- **We don't trust the model.** A model proposes; code keeps a fact only if its quote is found in your exact words.

**Keep things, then ask.** Home opens on what Brain2 is for; adding and asking happen in **Ask** (the mascot button), where you type, speak or snap, and Brain2 works out what you meant. Tell it something ("Mum's birthday is 3 March") and it keeps it. Ask ("When is Mum's birthday?") and it answers. Tell the phone to do something and it does it. A photo is sorted by Gemini Nano on the phone first: a meal goes on to Gemini for calories, while a receipt or a letter never leaves the phone. Ask is also on the launcher, in Quick Settings, and behind the phone's assist gesture.

Brain2 then brings things back to you. **Brain2 suggests** what's due, what a letter says is coming and the meal you haven't logged, each with one tap: *Remind me*, *Add to calendar*, *Log lunch*. Ask anything and get a cited answer. When you want something done (a reminder, a to-do), Brain2 shows exactly what it will do and waits for you to confirm.

Turn on **Check-ins** and Brain2 also wakes by itself, the way an always-on agent does: it sleeps, wakes for a short run when a timer is due, a note arrives or you answer it, and then sends one nudge, nothing, or a question. The evening before an appointment in a letter, or a week before a repeat prescription is due, a notification asks *Add to calendar?* or *Remind me?*. Its button opens the usual preview, so nothing happens until you confirm. It starts at one nudge a day and only sends more if you act on them, never between 22:00 and 08:00, and drops a nudge if you already did the thing. In the background it uses rules only (Gemini Nano can't run there), so nothing leaves the phone. *You → What check-ins did* lists what's coming up and every time it woke.

Turn on **Think ahead** as well, and Brain2 thinks about each new thing you add, on its own: a reminder, an appointment in a letter, or a note about something coming up. A small agent on **Gemini 4 Hydrogen** looks at it **with your memory at hand**: what the context graph knows about it is put in first, and the agent searches memory itself for what this kind of thing depends on (for a trip: your passport; for a test: what you were told). It decides whether there is one thing you'll probably need to do or know before it that nobody wrote down, and usually decides there's nothing. Examples from the reference phone:
- **Maya's clinic letter:** *"Did the clinic say whether you need to fast before the blood test?"*
- **A flight reminder, with a passport note somewhere else in memory:** *"Your passport expires on 20 January 2027. Have you checked if it meets Portugal's validity requirements for your trip?"* Without memory it only asked about online check-in.
- **Maya's letter, read against the calendar:** *"The letter says Thursday 4 December, but 4 December is Friday. Have you checked with the clinic which day it is?"*

You can also **ask for it in the chat**. *"Is there anything I should sort out before my flight to Lisbon?"* finds the reminder and runs the same agent with your memory: *"Have you checked if your passport is valid long enough for the trip? Your note says your passport expires on 20 January 2027, which is less than six weeks after your flight."* *"Anything I should know before tomorrow?"* runs the look-ahead below right away.

Every evening at 18:00 it also **looks ahead at tomorrow** with **Google Search grounding**: tomorrow's plans and your home town (from memory) are checked against today's weather and news. For example: *"Brighton and Hove bus drivers are striking tomorrow, so you will need alternative transport for your walk on the Downs."* The notification only says *"Worth a look before tomorrow: Walk on the Downs"*. Tapping it opens the finding in Ask with its sources and Google's Search suggestions, as Google requires for grounded answers; it is shown once and then deleted, and never written to the log or the saved chat. Place names and the home town are sent so the search can use them. Names of people and organisations stay hidden, even when they contain the town, and a health appointment is sent only as "An appointment".

The principle: **noticing is the AI's to do on its own; acting needs your tap.** The question comes as a check-in, so it follows the same quiet hours and daily budget, and it is dropped if the reminder is done first. Each request is in *What left this phone*.

**Connect the dots.** A second brain doesn't need to watch your whole life. It needs to remember the small things you tell it, connect them, and ask when something is missing. Each time you write or save a note, the same agent searches memory for earlier pieces that connect with it. Usually it says nothing. When two or more pieces from different days add up to something you haven't said, it asks one gentle question. On the reference phone, three notes on three days gave:

> *"Since you're unhappy with your job, are you thinking of turning your freelance work into a startup or starting something new?"*
> • Monday 23 November: you said you really want to start your own business
> • Wednesday 25 November: you saved an article about how startups are being built
> • Friday 27 November: you said you're unhappy with your current job

It is a guess, so it asks, with **Yes** and **No** on the notification. Your answer is kept as a note, so memory learns it: asked afterwards *"What am I planning to do about my work?"*, Brain2 answered from it. A new piece that sharpens a question still waiting replaces it; one you already answered isn't asked again. It never guesses about health, sexuality, religion, politics or other people's private lives, looks at no more than 12 notes a day, and runs only with Think ahead on.

Brain2 also **controls the phone** when you talk to it: "turn on the flashlight", "set an alarm for 6:30", "what's on my calendar tomorrow?", "text Daniel I'm running late". A router on the phone sends each message to the right agent: device, memory, notes and to-dos, **health**, or general questions.

It also keeps a **private health log**: snap a meal and Gemini estimates its calories and nutrition; steps and active calories come from Health Connect; your profile, goals and history stay on the phone.

Names never leave the phone: the cloud only ever sees text with every name replaced by a token, or no content at all. Notes about health are never sent (unless you turn on *Think ahead*, below, which sends each new item, health ones included, with every name hidden), and you can keep all organising on the phone (**You → Organise notes with cloud Gemini**). The one deliberate exception is a **meal photo**, which you send to Gemini to estimate its calories (only the photo; it's listed in the privacy ledger).

Built for **the Relate by Neo4j Hackathon 2026** (Android). Apache-2.0.


**See it:**
- **APK:** [Releases](https://github.com/pramodthe/brain2/releases/latest) (arm64, Android 12+, needs a phone with Gemini Nano; see [Setup](#setup)).


---

## Contents

- [Why](#why)
- [A tour of the app](#a-tour-of-the-app)
- [Talking to Brain2: five agents, one assistant](#talking-to-brain2-five-agents-one-assistant)
- [Health: meals, movement and goals](#health-meals-movement-and-goals)
- [Cards: the component catalog](#cards-the-component-catalog)
- [Architecture](#architecture): the big picture, one question end to end, the context graph, the ADK agent, the privacy layer
- [Firebase: what it does here, and why](#firebase-what-it-does-here-and-why)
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
> **Brain2 remembers for her — and tells no one.**

Second-brain templates make you the librarian: you file, tag and link every page yourself, and the knowledge just sits there. **Brain2 is the librarian, and the assistant.**

| Second brain | What Brain2 does | How |
|---|---|---|
| **Capture** | Anything, in seconds, with no organising | Text, voice (on-device speech-to-text), share sheet (text, images, PDFs), photos and documents (on-device OCR + Nano with the image) |
| **Organise** | Turns notes into a memory graph automatically | Long-term memory ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file): entities, facts between them and your preferences. A model proposes them; the library keeps a fact only if its quote is found in the note. Queryable in Cypher |
| **Distil** | Knows what's true now and what changed | A changed or corrected fact ends the old one and keeps it as history; Brain2 suggests what a document says is coming |
| **Express** | Answers and acts | Cited answers; health, lab-report and medicine cards (A2UI); reminders and calendar events you confirm; everything audited and undoable |

## A tour of the app

Brain2 has four tabs in a floating bottom bar (**Home · Notes · Health · You**) and a round **mascot button** labelled *Ask* beside it that opens the assistant from anywhere. The mascot is Brain2's face throughout: on Home, in the assistant, and next to every answer.

### Home

- **Greeting and date.**
- **Brain2 remembers for you**: the mascot and one line on what Brain2 does. There's no text box on Home, so it's never mistaken for a chat; typing and asking live in one place, **Ask** (the mascot button).
  - In Ask, type or say anything. Brain2 talks with you and learns what you tell it, answers questions and does phone actions, in one conversation.
  - Add a photo there, and Gemini Nano sorts it on the phone. A meal goes to the health agent; anything else is kept as a note and read on the phone.
- **Brain2 suggests**: up to three things, each with one tap.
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
- **Each message goes to the right agent** (see [below](#talking-to-brain2-five-agents-one-assistant)): phone actions, notes and to-dos, questions about your life, your health, or general questions.
- **Brain2** answers on the left in white cards:
  1. a **cited reply**, where every `[n]` opens the exact note; a health, lab-report or medicine question also gets a card (see the [catalog](#cards-the-component-catalog));
  2. **Looked at**: the notes it used. A meta line says where the answer was made ("Answered on this phone").
- Requests to act ("Remind me to call Daniel tomorrow at 6") get a card that says exactly what will happen. Nothing happens until you confirm; reminders are audited and can be undone, and calendar events open in your calendar app for you to save.
- One conversation that keeps going, saved on this phone (`conversation.json` in Brain2's private files; Android backup is off). Close Brain2 and it is all there when you reopen Ask; scroll up for the past. **⋯ → Clear conversation** removes it, and *Delete everything* does too. Old answers come back with their citations, documents and screens; a reminder or phone command you never confirmed comes back as a one-line record, not live buttons. The model still reads only the last two exchanges, plus your notes.

<br clear="right">

### Talking to Brain2: five agents, one assistant


Every message first goes to a **router** on the phone. Rules decide most messages instantly; Gemini Nano decides only the ones the rules can't place. A message that **tells** Brain2 something instead of asking (*"My name is Pramod, I'm an engineer"*, *"Mum's birthday is 3 March"*, *"Remember that the spare key is under the blue pot"*) is a conversation, not a note. Brain2 replies like a person would, and memory learns it as a source of its own: learned like a note (on the phone if it's about health), but not in your notes. Under the reply, **Added to your memory** lists what memory learned, read back from its graph: *"You are called Pramod"*, *"You work as an engineer"*, *"You want to work at Google"*. Only an explicit request writes a note (*"Add a note to call my parents"*, *"Note: gate code 4590"*). *Undo* deletes that note and everything learned only from it; *I was asking* does the same, then answers it as a question.

What memory may store is **Brain2's ontology** (`assets/memory/brain2-ontology.yaml`): relate-memory's personal ontology (people, places, organisations, plans, likes, health) plus the user's own life: their name, the work they do and its field, where they studied, what interests them, and what they want to become or where they want to work. Without it, "I'm an engineer" had nowhere to go and memory learned nothing from it. Everything else goes to one agent:

**Summarise, rewrite, translate.** With a note pinned, "summarise it", "rewrite this as a polite email to Tom", "make it more formal", "fix the grammar" or "translate it into Spanish" work on the note's exact text, not on facts remembered about it. Adjustments ("more formal", "now in Japanese") apply to what Brain2 just wrote; new pieces (a summary, an email) are made from the note. Text after a colon works too ("translate into French: see you at six"). Gemini Nano writes it on the phone and the card says "Nothing was sent", with Copy. If the text is too long for Nano, the card offers cloud Gemini: names are hidden before it goes and put back on the phone, and it's listed in What left this phone.

The assistant keeps the thread: a follow-up ("What did she pay back?") is searched and answered with the question before it. On a note page, **Ask about this note** pins that note to the conversation (an "Asking about this note" marker appears in the thread; nothing earlier is cleared), so "What did I promise him?" is answered from it first.

| Agent | Handles | Example | Runs on |
|---|---|---|---|
| **Device** | Doing things on the phone | "Turn on the flashlight", "Set an alarm for 6:30", "Text Daniel I'm running late" | Rules, FunctionGemma or Gemini Nano on the phone; cloud Gemini only if you tap for it |
| **Brain2 actions** | Notes and to-dos | "Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced" | Gemini Nano on the phone |
| **Memory** | Questions about your own life | "Why did I turn down the Leeds job?" | Your notes and memory + Gemini Nano (as above) |
| **Health** | Your food, calories, weight, steps and exercise | "I had two slices of pizza for lunch", "How many calories today?", "What should I have for dinner?" | Rules + your health log on the phone; Gemini Nano for open questions; meal estimates by Gemini in the cloud ([below](#health-meals-movement-and-goals)) |
| **General** | Everything else, with two tools | "What time is it in San Francisco?" (the phone's clock), "What's the weather in Lisbon today?" (web search), "Translate good morning into Spanish" | The **clock** answers times and dates anywhere on the phone, with no model. **Web search** (weather, news, scores, opening hours…) is cloud Gemini grounded on Google Search: the card shows exactly what will be searched, names from your notes hidden unless you include them, and you tap Search; the answer links each sentence to its sources and shows Google's Search suggestions. Everything else: Gemini Nano on the phone. It never sees your notes. |

**What the device agent can do: 40 phone tools.**
- **Instant:** flashlight on/off and brighter or dimmer, timer, show alarms, snooze, read the calendar for a day, find free time, battery level, vibrate.
- **The phone itself:** "Find my phone" rings it loudly for 30 seconds, even on silent (tap Stop); ring, vibrate or silent mode; Do Not Disturb, until a time if you say one; the ringtone, alarm and notification volumes; screen brightness and auto-rotate.
- **Maps and settings:** show a place, directions (driving, walking, cycling, transit), Wi-Fi and other settings panels.
- **Media and apps:** play/pause/skip, volume, "Play Coldplay" (in your music app, or Spotify if you say so), open an app by name, take a photo (it becomes a note), record a video.
- **Contacts and sharing:** "What's Tom's number?" (from your contacts, on the phone), copy text or Brain2's last answer, share it through the share sheet, send someone your current location in a text you send.
- **Websites and searches:**
  - "Go to youtube.com", "Open bbc.co.uk in Chrome", "Go to YouTube".
  - "Search YouTube for lo-fi music", "Search Spotify for lo-fi", "Find a kettle on Amazon", "Google flights to Rome". Brain2 opens the results in 17 apps and sites, including YouTube, Spotify, Amazon, eBay, Google, the Play Store and Wikipedia.
  - Shopping stops at the results page: you choose and pay. Brain2 never buys.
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
  - Calls, texts, emails and new contacts open the app **prefilled, and you send**. Brain2 never sends, calls or invites on its own.
- **Model proposes, code verifies.**
  - Models copy phrases ("tomorrow at 1pm"); the phone resolves dates and durations.
  - If something is missing, Brain2 asks one short question instead of guessing ("What time should the alarm ring?"). Your short reply finishes the request.
  - An alarm for a later day becomes a Brain2 reminder, because Android alarms only ring at the next occurrence of a time. The card says so.
- **Permissions only when needed,** with the reason: calendar to add or read events, contacts to find a number, location to share where you are. They are read on the phone and never sent anywhere. If you say no, Brain2 opens the system app instead.
- **Two switches you turn on once in Settings:** Android lets an app change Do Not Disturb and silent mode only with "Do Not Disturb access", and brightness and auto-rotate only with "Modify system settings". The first time, the card explains which one and has an **Open settings** button; Brain2 never turns them on itself.
- **Phone commands stay out of memory.** Their results ("Battery at 100%") are true only for a moment, so they are not saved to memory's chat.
- **Every action is in the Activity log** with what was understood, by which engine, and Undo where possible.

**How a command is understood (cheapest and most private first):**
1. **Rules**: about 100 phrasings for flashlight, timers, alarms, calendar, calls, texts, email, maps, settings, media, music, volumes, sound modes, Do Not Disturb, the screen, battery, contacts, sharing, location, apps, websites and searches. Instant, no model.
2. **FunctionGemma 270M** on LiteRT-LM: Google's function-calling Gemma, in its "Mobile Actions" fine-tune. Optional: see [Setup](#setup).
   - Real on-device function calling for its seven tools.
   - Because its training data contains no "no action" examples, it always calls a tool. So it is never the router; Brain2 only asks it about requests the router already classified as phone actions in its domain.
3. **Gemini Nano** with structured output. Firebase AI Logic doesn't support function calling on-device, so Nano picks one tool and copies the arguments.
4. **Cloud Gemini with native function calling**, only when you tap "Try with Gemini in the cloud". The request is redacted (names become tokens) and listed in the privacy ledger.

"Turn on a light" means the phone's flashlight. Smart-home lights need the Google Home APIs (a Google hub and Matter devices) and are planned for later. The full design and the decisions behind it are in [`spec/agent-architecture.md`](spec/agent-architecture.md).

### Brain2 everywhere

The box isn't only inside the app:

- **Brain2 Home: Brain2 as your home screen.** Turn it on in *You*, then pick it when Android asks. Your launcher becomes:
  - a clock;
  - the box, which **searches your apps as you type** (tap one to open it) and sends anything else to Brain2;
  - **Brain2 suggests**, and a glance at to-dos, food eaten today and what's coming up;
  - a dock of up to five apps (your phone's defaults for calls, messages, camera and browser until you pin your own);
  - **All apps**: swipe up on the dock or tap the grid button. Search them; long-press to add to the dock or see app info.

  The wallpaper shows through a light veil. Turn the switch off to go back to your old home screen. *Preview Brain2 Home* shows it without changing anything.
- **Launcher shortcuts**: long-press Brain2's icon for *Tell Brain2*, *Speak to Brain2* or *Snap a photo*.
- **Home-screen widget**: the box on your launcher, with camera and mic.
- **Quick Settings tile**: pull down, tap *Ask Brain2*, speak. If the phone is locked, it asks you to unlock first.
- **Your digital assistant**: pick Brain2 in *Settings › Default apps › Digital assistant app*, and the phone's assist gesture opens Brain2, already listening.
- **Morning brief** (off until you turn it on in *You*): at 8:00, one notification with what Brain2 suggests today. It is made on the phone, and stays silent when there's nothing to say.
- **Check-ins** (off until you turn it on in *You*): Brain2's always-on loop (see above, and [`spec/agent-v2.md` §3.8](spec/agent-v2.md)). One inbox, one WorkManager worker, timers, and an outbox with quiet hours and a daily budget, in its own small database (`loop.db`).

Brain2 never adds these on its own: *You › Brain2 everywhere* opens Android's own prompt for each one, and you confirm there.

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
- **Then Gemini Nano**, which sees the recognised text *and* the image (the first page of a PDF), fills in the shop or clinic, the total, the printed date and a one-line title. It decides the type only when the rules are unsure.
- **Appointments** a document mentions ("Blood test: Friday 4 December 2026 at 9:15") are found by rules and resolved on the phone.
- **The details are stored in their own table,** and a caption line is added to the note, so the item is findable by meaning and by keywords. People, places and organisations in it join the memory graph as with any note.

**How the agent knows what to retrieve**

A request like "show me the receipt for the kettle" or "find my medical checkup letter" is split into three parts. Rules do the splitting, so there's no model call:

| Part | Example | Used for |
|---|---|---|
| **What** | *receipt* → receipts; *medical checkup letter* → medical letters and prescriptions; *photos*, *voice notes*, *documents* → those kinds | A filter: only items of that type are considered |
| **About** | *kettle*, *Argos*, *Okafor* | Ranking: words found in the item's text, title or shop |
| **When** | *last week*, *in October*, *yesterday*, *last 3 days* | A filter on the printed date (or the day it was kept) |

Within the filter, items are ranked by the content words, by Brain2's hybrid search (meaning, keywords and the memory graph) and by recency. If nothing of that type mentions the words, the type filter is relaxed, so a letter read as "other" is still found.

**What you get back**
- Result cards with a thumbnail, *why this one* ("Receipt · 22 Nov 2026 · mentions “kettle”"), the matching words highlighted, and **Open**.
- If the document mentions a future appointment, a button such as **Add blood test to calendar · 4 Dec, 9:15 am**. It hands the details to the device agent, which shows its usual one-tap card.
- **Answering questions:** "How much was the kettle?" is answered from the receipt by the memory agent.
- **Routing:** find / show me / where's / I need / do I have plus a receipt, letter, scan, photo and similar always go to memory, never to a phone action.

Video isn't supported yet. Gemini Nano on the phone takes a single image, so there's no on-device video understanding; a later version could keep a video with its audio transcript and the text from a few frames.

### Health: meals, movement and goals

Brain2 keeps a private health log next to your memory, and the assistant can talk about it.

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
- Ask a health question and a card from Brain2's A2UI catalogue appears under the answer, with the Health tab's own numbers:

  | Card | Shows | Example question |
  |---|---|---|
  | **HealthToday** | eaten vs target as a ring, what's left, the macro split, steps and movement | "How many calories have I had?" |
  | **MealList** | each meal with its time and calories, and the day's total | "What did I eat yesterday?" |
  | **Macros** | protein, carbs and fat, then fibre, sugar and salt | "How much protein today?" |
  | **HealthWeek** | seven days of calories against the target, average steps, days logged | "How was my week?" |
  | **WeightTrend** | weigh-ins as a line, the latest, and the distance to your goal | "How's my weight?", "I weigh 72 kg" |

- These cards are **laid out on the phone only**, chosen from the kind of question. They're left out of the catalogue menu the cloud layout writer sees, so cloud Gemini never learns a health screen exists (a unit test checks this).

**Blood tests from your lab reports**
- Add a lab report to Documents (a PDF or a photo). Brain2 reads it on the phone: ML Kit finds the text, the lines are put back into table rows by their position on the page, and **rules** (no model) take each test, value, unit and printed reference range. A row without a unit or a range isn't taken as a result.
- **High, low or in range is worked out in code** from the report's own range. The numbers are copied from the page, never written by a model. Common OCR misreads of units ("mlUL" for mIU/L) are corrected.
- Nothing is stored apart from the document: each report is read again when needed, so adding or deleting one shows at once.
- In the assistant, or from **Blood tests** on the Health tab:
  - "Show my blood test results" gives **LabReport**: how many results are high, low and in range, with the ones outside the range first, each with its range and the value last time (↑ or ↓).
  - Tap one, or ask "What's my TSH?", for **LabTest**: the latest value against the lab's range and every earlier report as bars.
  - "Explain my TSH result" (or the button on the card) has **Gemini Nano explain it on the phone**: what the test measures, and that the result is above or below the lab's range. The facts in the prompt come from the report and code. Brain2 says plainly that it doesn't diagnose, and ends with "Ask your doctor what it means for you." Lab results never go to the cloud.
- The sample reports used in the demo are fictional and say so on the page.

**Medicines from your prescriptions**
- Prescriptions and repeat slips in Documents (photo or PDF) are read on the phone. **Rules** take each medicine's name, strength, form, the directions as printed, the quantity and any printed repeat date. A line is a medicine only on a document recognised as a prescription, and only with a form or directions.
- **Code works out the rest:** doses a day from the directions ("one tablet twice daily" is 2; "as directed" stays unknown), and when the supply runs out (date dispensed + quantity ÷ doses a day). "Repeat due" is shown only when the prescription prints one; otherwise it says "runs out about".
- Health has a **Medicines** tile (days left for the next one, a bar per medicine) and page. Each medicine shows its directions in quotes, how much of the supply is left, and **Remind me to order it on …**: a week before it's due, as a Brain2 reminder you confirm.
- In Ask: "what medicines am I on?", "when is my levetiracetam repeat due?". Brain2 only repeats what the prescription says; for questions about a medicine it points to the pharmacist or GP.

**How a meal photo is estimated**
1. The photo is shrunk to 1,024 px. Re-encoding it drops the location and camera data.
2. **Gemini in the cloud** (Firebase AI Logic, `ONLY_IN_CLOUD`, structured output `FoodAnalysis`) names each food, estimates portions and returns kcal with a low–high range, protein, carbs, fat, fibre, sugars, sodium and a one-line note.
   - Only the photo and a fixed prompt are sent: never your profile, weight, goals or history.
   - Every request is in the privacy ledger.
3. **Gemini Nano on the phone** is the fallback when the cloud isn't reachable.
4. **Code checks the estimate** before you see it:
   - the total must match the items;
   - protein, carbs and fat must add up to the calories (if not, the estimate is marked low confidence);
   - the range must contain the estimate;
   - absurd values are clamped.
5. You choose how much you ate (¼ to 2×) and which meal, then tap **Log**. Nothing is logged before that. The card also says how the meal fits your day ("After this, about 640 kcal left").

**Talking about it**
- **Logging and totals are answered by code** from your log: "How many calories have I had today?", "Did I hit my step goal this week?", "How much protein yesterday?", "Have I lost any weight?".
- **Open questions go to Gemini Nano on the phone** with a health context built from your log: "What should I have for dinner?", "How's my diet this week?".
  - The context holds your profile, target, today's meals and macros, the last 7 days, steps and the weight trend. Every number is computed in code.
  - It never goes to the cloud.
  - The prompt rules out medical advice, diagnoses and extreme diets.
- Questions that name a person ("What did Priya eat at the party?") or ask about your past ("When did I last go to the gym?") stay with the memory agent.

Estimates are for everyday tracking, not medical advice. Photo estimates can be 20–40% off, which is why every meal shows a range.

### Memory: the graph, and a Cypher browser

The Memory screen opens on **Graph**: relate-memory's own memory graph viewer, styled like the rest of Brain2. People, places and things are linked by the facts about them. Tap one to see what memory knows and the exact words each fact came from (a note by its name, a chat by its date), with changed facts kept as history. Search, filter by kind or topic, and step the **timeline** back to see memory as it was after an earlier note. It runs offline in a WebView with network loads blocked.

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
- **What left this phone**: the privacy ledger (below), **To-dos and activity** (reminders Brain2 set and every action, with undo), and the **Memory graph**.
- **On this phone**: the status of each model (Gemini Nano, EmbeddingGemma, speech to text, ML Kit text recognition, cloud Gemini) and of the pipeline.
- **Delete everything**: type DELETE to confirm. Notes, memories and the ledger are wiped; models are kept.

<br clear="right">

### The privacy ledger


Every request that *could* reach the cloud is listed with its exact payload, its route (stayed on the phone, sent redacted, or blocked), its size and the model. The headline **"Unredacted text sent: N characters"** is recomputed from every sent payload. It counts:

- names of **people, places, organisations and health items** Brain2 knows *today* (so it also catches a name learned after a request was sent);
- phone numbers, emails, addresses, postcodes, card and ID numbers.

Generic "things" Brain2 learned later (a sofa, a kettle) are not counted, because they don't identify anyone.

<br clear="right">

## Cards: the component catalog

Answers come with a card when a card shows it better: a person, how two people are connected, what you still need to do, what you spent, what happened last week, why you decided something, and health, lab-report and medicine answers. A request to do something gets an editable form: *"Remind me to call Priya tomorrow at 6pm"*, *"Plan dinner with Priya on Friday"*, *"Log £12.50 for lunch"*, *"Make a note that…"*. Nothing happens until you tap the form's button.

How a card is made (generative UI, R30):

1. **Gather, on the phone.** `Gatherer` collects the records the question could need, from memory's graph (people, facts with your own words and the note each came from) and Brain2's records (to-dos, receipts, notes).
2. **Lay out at once, on the phone.** A default card appears straight away.
3. **Write, in the cloud.** Gemini 4 Hydrogen sees only the data's *shape* (paths, kinds, counts), with names hidden as tokens, and writes which components show which records, e.g. `who = PersonHeader(d.person)`. It never writes a value: the phone fills every name, number and quote. The request is in *What left this phone* as "genui".
4. **Check.** `Gate` refuses any component that isn't listed or doesn't accept that data, with one repair round. Health, lab and medicine cards are never offered to the writer.

A card is sent as **A2UI v0.9** messages and rendered natively by Jetpack `androidx.a2ui` with Brain2's own Compose catalog (`Brain2Catalog`, id `https://kept.app/a2ui/catalogs/brain2/v2`). Each component takes one `data` binding and an optional `title`. The footnote under a card says who laid it out. In debug builds, `--ez catalog_tour true` shows all 29 components in Ask, filled from the phone's data.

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

Brain2 is one Android app with no server of its own. Everything it knows lives in two files on the phone: a Room database (notes, documents, to-dos, the health log, the privacy ledger) and a **context graph** (`memory.rl`, an embedded graph database). The only things that leave the phone are model requests, and every one of them passes through one privacy layer first.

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
    ASK["Ask<br/>text or voice"] --> RT{"Router<br/>rules, then Gemini Nano"}
    RT -->|memory| MA["Memory agent<br/>Google ADK + relate-memory"]
    RT -->|find a document| DOC["Document finder<br/>typed fields + hybrid search"]
    RT -->|phone action| DEV["Device agent<br/>rules · FunctionGemma · Nano<br/>validator · tiers · undo"]
    RT -->|health| HL["Health agent<br/>code + Gemini Nano"]
    RT -->|general| GEN["General agent<br/>clock · Gemini Nano"]
    CG <--> MA
    MA -.->|nothing found| NOTES["Notes search<br/>answers on the phone"]
    subgraph PRIV["Privacy layer: the only way out"]
      SEAL["CloudPayload.seal / PrivateModel<br/>names → tokens · health lines dropped · leak checks"]
      LED[("Privacy ledger<br/>every request, word for word")]
    end
    SYNC -->|ordinary part| SEAL
    MA --> SEAL
    SEAL --> LED
    NANO["Gemini Nano<br/>(AICore)"]
    SYNC -->|health part, names| NANO
    HL --> NANO
    GEN --> NANO
  end
  SEAL -->|"text with names as tokens"| FB["Firebase AI Logic<br/>cloud Gemini · App Check"]
  FB -->|"answer with tokens; names put back on the phone"| SEAL
  RC["Firebase Remote Config<br/>model names, tuning"] -.-> Phone
```

### How one question is answered

```mermaid
sequenceDiagram
  autonumber
  participant U as You
  participant R as Router (phone)
  participant M as Memory agent (phone)
  participant P as PrivateModel (phone)
  participant F as Firebase AI Logic
  participant G as Cloud Gemini
  U->>R: "How much does Jonah owe me?"
  R->>M: a memory question (rules)
  M->>M: Gemini Nano checks the names in it<br/>closest matches from health notes? → answer on the phone instead
  M->>P: ADK request: question + what memory recalled + last 6 turns + memory tools
  P->>P: names → [PERSON_4] … · health lines dropped · leak checks · ledger entry
  P->>F: sealed request (App Check token)
  F->>G: generateContent
  G-->>P: answer or a tool call, with tokens
  P-->>M: names put back
  M->>M: tool calls run on the phone graph (at most 3 rounds)
  M-->>U: "Jonah owes you £60 … pay you back on the 28th" (cloud · names hidden)
```

### The context graph: every note is a source

Brain2's long-term memory is [relate-memory](https://github.com/pramodthe/relate-memory) 0.2.0, the author's open-source memory library, on an embedded Relate graph file (`memory.rl`, Cypher), built for Android arm64.

- **Sources.** Every note and document is a *source* (`addSource`): searchable at once, then learned one part at a time (`learnSource`). Calendar events and starred contacts are sources too, each behind a switch in Settings (off by default). A `Connector` interface (`memory/sources/`) adds more; Gmail is the interface only so far.
- **Facts quote their words.** A model proposes entities, facts and preferences; the library keeps a fact only if its evidence quote is found in the source's exact words. Each fact links to the source it came from.
- **Memory follows your notes.** Editing a note forgets what its old text taught and learns the new text; a fact it had ended becomes current again. Deleting a note forgets only its facts (what something else also said stays). A source with an author (an email from Anna) never changes *your* facts or preferences. These six behaviours are checked on the phone by `SourceEvidenceTest`.
- **Where learning runs.** A health source is learned by Gemini Nano on the phone. Any other part is learned by cloud Gemini after the phone has hidden every name in it. Learning runs in a WorkManager job and while Brain2 is on screen (Gemini Nano only runs in the foreground).
- **The graph screen** is relate-memory's own viewer (`graphHtml`) in a WebView with network loads blocked, restyled to Brain2's look from outside the library (`GraphSkin`).

### Ask's memory agent: Google ADK + relate-memory

The memory agent (`memory/adk/AdkMemoryAgent.kt`) is a **Google ADK for Kotlin** `LlmAgent` built from relate-memory's ADK memory service (`RelateMemoryService`):

| Piece | What it does |
|---|---|
| Recall | ADK's `PreloadMemoryTool`: the 10 closest memories (facts, preferences, past answers, source parts, each named) go into the request before any tool call |
| Tools | relate-memory's (`search_memory`, `get_entity_relations`, `get_entity_mentions`, `find_entities`, `get_preference_history`) and Brain2's `find_documents` (typed, read-only; medical letters and prescriptions left out) |
| Limits | a model wrapper applies them to every request: the last 6 chat turns, at most 3 rounds of tool calls, little "thinking" (ADK ignores requests changed in a callback, so they can't live there) |
| Privacy | `PrivateModel` around ADK's Firebase model: every part sealed, health lines dropped, each request in the ledger, names put back in the answer and in tool arguments, a lighter model when the usual one is overloaded |
| Learning | `remember()` saves the turn and a reasoning trace (for 👍/👎); it learns facts from the turn only when the message tells something ("I moved to Osaka"), not from a plain question |

**When the cloud can't help, the phone answers.** If the closest matches are health notes (which the cloud never sees), or the cloud agent finds nothing, Ask answers from the notes on the phone instead: a hybrid search (vectors + full text + graph) over note pieces, answered with `[n]` citations. Health questions, and everything when cloud use is switched off, go to Gemini Nano.

Typical answers take **8–12 s** on the reference phone; sealing a request takes under a second.

### The privacy layer

- **One door out.** Cloud-capable calls accept only a `CloudPayload`, whose constructor is private; `CloudPayload.seal()` is the only way to make one. The ADK agent's requests go through `PrivateModel`, which seals every part the same way.
- **Which names are hidden.** Every person, place, organisation and health item in the graph, plus every name found in your words (Gemini Nano lists them on the phone, and a rule adds capitalised words it missed). Names are tidied first ("Called Daniel" is Daniel; "Desk lamp" is not a name), and each distinctive part of a name is hidden too ("Carol" of "Aunt Carol").
- **Health stays on the phone.** `HealthGuard` drops every line that came from a health note, has a health word, names something only health notes mention, or is a preference filed under health.
- **Leak checks block, not warn.** Before sending: no known name or name part (A1), no phone number, email, address or card number (A3), a size cap (A4). If one fails, the request is not sent and the ledger records it as stopped.
- **The ledger.** Every request is recorded with its route and its exact payload, and **You → What left this phone** shows it. Its headline rechecks everything ever sent against every name Brain2 knows today (see the [honest limits](#privacy-model-and-honest-limits)).

### Running on a phone

- **Gemini Nano runs only while Brain2 is on screen** (AICore rejects background use), so learning that needs it (names for a cloud request, health sources) moves forward while Brain2 is open; the WorkManager job does the rest.
- **The pipeline is durable:** notes are saved first, then processed by a Room job queue that survives process death and pauses when Nano's rate limit is hit.
- **arm64-v8a only:** Gemini Nano's native libraries are built for it (this also halves the APK).

Specs: [`spec/requirements.md`](spec/requirements.md) · [`spec/design.md`](spec/design.md) · [`spec/agent-architecture.md`](spec/agent-architecture.md) · [`spec/agent-v2.md`](spec/agent-v2.md) (the context graph and the ADK agent).

## Firebase: what it does here, and why

### Why Firebase

Brain2 had two hard requirements: **your raw words must stay on the phone**, and **some answers need a bigger model than the phone has**. Firebase AI Logic is the piece that makes both true in one app:

- **One SDK, two models, chosen per call.** Firebase AI Logic's hybrid inference (`firebase-ai` + `firebase-ai-ondevice`) runs the same kind of request on **Gemini Nano on the phone** (through AICore) or on **cloud Gemini**, chosen per call with `InferenceMode`. Brain2's privacy rule maps straight onto it: raw text is `ONLY_ON_DEVICE`, sealed text is `ONLY_IN_CLOUD`, answers over redacted pieces are `PREFER_ON_DEVICE`.
- **No server to run, and nothing of yours stored on one.** The app calls Gemini through Firebase directly; there is no Brain2 backend holding keys or data. What reaches Google is only the sealed request, and the ledger shows each one.
- **Only the real app can call.** App Check attests each request (the debug provider in this hackathon build, which the rules allow).
- **Fix things without an update.** Remote Config switches the cloud models live (the free tier's `gemini-3.8-flash` is sometimes overloaded; the fallback `gemini-3.5-flash-lite` takes over) and tunes search, with a real-time listener.
- **The agent framework speaks Firebase too.** Google ADK's Firebase model runs the memory agent on the same Firebase AI Logic instance, so App Check, Remote Config and the privacy wrapper apply to the agent as well.

### What each Firebase product does

| Firebase product | What Brain2 uses it for | Why |
|---|---|---|
| **AI Logic** (Gemini Developer API backend) | Every model call: Gemini Nano on the phone and cloud Gemini (`gemini-3.8-flash`, fallback `gemini-3.5-flash-lite`), structured output (`@Generable`), function calling and Google Search grounding on tap | Hybrid inference behind one API; no server |
| **AI Logic on-device** (`firebase-ai-ondevice`) | Names, health, routing, phone commands, general questions, receipts, extraction of health notes | Raw words never leave the phone |
| **App Check** | Attests the app on every AI Logic request | Only Brain2 can spend Brain2's quota |
| **Remote Config** | `memory_cloud_model`, `cloud_model_name`, `cloud_fallback_model`, `ondevice_model_option`, `ask_context_chars`, `ranker_weights` | Change models and tuning live, during judging too |
| **Authentication** (anonymous) | A per-install identity, no account, no personal data | Config and quotas per install, without sign-up |
| *Not used* | Firestore, Storage, Analytics, Crashlytics | Nothing of yours is stored off the phone, and nothing tracks you |

### How Firebase AI Logic hybrid inference is used

Every model call goes through Firebase AI Logic with an explicit `InferenceMode`. **Rule: raw text → `ONLY_ON_DEVICE`; anything that may reach the cloud is sealed first, or carries no personal content at all.**

| Task | Input | Route | Output |
|---|---|---|---|
| Memory: list the names in a new source part or question | raw text | `ONLY_ON_DEVICE` | `SpottedNames` (`@Generable`) |
| Memory: learn a part of a note or document | the part with every name replaced by a token | `ONLY_IN_CLOUD` (`gemini-3.8-flash`, lowest thinking level) | entities, facts, preferences as JSON; names put back on the phone |
| Memory: learn a part of a health note, or with cloud organising off | raw text | `ONLY_ON_DEVICE` | `MemExtraction` (`@Generable`) |
| **Memory agent** (Ask) | the question, what memory recalled, the last 6 turns and tool results, all sealed by `PrivateModel` | `ONLY_IN_CLOUD` through ADK's Firebase model, up to 3 tool rounds | answer; names put back on the phone |
| Memory agent on the phone (cloud off, health, or the cloud failed) | raw question + memory | `ONLY_ON_DEVICE` | text |
| Answer from the notes (when memory finds nothing) | **redacted** numbered pieces of your notes | `PREFER_ON_DEVICE` (on the phone for health notes) | text with `[n]` citations |
| Structure a receipt photo | OCR text + **bitmap** | `ONLY_ON_DEVICE` | `ReceiptFields` |
| Parse a question | raw question | `ONLY_ON_DEVICE` | `ParsedQuery` |
| **Route a message** (only when rules can't) | raw message | `ONLY_ON_DEVICE` | `RouteDecision`: device / memory / health / general |
| **Understand a phone command** | raw request | `ONLY_ON_DEVICE` | `DeviceIntent` (structured output stands in for function calling, which isn't supported on-device) → validated on the phone |
| **Phone command, cloud fallback** (on tap) | **redacted** request + `FunctionDeclaration`s | `ONLY_IN_CLOUD` | a native function call, arguments restored and validated on the phone |
| **General question** | raw message (+ the last two exchanges) | `ONLY_ON_DEVICE` | text |
| **Web search** (on tap) | **redacted** question + the date and your time zone; `Tool.googleSearch()` | `ONLY_IN_CLOUD` | text grounded on Google Search, with sources; names restored on the phone |
| **Estimate a meal photo** | the **photo only** (downscaled, no location data) + a fixed prompt | `ONLY_IN_CLOUD`, Nano `ONLY_ON_DEVICE` as fallback | `FoodAnalysis` → checked on the phone |
| **Estimate a typed meal** | **redacted** description | `ONLY_IN_CLOUD`, Nano as fallback | `FoodAnalysis` |
| **Health question** | your health log, summarised in code | `ONLY_ON_DEVICE` | text |

Every answer shows where it was made (**Answered on this phone** / **cloud Gemini, names hidden**), from `response.inferenceSource`.

Alongside Firebase AI Logic, phone commands can also use **FunctionGemma 270M** on Google's LiteRT-LM runtime (on-device, optional): Gemini Nano on Android has no function calling, so this gives Brain2 real on-device function calling for the most common phone actions.

## Design system

The UI is native Jetpack Compose with one set of tokens (`core/ui/Theme.kt`), shared by the app screens and the generated-screen catalog:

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

Measured on a realme GT 7 Pro (Snapdragon 8 Elite, Gemini Nano 4 Fast via `STABLE`). Golden set: [`testdata/maya`](testdata/maya) — 40 notes, 25 questions, 10 action requests, 5 receipts, 23 gold relationships. Details: [`bench/results`](bench/results).

**This branch replaced Brain2's own extraction, context graph and screen writer with relate-memory.** The rows marked † were measured on that earlier pipeline (branch `main`) and are kept as its record; they do not describe this branch. Memory extraction here was measured on a 28-message gold set: **0.90** facts F1 with cloud Gemini and names hidden, **0.37** with Gemini Nano alone.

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
- Answer quality (B3) is the weakest area. Gemini Nano sometimes misreads a completed promise as open; Brain2 now catches that one on the device.
- Relationship recall misses facts that need reasoning across sentences.
- The deterministic supersession and trace rules were checked pair by pair, and every false link found was turned into a unit test.
- The benchmarks and the first real Reflect also found privacy bugs. Those were **blocked by our own assertions before anything was sent**. One later leak was not, and is described below.
- B14's main set was used to find and fix phrasing gaps (run 1: 87%). The held-out set was written before the fixes and never tuned on. In run 3 one held-out phrase went to the memory agent, because Gemini Nano's routing differs between runs. After the `save` route was added (25 Nov), the first rerun scored 53/54: Nano filed "Book a haircut…" as something to keep. Requests and questions are now never kept (Nano is asked again without that option), and run 4 scored 54/54.
- The health rules added on 23 Nov read four B14 calendar and contact phrases as food to log. A check before run 3 caught it; it is fixed and covered by tests. See [`bench/results/agent/b14.md`](bench/results/agent/b14.md).
- **A real Reflect payload leaked a first name.** On 25 Nov we read the outline sent that day: the graph knew "Aunt Carol", but a fact said just "Carol", and the redactor only matched whole names. The same outline also carried a shop name from a receipt ("Waitrose") and a café name the graph never learned. The assertions passed because they checked whole names too. Now every distinctive part of a known name is hidden and checked, shop names from documents and other capitalised names in the outline become tokens, and leaving out health also leaves out facts that mention a known health item or involve a doctor. Unit tests cover each case with different names, and the ledger metric now counts name parts too, which is why it shows 10 characters for the earlier runs. Still a limit: a line can hint at something sensitive without naming it ("driving is not permitted").
- The ledger metric counts identifying names (people, places, organisations, health items) and their distinctive parts, plus PII patterns. An earlier version also counted generic things learned later, such as "sofa" and "£950"; those appeared in one redacted Reflect outline sent before they became known entities. They identify no one, so they are no longer counted.

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the ledger. Backups are disabled. *Delete everything* wipes it all.
- **Can leave the phone (redacted, with consent where it carries content):**
  - answer fallback over redacted sources;
  - a **meal photo** when you log a meal from a photo (your choice, no consent step: a plate identifies no one). Only the photo goes, never your profile, weight, goals or food history;
  - a typed meal description, redacted;
  - the text of an ordinary note, for memory's fact extraction, **with every name replaced by a token**: Gemini Nano lists the names in the note on the phone, a rule adds capitalised words it missed, and a note the phone can't check is not sent. Turn this off in **You** to organise everything on the phone (less accurately: 0.37 against 0.90 facts F1 on a 28-message gold set).
- **Never leaves the phone:** your health profile, goals, food log, weight, steps and Health Connect data. Health questions are answered by code or by Gemini Nano on the phone. A note that mentions health (a wide word list, plus medical and prescription documents) is organised by Gemini Nano only.
- **Checkable:** the [privacy ledger](#the-privacy-ledger) shows every payload, exactly as sent.
- **What we don't claim:** anonymity of topic. The cloud can learn that *someone* asked about spending. Redaction relies on names Brain2 knows.
- **Free-tier quota:** cloud extraction can hit the Gemini API's per-minute limit. The queue then rests and carries on later.
- **No medical claims.** Brain2 records what you wrote; it does not interpret health information.
- **The ledger's recheck is strict, and finds older leaks.** It rechecks every payload ever sent against every name Brain2 knows *today*. On the reference phone it finds 419 characters, all in requests sent before memory had learned those names (lower-case places from Maya's notes such as "seafront" and "old boathouse", learned later); the requests sent after the 30 Nov fixes contain none. Until 30 Nov this headline was computed on the main thread and never finished, so it showed 0.
- **Answers vary.** The same question can be answered by cloud Gemini in one run and fall back to the notes in another; the fallback runs on Gemini Nano, which can cite the wrong note (seen once on 30 Nov: "What do I need to do for Mum's 60th?" answered with an invoice note). Names learned from a sentence's opening verb ("Lent Jonah") still appear as extra people in the graph.

## Setup

Requirements:
- an Android phone on the [Gemini Nano device list](https://developer.android.com/ai/gemini-nano), with a **locked bootloader** and AICore installed (Android 12+, minSdk 31);
- JDK 21;
- the Android SDK (compileSdk 37.2). Android Studio is optional.

```bash
git clone https://github.com/pramodthe/brain2.git && cd Brain2
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # your SDK path
./gradlew :app:installDebug
```

Brain2's memory library has no Maven package yet, so it is built from its own repository, expected next to this one:

```bash
git clone https://github.com/pramodthe/relate-memory ../learn_neo4j   # or anywhere: set relateMemory.dir=<path>/kotlin in local.properties
(cd ../learn_neo4j/kotlin && scripts/build-relate-android.sh)          # once, about 10 minutes: NDK r30, rustup and cargo-ndk
```

**Release build:** `./gradlew :app:assembleRelease` gives `app/build/outputs/apk/release/app-release.apk`. It is signed with your own key when a `keystore.properties` file sits at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed), otherwise with the debug key, which is fine for installing and judging but not for a store. Release builds ignore the `adb` test hooks (adding notes, loading the demo, benchmarks) unless they come from Brain2's own screens.

1. **On-device only (no Firebase project):** works out of the box.
   - Open Brain2. Onboarding checks Gemini Nano (downloading it if needed) and downloads EmbeddingGemma (184 MB, from Google's MediaPipe model storage, SHA-256 verified).
   - Optionally, tap **Try it with Maya's notes** on the welcome screen (or You → The AI on this phone → **Load Maya's demo memory**).
   - For documents and health records, add Maya's synthetic documents from [`testdata/maya/documents`](testdata/maya/documents) (a clinic letter, lab reports, prescriptions, receipts) in **Documents → Add document**.
   - Without the cloud, notes are organised by Gemini Nano alone.
2. **With cloud features (cloud organising with names hidden, meal photos, web search, cloud fallback, Remote Config):**
   - Create a Firebase project and add an Android app with package `app.brain2`.
   - Enable **Firebase AI Logic** (Gemini Developer API), **App Check** and **Remote Config**.
   - Put `google-services.json` in `app/` (it is git-ignored) and rebuild.
   - Register the App Check debug token printed in Logcat (`DebugAppCheckProvider`) in the console.
3. **Optional: FunctionGemma for phone actions.** The model is gated on Hugging Face (Gemma terms), so Brain2 can't download it for you. Phone actions work without it.
   - Accept the terms on [litert-community/functiongemma-270m-ft-mobile-actions](https://huggingface.co/litert-community/functiongemma-270m-ft-mobile-actions).
   - Download `mobile_actions_q8_ekv1024.litertlm` (about 290 MB).
   - Add it to the phone in one of two ways:
     - Brain2 → **You → Add the FunctionGemma model**; or
     - `adb push mobile_actions_q8_ekv1024.litertlm /sdcard/Android/data/app.brain2/files/models/`.
4. **Tests:** `./gradlew :app:testDebugUnitTest` runs 251 JVM tests:
   - health: calorie targets and the safe floor, the meal-estimate checks, health message rules and routing;
   - document reading and typed retrieval;
   - device rules, the device validator and router rules;
   - the brief, redaction, the names to hide, the answer verifier, dates;
   - memory: name spotting, restoring names in the note's own spelling, health-note rules, the graph browser's model and read-only check.
5. **Launch shortcuts** (useful for demos and benchmarks):

   | Command | Does |
   |---|---|
   | `adb shell am start -n app.brain2/.MainActivity --es ask "'Who is Priya?'"` | Opens the assistant and asks |
   | `adb shell am start -n app.brain2/.MainActivity --es screen ledger` | Opens a screen (`ask`, `notes`, `memory`, `settings`, `ledger`, `actions`…) |
   | `adb shell am start -n app.brain2/.MainActivity --es spike b14` | Phone actions and routing benchmark (also `b16` for documents) |

   Or use Home → ⋯ → *Model lab*.

The debug build is arm64-v8a only (Brain2 needs a Gemini Nano phone, and Relate is built for arm64).

## Project layout

```
app/src/main/java/app/brain2/        packaged by feature; core/ knows no feature (CoreImportsTest checks it)
  AppGraph.kt            wiring: database, queue, models, memory
  MainActivity.kt        navigation, launch shortcuts
  core/ai/               AiClient: Gemini Nano and cloud Gemini through Firebase AI Logic (building blocks only),
                         ModelPolicy, fillPrompt, ModelDownloader
  core/data/             the Room database: notes, to-dos, audit log, ledger, health log
  core/privacy/          Redactor, PII scanner, CloudPayload.seal, CloudScope (the names to hide), HealthWords
  core/time/             DateResolver, WorldClock
  core/ui/               Theme (tokens), Pages, Components, Highlight
  agent/                 Router (+ RouterModel), Reminders
  agent/tasks/           the Brain2-action agent: notes and to-dos (allowlist, dates, audit, undo)
  agent/general/         GeneralAgent: the clock and web search
  agent/device/          phone actions: DeviceTools (registry, tiers), DeviceRules, DeviceValidator, DeviceExecutor,
                         DeviceAgent, FunctionGemma (LiteRT-LM)
  memory/                relate-memory: the one memory file, Brain2ChatModel (Gemini Nano, or cloud Gemini with names
                         hidden, through MemoryModels), MemoryAgent (cloud on ADK, or Nano on the phone), Cypher queries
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
                         HealthRules, HealthContext (the log for Nano), lab-report and prescription parsers;
                         ui/ (the Health screen, the meal card, the health answer card)
  graph/                 the Memory screen: MemoryViewer (relate-memory's graph viewer) + GraphSkin (Brain2's look for it),
                         MemoryScreens (Cypher), GraphExplorer (Neo4j-style explorer)
  genui/                 A2UI: compile, the catalog and surface host (Brain2A2ui), health / lab / medicine surfaces, the brief
  home/                  Home, the bottom bar, the mascot
  settings/              You: settings, privacy, the activity log
  demo/                  Maya's demo memory
  launcher/              Brain2 Home (the optional launcher)
Each feature keeps its prompts, answer schema and model calls in one *Model.kt next to its code.
app/src/debug/           adb test hooks (DebugHooks), memory checks, the catalogue tour, the benchmarks and model lab
docs/                    how a note becomes memory, what memory may store
bench/results/           benchmark reports
spec/                    requirements, design, tasks
testdata/maya/           the synthetic golden set
```

## Status

| Area | State |
|---|---|
| Capture, durable pipeline, memory extraction (cloud with names hidden, or on the phone), memory graph, suggestions from documents | Working on the reference device |
| Assistant with cited answers, cards, agent, reminders, privacy ledger | Working on the reference device |
| Router + device agent (40 phone tools, several steps per message, three tiers, undo) + general agent + voice input | Working on the reference device (FunctionGemma path built; needs the model file to run) |
| Health: profile and goals, meals from a photo (Gemini in the cloud, Nano fallback) or words, Health Connect + step counter, weight, health agent | Working on the reference device; photo estimates not yet benchmarked |
| UI v3: Home, Notes, note page, assistant, Cypher graph browser (expand / collapse / hide, ring actions, live layout, node and relationship details), You | Working on the reference device |
| Firebase: AI Logic (Gemini Developer API), App Check (debug provider with a registered token), Remote Config, Anonymous Auth | Working on the project in `app/google-services.json` |
| Cloud model | Remote Config selects `gemini-3.5-flash-lite`, with automatic fallback on overload |
| Removed in the relate-memory rewrite | Reflect, Deep look, the person page and people list, the review screen, answer screens written by cloud Gemini (person, path, timeline, promise, money and decision cards, and the reminder / event / note / expense forms), to-dos and decisions extracted from notes |
| Context graph | Built on [relate-memory](https://github.com/pramodthe/relate-memory) 0.2.0 sources: every note and document is a source, learned a part at a time (health ones on the phone only); editing a note updates what memory knows, deleting it forgets only its facts. Calendar and starred contacts behind Settings switches. Spec: [`spec/agent-v2.md`](spec/agent-v2.md) |
| Ask's memory agent | Google ADK for Kotlin with relate-memory's ADK memory service; every request sealed (names as tokens, health left out); typical answers 8–12 s on the reference phone; questions whose answer is in a health note are answered on the phone from the notes |
| Think ahead | Working on the reference device. Gemini 4 Hydrogen (Firebase AI Logic, no billing needed) thinks with the context graph (preloaded, plus up to 3 memory searches) and asks a question only when it finds one, e.g. a passport expiring before a trip or a letter's wrong weekday. The evening look-ahead uses Google Search grounding, with sources and Search suggestions shown in Ask. Names of people are hidden in every request |
| Check-ins (always-on loop) | Working on the reference device: woke by itself with Brain2 in the background, posted one merged nudge, its button opened the preview, *Not now* and the budget recorded; 30 days of Maya replayed with a fake clock (B15.7) |
| Not done | Plans that mix agents or need a model to plan them ("plan dinner and remind me to buy flowers"); connectors to outside tools (MCP); smart-home lights; background check-ins that use a model (today they use rules only), money-owed follow-ups, and medicine-dose and fall watches (agent-v2.md §3.3–3.6); adding or re-typing an edge by hand |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Libraries:
  - Firebase AI Logic;
  - [relate-memory](https://github.com/pramodthe/relate-memory) (the author's own agent-memory library) on Relate 1.4.0, an embedded graph database, built from source for Android (see relate-memory's `kotlin/scripts/build-relate-android.sh`);
  - Jetpack A2UI (`androidx.a2ui`), Jetpack Compose / Material 3, Room, WorkManager;
  - MediaPipe Tasks Text (EmbeddingGemma), ML Kit Text Recognition, kotlinx.serialization;
  - LiteRT-LM (`com.google.ai.edge.litertlm`) for FunctionGemma. The model itself is not bundled: it is subject to the Gemma Terms of Use and added by the user.
- Font: Inter (SIL Open Font License 1.1), bundled in `app/src/main/res/font`.
- The mascot (`app/src/main/res/drawable-nodpi/mascot.png`) was created by the author with an AI image generator. It is also the app icon (`app/src/main/res/drawable/ic_launcher_*.xml`, `docs/logo/brain2-logo.png`), placed on the assistant gradient. The source files are kept out of the repository.
- Design references: the graph explorer follows the Neo4j Browser and FalkorDB Browser conventions (start from a node, expand neighbours, the ring of node actions, captioned nodes, labelled relationships, label overview with counts); the GenUI writer follows the "writer + gate" approach described by the OpenUI Sports project; the catalog started from the A2UI / Lynx GenUI catalogs.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`.

## License

Apache License 2.0 — see [LICENSE](LICENSE). EmbeddingGemma is downloaded at runtime and is subject to the Gemma Terms of Use.
