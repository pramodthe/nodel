# Nodel's benchmarks: what improved, and how we know

Everything here was measured on one phone, a realme GT 7 Pro (Snapdragon 8 Elite), with every model running on it and
nothing sent anywhere. Each number below links to a report with its method, its caveats and every run's raw output.

In early December Nodel ran a 4B model (Qwen3.5-4B) through a vendor SDK, with Google's on-device models for text
recognition, image labels and speech. It now runs five small Liquid AI models inside the app (llama.cpp on the NPU),
plus GLiNER2.5 base for names, and keeps the user's health records, money, personal details (ID numbers, codes,
contact details), and plans and promises as typed parts of its memory graph, checked by Relate. The tables compare the first measurement of each ability with the latest.

## At a glance

| Ability | First measured | Now | Report |
|---|---|---|---|
| **Ask: Maya's 25 questions** about her life (key points in the answer) | 53% | **95%** (85–98% over the last nine runs) | [memory/maya-questions](bench/results/memory/maya-questions.md) |
| **Health questions** on her lab reports and prescriptions | 45%, 1 of 5 "not recorded" right | **100%, 5 of 5**; held out: 12/12, 4 of 4 | [health](bench/results/health/health.md) |
| **Finance questions**: spending, bills, income, debts both ways, savings | 60%, 5 of 5 | **100%, 5 of 5**; two held-out sets, run once: 83% and 96%, now 100% on all three | [finance](bench/results/finance/finance.md) |
| **Personal details**: ID numbers, passwords and codes, contact details, expiry dates | 68%, 4 of 5 | **100%, 5 of 5**; two held-out sets, run once: 92% and 83%, now 100% on all three | [personal](bench/results/personal/personal.md) |
| **Plans and promises**: when, what's on, who promised what, from Plans' graph | 67% (from the notes) | **89%**; held out, run once: 71% → 71% | [plans](bench/results/plans/plans.md) |
| **What you asked Nodel to do**: calls and texts it opened, alarms, events, from Actions' graph (synthetic history) | 2% (from the notes) | **100%**, 4 of 4 "not in the history"; held out, run once: 21% → 83% | [actions](bench/results/actions/actions.md) |
| **Notes answers LFM3 writes** that state something false (read against Maya's notes) | 19 of 28 | **10 of 28**, no key point lost (sentences added on with "also" left out); held out, run once: 83% of key points | [notes-add-ons](bench/results/memory/notes-add-ons.md) |
| **Agents' replies**: the answer in the first sentence / rewritten replies that state something false | 112/120 / 8 of 62 | **115/120 / 0 of 29** (longest reply 122 → 47 words) | [agent replies](bench/results/agent/agent-replies.md) |
| **Questions that need two agents** ("What's Rosa's number, and how much did I pay her?"): both agents / key points | 0 of 15 / — | **12 of 15 / 93%** (all points in 13 of 15), nothing false; held out: 0 → 5 of 5 | [router](bench/results/agent/router.md) |
| **Which agent answers** a question for one agent (244 labelled messages; 45 held out) | 213/229; held out 34/40 | **214/229; held out 36/40** | [router](bench/results/agent/router.md) |
| **Mixed questions held out** (30, run once before and after fixing what the first held-out run found) | 63% of key points | **94%** | [router](bench/results/agent/router.md) |
| **Learning facts** from a message (F1, relate-memory's gold set / held-out set) | 0.52 / not run (Qwen3.5-4B, 12.7 s) | **0.90 / 0.89**, 2.0 s (0.86 / 0.80 before cue words) | [extraction](bench/extraction/summary.md), [fact-cues](bench/results/memory/fact-cues.md) |
| Names found in a message (entities F1) | 0.89 (LFM3) | **0.97** (GLiNER2.5) | [extraction](bench/extraction/summary.md) |
| Learning Maya's 40 notes | 596 s | **217–295 s** | [memory/maya-questions](bench/results/memory/maya-questions.md) |
| **Routing** a message to its agent (model step) | 32/39 (LFM3 writing the answer) | **37/39**, 0.1 s (d1 deciding) | [agent](bench/results/agent/b14.md) |
| **Phone actions**, models only, on new requests | 27/37 (first run) | **35–36/37**, never a wrong action | [agent](bench/results/agent/b14.md) |
| Phone actions as Nodel runs them (rules first) | 54/54 (Qwen) | **54/54**; held out 17–18/18 | [agent](bench/results/agent/b14.md) |
| **Reading documents** (words wrong) | 11% (ML Kit) | **0%** (LFM3-Omni), 50/50 amounts and dates kept | [voice](bench/results/voice/voice.md) |
| **Sorting a photo** (meal, document, other) | 22/24 (ML Kit, meal or not) | **24/24**, 0.7–1.0 s (d1) | [vision/photo-sort](bench/results/vision/photo-sort.md) |
| **Live mode** (spoken requests, answered and spoken back) | 3/5 | **9/9** with filler and misheard words (8/9 in two runs: a misheard fragment answered from a note) | [live](bench/results/live/live.md) |
| "Who is Priya?" said aloud in Live | 32–37 s | **14 s** | [memory/maya-questions](bench/results/memory/maya-questions.md) |
| Maya's document questions (bill, ticket, labs, medicines) | 6/8 | **8/8** | [documents/maya-docs](bench/results/documents/maya-docs.md) |
| Voice notes (words wrong that matter) | 6% | **4%**, under 1 s for 5 s of speech | [voice](bench/results/voice/voice.md) |
| **Spoken requests written down**, not carried out (held out) | 25/31 ("Write a limerick" came back as one) | **31/31**, noise left empty 5/6 | [voice/verbatim](bench/results/voice/verbatim.md) |

## How they were measured

- **On the phone, through the app's own code.** Each benchmark is a debug-build hook (`adb shell am start -n
  app.nodel/.MainActivity --es spike <name>`) that drives the same code a tap or a spoken request does: questions go
  through Ask's conversation, phone actions through the router and validator, photos through the camera's sorting
  path. Only the extraction variants were tried first on a Mac against the phone's own llama.cpp build and model files,
  then confirmed in the app.
- **One at a time, with the phone cool.** A script waits for a battery temperature under 39.5 °C, keeps the screen on,
  and stops a run at 45 °C: three models at full load heated the phone to 52 °C.
- **Scored by code.** Answers by the key points they must contain ("a|b" when either will do, spaces of any kind
  ignored), facts by relate-memory's own `score()`, phone actions by exact tool and arguments, photos and documents by
  their known type. A question the data doesn't answer is right only when Nodel says it doesn't know.
- **Held-out sets** were written before their first run and, where stated, run once with no change to the code:
  extraction (28 messages), phone actions (37 and 20 requests), health (16 questions), finance (16 and 16 questions),
  personal details (16 and 16 questions), plans (16 questions), routing (45 messages) and mixed questions (30).

## What changed, and what each change bought

### Ask: from a blind agent to answers from the notes

| Run | Change | Key points |
|---|---|---|
| 2 | the notes answer first; the graph's links widen the search | 53% |
| 4 | the answer prompt reworded (replayed on a Mac first: 37% → 60% on the same sources) | 83% |
| 9 | a month ("in October") read by a rule, not the model | 88% |
| 11 | people cards open with one sentence from the notes | 93% |
| 16 | a card's "your friend" kept only if a note says "my friend"; key points ignore spaces | **95%** |

Relate-memory's agent ran without tools on the phone and never saw the notes. Answering from the notes, with the graph
only pointing the search ("Daniel's sister" also searches Rosa), made the difference: a fact a small model learned can
be wrong, so the answer's words come from the user's own notes and must cite them.

### Learning facts: split the work, then a model that can only point at words

| Setup | Facts F1 (gold / held-out) | Seconds a message |
|---|---|---|
| Qwen3.5-4B, one call | 0.52 / — | 12.7 |
| LFM3-1.7B, one call | 0.22 / — | 5.7 |
| LFM3 names the things, code lists the possible facts, d1 says yes or no | 0.79 / 0.80 | 4.5 |
| GLiNER2.5 marks the names, the rest as above | 0.86 / 0.80 | 2.0 |
| **A yes counts only with a cue word near the fact** (`memory/FactCues`) | **0.90 / 0.89** | **2.0** |

### Health: a typed part of the graph

| | Key points | "Not recorded" right | Median |
|---|---|---|---|
| Re-reading the documents with one answer template | 45% | 1/5 | 0.19 s |
| **Health's graph**: d1 picks one of eight Cypher functions, code fills it and writes the answer | **100%** | **5/5** | 0.5 s |
| Held out (16 questions, run once) | **100%** | **4/4** | 0.65 s |

Medicines, prescriptions and lab results are `Medicine`, `Prescription`, `LabReport` and `LabResult` nodes under
Health's own ontology (Neo4j Ontology Graph Spec), linked to the pharmacy, surgery and lab memory already knows, and
Relate refuses a write that breaks the ontology. When nothing matches ("TSH in 2025"), the query returns nothing and
the answer says so instead of giving another report's value.

### Finance: which way the money went

| | Key points | "Not recorded" right | Median |
|---|---|---|---|
| Ask's search over the notes, documents' own fields | 60% | 5/5 | 2.7 s |
| **Finance's graph**: d1 reads each amount, code links and settles them, d1 picks one of twelve functions | **100%** | **5/5** | 0.6 s |
| Held out 1 (16 questions, run once) | 83% | 2/4 | 0.42 s |
| Held out 2 (16 new questions, written after fixing what set 1 found, run once) | 96% | 3/4 | 0.54 s |

Searching the notes answered "You owe Jonah £60" when Jonah owes Maya, and couldn't join Halcyon's payment in one note
to the invoice in another. In Finance's graph each amount is a typed node (`Spending`, `Bill`, `Income`, `Payment`,
`Loan`, `Regular`, `Saving`, `Warranty`) with its direction as a property, linked to the people, shops and clients
memory knows, and Cypher settles them: a payment back `REPAYS` a loan, a client's payment `PAYS` an invoice. Both
held-out sets found faults the main set hadn't (a debt read the wrong way round, one shared word matching the wrong
record); after fixing them all three sets score 100%, so those are no longer held-out numbers.

### Personal details: copied, never written

| | Key points | "Not recorded" right | Median |
|---|---|---|---|
| Ask's search over the notes, LFM3 writing the answer | 68% | 4/5 | 1.7 s |
| **Personal's graph**: values found by rule and copied, d1 choosing the record | **100%** | **5/5** | 0.3 s |
| Held out 1 (16 questions, run once) | 92% | 3/4 | 0.38 s |
| Held out 2 (16 new questions, run once) | 83% | 3/4 | 0.35 s |

LFM3 answering from the right note still changed the value: "Hart‑Home‑5G" with non-breaking hyphens, a frame number
missing its last part, her NHS number given for her National Insurance number. In Personal's graph each detail is an
`Identifier`, `Secret`, `ContactPoint`, `Address`, `Expiry` or `MedicalDetail` node holding the exact words of the note
or document, found by rules on the value's shape and its label, linked to who issued it or whose it is; d1 only chooses
which record answers. The held-out sets caught a missing synonym ("internet" for Wi-Fi), a question Finance took ("gym
membership number"), and d1's "none of these" deciding at even odds when a record matched only some words. After
fixing what they found, all three sets score 100%, so those are no longer held-out numbers.

### Agents write their replies, from labelled facts

Finance and Personal now write each reply for the question (LFM3, the answer first), from what their query found. Run
on the agents' own replies, that made 8 of 62 rewritten replies false ("he lent it", "her half", "2 tablets"). Each
error was traced by changing one thing at a time in LFM3's input: the cause was the form of what the agent handed over,
not the prompt. Facts are now labelled lines that say who did what, only the records that answer the question, and
what each amount was for (by rule from the note); every value in a reply must be one of the facts'. False rewrites went
8 → 4 → 2 (both agent bugs, fixed) → 0 of 29. Health keeps its own replies; d1, tried as a check, couldn't see the
errors.

### Deciding instead of writing

d1, a decision model, gives each option a probability in one pass, so it can't invent an option. It routed 37 of 39
messages in 0.1 s where LFM3 got 32 in 0.35 s, and choosing the phone action with d1 while LFM3 fills in only the details
removed every wrong action from the new-request sets (LFM3 alone: 30/37 and 14/20; together: 35–36/37 and 20/20).

### No Google model left

LFM3-Omni replaced ML Kit's text recognition (11% of words wrong → 0%) and the phone's speech recognizer; d1 with its
image part replaced ML Kit's image labels (22/24 → 24/24), and a 384 px picture was as accurate as 768 px at a quarter
of the time.

## What didn't work (and is kept as a record)

- **One small model doing it all.** LFM3-1.7B alone scored 0.22 facts F1; asked to think first, it spent its thinking
  restating the instructions and heated the phone.
- **LFM3-Omni for meal photos.** It named the dishes but put a sushi platter at 120 kcal and took a receipt for
  breakfast; meals stay with LFM3-VL.
- **Similarity alone for the router's memory.** "How long do I boil an egg" and "how long did I boil the egg" scored
  0.97 by meaning and need different routes; a check on the sentence's shape was needed.
- **Relate's `db.ontology.apply` on the memory file.** It replaces the whole graph type and dropped relate-memory's 8
  uniqueness rules (caught in a scratch file); Health's rules are added with `ALTER CURRENT GRAPH TYPE ADD` instead.
- **Prompt rules for a small model's guesses.** Asking a card to always say who someone is to the user made it guess
  ("Aunt Carol is your friend's sister"); any quoted example was copied into every answer; a rule against "her friend
  Daniel" made Rosa "your sister". A check in code fixed it.
- **GLiNER2.5 for exact values.** It marked every ID, code and phone number in Maya's data at 0.99–1.00 confidence, but
  also names as ID numbers and blood-test names as blood groups, and took 290 s for 53 texts; rules on the value's
  shape do it exactly in milliseconds.
- **d1's "none of these" on partial matches.** Asked whether one of the records that share some of a question's words
  answers it, d1 was close to even odds both ways (0.52 for none on a right record, a personal email given for "my work
  email"); Personal now asks it only when no record's own words hold the whole question.
- **d1 as a check on a reply.** Asked whether a reply says only what the facts say, it rated nearly everything faithful
  and scored the role swaps ("he lent it") among the lowest.
- **LFM3 naming what an amount was for.** It restated the amount every time (0 of 19), and held to the note's words by
  a grammar picked the wrong ones (about 5 of 19); rules on the words around the amount do it.
- **Learning from every chat turn.** Questions were learned from too, and their assumptions became facts: "How much was
  my Netflix subscription?" taught "user MEMBER_OF Netflix". All 53 facts on the test phone that only chat messages
  stated came from benchmark questions. Now only a turn that tells Nodel something is learned from.
- **d1 as the router for questions that need two agents.** Its choice is one probability shared among the agents, so
  a question for two splits it: a second agent at 5% or more found both for 10 of 15 two-part questions and gave a
  second agent to 132 of 229 one-agent questions. A rule on the words splits them instead. As the only router for
  one-agent questions it chose right about as often as the word rules (211 against 213 of 229), but its misses lose
  answers ("Who is Gemma?" to the general agent); it now only decides whether a question that names no one and isn't in
  the first person is about the user at all.
- **A function for every relationship.** A d1 router over 56 narrow retrieval functions scored well on questions written
  for it, but one function answers only about 4 of Maya's 20 answerable questions: real questions need search, several
  steps and reading the notes. Narrow functions worked for Health and Finance, whose records are typed.

## Read these honestly

- **The data is synthetic and small:** Maya's 47 notes, 16 documents and a few dozen questions per benchmark. One
  question is 4–5 points.
- **One author** wrote the data, most question sets and the code. Held-out sets help, but a question set written by
  someone else, without seeing the code, would be the fairer test.
- **Clean inputs:** printed PDFs, stock photos, macOS voices. Real camera shots of paper and real speech in noise are
  not yet measured.
- **Runs vary.** The models are deterministic per prompt, but prompts include the time and memory changes between runs;
  Maya's questions move by about one question from run to run.

## Run them

```bash
adb shell am start -n app.nodel/.MainActivity --es spike memory          # Maya's 25 questions (loads and learns her notes)
adb shell am start -n app.nodel/.MainActivity --es spike health          # 25 health questions (add her documents first: maya-docs)
adb shell am start -n app.nodel/.MainActivity --es spike health-heldout  # 16 held-out health questions
adb shell am start -n app.nodel/.MainActivity --es spike finance         # 25 finance questions (also finance-heldout, finance-heldout2)
adb shell am start -n app.nodel/.MainActivity --es spike personal        # 25 personal-detail questions (also personal-heldout, personal-heldout2)
adb shell am start -n app.nodel/.MainActivity --es spike plans           # 28 plans questions (also plans-heldout)
adb shell am start -n app.nodel/.MainActivity --es spike actions         # 24 questions on what Maya asked Nodel to do (also actions-heldout)
adb shell am start -n app.nodel/.MainActivity --es spike route-chain     # which agent answers 244 labelled messages (also two-agent, notes, notes-heldout2, notes-heldout3)
adb shell am start -n app.nodel/.MainActivity --es spike b14             # phone actions; also router, b16, maya-docs, voice, live, photo-sort, routes
adb shell am start -n app.nodel/.MainActivity --es memory_gold phone      # fact learning, relate-memory's gold set
```

Results go to logcat under the tag `Nodel` (debug builds only). See [`README.md`](README.md#benchmarks-reference-device-synthetic-data)
for every benchmark's full table.
