# What you asked Nodel to do, from its own part of the graph

Nodel does things on the phone (an alarm, a calendar event, a call or a text it opens for you to send), and every one
goes into the Activity log. Nothing could answer "When did I last ask you to call Mum?": Ask searched the notes, and
said something false when a note looked close ("What alarm did I set for the dentist?" → "You set two alarms at
8:30 pm and 8:50 pm", from a note about something else). Actions now has its own part of the memory graph, like Health,
Finance, Personal and Plans. realme GT 7 Pro, Maya's synthetic data.

## The history and the questions, written first

Maya's notes don't say what she asked Nodel to do, so she has a short synthetic history that fits them
([`actions.jsonl`](../../../testdata/maya/actions.jsonl), 22 actions from March to December: "Call Mum" the evening
she rang Mum about Leeds, "Text Daniel thanks, but no to the flat" the day her note says she did, the 6:30 alarm for
the Leeds train, the Leeds opening added to her calendar). The demo loads it into the Activity log with her notes
(`demo/DemoActions`). Then two question sets, written before any Actions code:
[`actions_questions.jsonl`](../../../testdata/maya/actions_questions.jsonl), 24 (4 not in the history), and
[`actions_questions_heldout.jsonl`](../../../testdata/maya/actions_questions_heldout.jsonl), 14 (2).

## How it works

- **Graph** (`actions/ActionsGraph`, `assets/memory/actions-ontology.yaml`, enforced by Relate): every Activity log
  entry is an `Action` (its tool, what was written or set, who, the day and time, done, opened or undone), linked to
  the `Tool` it used (`USED`; the 40 phone tools are `Tool` nodes, so the graph holds what Nodel can do as well as what
  it did) and to the person memory knows (`INVOLVES`). Copied from the log: no model reads anything.
- **Answers** (`actions/ActionsAsk`): only questions about what the user asked Nodel to do ("ask you", "did I text",
  "what time was my alarm"; never a command: "set my alarm for 7" stays the device agent's). Rules read the tool words,
  the person, a day or month, and the other words; with a person named the topic only narrows, without one it must
  match ("the alarm for the dentist" isn't answered with other alarms). It answers first among the graph agents, and a
  question it recognises is treated as about the user even when it names no one ("How long was the timer for the
  eggs?" had gone to the device agent, which opened the alarms).
- **The reply is its own sentences**, built from the record: "Text to Daniel: "Thanks, but no to the Kemp Town flat";
  I opened Messages with it for you to send. You asked for it on Monday 19 October 2026 at 18:05." LFM3's rewrite was
  tried and dropped: it said "You saved Rosa's number in your Contacts" and "two texts in your messages", which Nodel
  can't know (it opens those apps; it never sees whether anything was sent or saved). Telling it so in its prompt fixed
  one of three. A "when" question gets the day first.

## Results

| | Before (Ask, from the notes) | After |
|---|---|---|
| Dev set, 20 answerable: key points | 2%, all points in 0 | **100%, all points in 20** |
| …"not in the history" said | 3 of 4 | **4 of 4** |
| Held out, 12 answerable, run once | 21%, all points in 2; 0 of 2 | **83%, all points in 10; 2 of 2** |
| Median reply | 1.6 s | **0.24 s** (no model call) |

Raw: [`runs/`](runs/).

Read reply by reply, the replies built from the records state nothing false. Before the fact wording was changed,
LFM3's rewrite had given the time Maya asked (21:30) as the alarm's time and the day she asked (13 November) as the
Leeds opening's day: each fact now gives the action's own details first, then "You asked for it on…".

The held-out run found two faults: "Who did I phone in October?" looked for "phone" among the actions' words (the
word list had "phon" from "phoned", not "phone"), and "How long was the timer for the eggs?" never reached Actions (it
names no one and isn't in the first person, so it went to the device agent, which opened the alarms). Both fixed after
that run.

After both fixes the held-out set, run a second time (so no longer held out), scored 100%, all points in 12/12.

| Every other set, with Actions first among the graph agents | Before | After |
|---|---|---|
| B14 phone actions (`b14`): 54 commands, rules first / held out 18 | 54/54 / 17–18 | **54/54** (none taken by Actions) / 17 |
| Health, Finance, Personal | 100% | 100% |
| Plans, notes, Maya's 25 | 89%, 94%, 95% | 89%, 94% (5/5 "not in your notes"), 95% (5/5) |
| Two-agent, routing (229) | 93%, 214 | 93%, 214 |

In the memory graph viewer each action is a green square, captioned by what it was ("Text · Daniel · 19 Oct", "Alarm
· 6:30 tomorrow · 26 Nov") and linked to the person; an action with no one and nothing written (the flashlight on,
then off) isn't drawn. Export my memory has an Actions switch (on).

## Found later: questions the notes answer (9 December)

"What alarms did I set so I don't miss my evening Keppra?" came to Actions (past tense, "I set") and got "I don't have
that in what you've asked me to do": true, but Maya set those alarms herself and her note says so. The notes set it
belongs to (`notes-heldout2`) fell from 87% to 80%; it wasn't run when Actions was measured. Now, when Actions holds
nothing for a question about what the user did (not "did you…"), Ask answers only with the user's own sentence when d1
is sure of one (never LFM3's wording, which had answered the dentist alarm with the Keppra ones): that set is back to
87%, and both Actions sets stay at 100% with all 6 "not in the history" answered so
([notes-add-ons](../memory/notes-add-ons.md)).

## Found later: Finance's questions (9 December)

Finance's first held-out set fell from 100% to 83% when Actions came in (it wasn't run then): "Have I settled up with
Priya for the tickets?" matched "have I set…" ("set" and then any letters), and "When did I put money into savings?"
matched "did I put"; both got a text Maya had asked Nodel to open ("Thanks for the tickets, I'll pay you back"; "The
money's sent"). Now a verb takes only its own endings ("texted", "phoned", "saved") and "put" counts only as "put on" or
"put … in my calendar". Finance's held-out set is back to 100%; both Actions sets stay at 100% with 6 of 6 "not in the
history"; which agent answers 214 of 229, unchanged ([`runs/asks-me/`](runs/asks-me/)).

## Limits

- Nodel knows what it was asked and what it did, not what happened: a call it opened may not have been made, a text
  it prepared may not have been sent. The replies say "I opened Messages with it for you to send".
- The user's own words are kept only for Maya's demo actions; for a real one, the Activity log keeps what Nodel
  understood (the tool and its fields), not the sentence.
- An action whose person memory doesn't know keeps the name but has no link in the graph ("Mum" in Maya's memory).
- A request in other words than the patterns ("Did you ring my mother?") isn't recognised as a question about actions.
- The viewer's search reads the caption only: "Leeds train" doesn't find "Alarm · 6:30 tomorrow · 26 Nov".
