# Plans and promises from their own part of the graph

Ask answered questions about plans and promises from the notes, and LFM3 turned round who promised whom: "What did I
promise Tom?" got "…and also said you'd visit Mum on the 29th" (a promise to Mum), "What did I promise Priya?" got
the Leeds deck and Mum's visit. Plans now has its own part of the memory graph, like Health, Finance and Personal,
where who made a promise and to whom are fields. realme GT 7 Pro, Maya's synthetic notes and documents.

## The questions, written first

[`plans_questions.jsonl`](../../../testdata/maya/plans_questions.jsonl), 28 (5 the notes don't answer), and
[`plans_questions_heldout.jsonl`](../../../testdata/maya/plans_questions_heldout.jsonl), 16 (2), written before any
Plans code: when something is, what is on a day, what Maya promised and to whom, what someone promised her, what she
needs to do, who a plan is with.

## How it works

- **Finding** (`plans/PlanText`, rules, unit-tested on Maya's sentences): each sentence with a day ("on the 29th",
  "Saturday 14th at 11", "sunday the thirteenth of december", "by the thirtieth", "the end of October", "next week") or
  promise words ("I promised I'd", "made me promise to", "he says he'll"), the day read against the note's own date.
  Nodel's reminder dates always look forward from today: "by 6 November" in an October note came out a year late,
  "Saturday 14th" the next Saturday, and spoken dates weren't read.
- **Kind** (`plans/PlansGraph`): d1 says what each is: a plan, the user's promise, someone's promise to the user, a
  deadline, something past, or background. Rules after it: promise words ("I promised", "made me promise") make it the
  user's promise; no promise without promise words ("my address will be…" isn't one); a plan or a deadline needs its day.
- **Fields** (`plans/PlanWords`, unit-tested): what it is, from the note's clause without its day and its promise
  words, with "it" resolved ("I promised I'd send it" after "Tom asked for the Leeds deck" → "send the Leeds deck"); who
  it was promised to ("promised Mum", "told tom"); people and organizations make and get promises, places say where.
- **Graph** (`assets/memory/plans-ontology.yaml`, enforced by Relate): `Plan`, `Promise`, `Deadline`, linked
  WITH_PERSON, PROMISED_TO, PROMISED_BY, FOR_PERSON to memory's people and places, and FROM_SOURCE to the note. On the
  phone: 40 records from Maya's notes and documents, all joined to their note, none refused.
- **Answers** (`plans/PlansAsk`): the question's words allow some of six functions, d1 chooses, code picks the records
  by the names (whole or short: "Pri" for Priya), days and words in the question, at least half of them shared (one word
  found the flat viewing for "When is Priya moving out of her flat?"), and states them as labelled facts ("You promised
  Tom: send the Leeds deck, by Sunday 22 November 2026; noted Tuesday 17 November 2026."). Asked for a time when none is
  noted, it says so. "Did I keep…" is left to the notes. It answers after Personal in Ask's chain, and can answer a part
  of a two-part question.

## Results

| | Before (Ask from the notes) | After |
|---|---|---|
| Plans questions, 23 answerable (tuned on): key points | 67%, all in 14 | **89%, all in 20** |
| …"not in the notes" said | 2 of 5 | 2 of 5 (the other 3 go to a ticket and the notes, as before) |
| Held out, 14 answerable, run once: key points | 71%, all in 10 | 71%, all in 10 (79% counting "31 October" for "the end of October") |
| …"not in the notes" said | 2 of 2 | 0 of 2 |

Raw: [`runs/`](runs/) (`plans-before`, `plans-after`, `heldout-before`, `heldout-after`, the graph's records in
`graph-probe`).

What changed, read reply by reply: "What did I promise Tom?" → "You promised Tom to send the Leeds deck by Sunday 22
November 2026" (before: "…and also said you'd visit Mum on the 29th"); "What did I promise Priya?" → "finish The
Overstory before her book club" (before: the Leeds deck and Mum's visit); "When is my next dentist appointment?" →
"Tuesday 19 January 2027 at 10:40"; "What am I doing on the 13th of December?" → Mum's sixtieth lunch (before: "I
couldn't find that"). Of the 13 plans questions Plans answers, one says something false: "Who am I presenting the deck
with?" → "with Tom" (Jonah; the record of that promise has the wrong person); "next week" became "on Sunday 22 March".

The held-out run (after the rules above, before the two below) found two of its own: "What time does the Leeds
opening start?" (no time noted) got the day as if it were the answer, so asked for a time with none noted it now says
so; and an answer from the notes about Daniel's next gig said "no date" in words the scorer doesn't count. Then Maya's
25 went from 95% to 90%: "What do I need to do for Mum's 60th?" went to Plans, which matched "Mum" and not "60th" (the
voice note says "sixtieth"); now a to-do needs the question's words too, and "60th" is "sixtieth". After both:

| Every other set, with Plans in Ask's chain | Before | After |
|---|---|---|
| Health, Finance, Personal (9 sets) | 100% | **100%**, every "not recorded" right |
| Two-agent questions | 90% | **93%** |
| Notes questions, both sets | 89%, 87% | 89%, 87% |
| Maya's 25 | 95% | **95%** |
| Routing, 229 one-agent messages | 215 | 214: "What's the alarm code for the flat?" (not in the notes) now goes to the general agent; with Plans among the agents d1 reads, "alarm" pulls it away from Personal |

## Second round: wrong records the graph view showed

Drawn in the Memory screen (`graph/AgentLayer`), three records were plainly wrong. Each had one cause:

| Record | Cause | Rule now |
|---|---|---|
| "Promise: Tom asked for the Leeds deck" | "Tom asked for the Leeds deck by Monday — I promised I'd send it Sunday night" has two days; the promise words were looked for in the whole sentence, so both became the user's promises | A sentence with two days is judged clause by clause (`PlanWords.clause`); and a day written "by Monday" or "due 31 October" is a deadline (`PlansGraph.dueBy`). Now: a deadline, Monday 23 November, for Tom |
| "not to tell anyone yet", promised to Sam | "She asked me not to tell anyone yet — I won't" names no one, so the sentence before ("Talked about her breakup with Sam") gave Sam; but "her" there is Priya, from "Long walk on the Downs with Priya" | A pronoun refers to the last person named before the pronouns began; in an earlier sentence only names before its own pronoun count (`PlansGraph.referent`). Now: to Priya |
| "come up for the day and present it with Jonah", promised to Jonah | "He asked me to…" names only Jonah, who is company ("with Jonah"); "he" is Tom, from the sentence before | A promise someone asked for ("he asked me to") is made to whoever asked; a name after "with" in the sentence before is company, not who was promised. Now: to Tom; "a day trip" to no one rather than Jonah |

| Set | Before | After |
|---|---|---|
| Plans questions, 23 answerable | 89% | 89%: "What did I promise Tom?" now "send the Leeds deck by Sunday 22 November, and come up for the day and present it with Jonah" (before: the deck twice); "Who am I presenting the deck with?" now names Jonah (before: "with Tom", false) |
| Plans held out (run a second time, so no longer held out) | 71%, "not in the notes" 0 of 2 | 71%, 2 of 2 |
| Maya's 25 | 95% | 95% ("When is the Leeds deck due?" has its Monday back; LFM3 still opens with the user's own Sunday) |
| Notes, newest notes set, two-agent | 89%, 87%, 93% | 91%, 87%, 93% |

Raw: [`runs/`](runs/) (`round2-*`).

## Limits

- d1 misreads some sentences ("Questions to ask — … does the six months for driving count" became a deadline), and
  misses some ("she's moving out of the flat she shared with sam in january"): those questions fall to the notes.
- A promise's "what" is the note's clause, trimmed by rule; a voice note's run-on sentence gives a clumsy one ("mum's
  sixtieth the lunch").
- Who a promise was made to is read from the sentence and up to three before it, by rules on names and pronouns; a
  pronoun with two people before it ("she" after "Priya and Rosa") takes the first.
- Finance answers first in Ask's chain, so "When is Halcyon's accounts team paying invoice #017?" gets the invoice's
  due date, not Gemma's "on Friday".
