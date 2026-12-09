# Memory's facts: a name is no longer swapped for a longer one memory knows

Reading the 86 facts in Maya's memory graph against her notes found 20 false. Eight came from one step in Nodel's
extractor (`memory/LfmExtraction.keep`): a new name was swapped for any longer name memory already knew that contained
it. Memory knew "Brighton Churchill Square" from an Argos receipt, so every later "Brighton" became it ("Maya Hart
RESIDES_AT Brighton Churchill Square", from "Flat 3, 41 Ditchling Rise, Brighton"); it knew the dentist's "Appointment
card", so "his card got blocked" became "Jonah OWNS Appointment card". realme GT 7 Pro, 9 December 2026.

## How others do it

Matching names is a common problem, and the libraries we looked at never merge on one name containing another:
Neo4j Labs' agent-memory compares names only within a type, and a containment or fuzzy match alone goes to a review
band (a pending SAME_AS) unless the context agrees; Graphiti matches each new name against the graph with fuzzy
candidates and an LLM's judgement for short names; Mem0 reuses a node only above an embedding-similarity threshold.
relate-memory already works this way (one name inside the other and at least two shared neighbours to merge, one to
ask the user). Nodel's swap came before it and guessed on containment alone.

A fuzzy name score can't decide alone either (RapidFuzz's WRatio, on Maya's names): "Pri"/"Priya", "Carol"/"Aunt
Carol" and "Okafor"/"Dr Okafor" score 90, and so do "Brighton"/"Brighton Churchill Square", "Sam"/"Samantha" and
"Tom"/"Tomas".

## The change

- A name takes a longer name only from the same message ("Riverside" of "Riverside Clinic"). Nothing takes a name from
  memory, except a person:
- a person takes the name of a person memory knows when it is the same once titles are stripped ("Carol" is "Aunt
  Carol"), or a typo of it (RapidFuzz's ratio at least 88, both at least four letters: "Priy" is "Priya"). A closer call
  ("Pri"/"Priya" 75, "Tom"/"Tomas" 75, "Daniel"/"Danielle" 86) stays apart (`LfmExtraction.samePerson`).
- Whether two names are one is otherwise relate-memory's to decide, as it was designed to.

## Results

**The failed cases** ([`graph-facts/failed-cases.json`](graph-facts/failed-cases.json)): the ten notes and documents
behind the wrong facts, learned in order into a fresh memory on the phone (the dentist's card and the Argos receipt
first), before and after.

| Before | After |
|---|---|
| Maya Hart RESIDES_AT Brighton Churchill Square | Maya Hart RESIDES_AT Brighton |
| Flat 3, North Street LOCATED_IN Brighton Churchill Square | … LOCATED_IN Brighton |
| Jonah OWNS Appointment card; Priya OWNS Appointment card | Jonah OWNS card; Priya OWNS card |
| Priya PARTICIPATED_IN book club (from "Sunday lunch at Pri's") | Pri PARTICIPATED_IN book club: "Pri" is kept apart from "Priya" |

Six false facts became true; the rest of the wrong facts in these notes are other causes and unchanged: an address on a
letter taken as the sender's ("Octopus Energy LOCATED_AT Brighton", now "Brighton" rather than the shopping centre),
"user PARENT_OF Aunt Carol", "spa weekend OCCURRED_AT Hove". Raw: [`failed-before.json`](graph-facts/failed-before.json),
[`failed-after.json`](graph-facts/failed-after.json).

**The gold sets** (relate-memory's 28 messages, the held-out 28): facts F1 0.90 → 0.90 and 0.89 → 0.89, precision,
recall, ended facts and traps unchanged. Preferences 3/4 → 2/4 on the gold set: LFM3 wrote no preference for "I'm
allergic to penicillin" today, with the same prompt but for its date line, before this change too.

Maya's memory on the phone hasn't been learned again with this change; it is as it was measured all day.

## Limits

- "Pri" and "Priya" are now two people in memory until someone says they are one: the next step is to mark such a pair
  "maybe the same" and ask, as relate-memory does for its own uncertain pairs.
- Wrong facts of other kinds remain: who did what turned round ("Gemma GAVE invoice #017"), an address on a letter taken
  as the sender's, a wrong fact type ("user WANTS_TO_WORK_AT Halcyon").
