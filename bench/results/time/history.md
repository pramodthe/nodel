# Time questions: the History helper (Phase 4, step 3)

Questions about when someone or something came up, and how things went over time, answered from the memory graph and
the user's dated notes. Measured on the reference phone with Maya's synthetic data, 11 December 2026. Sets:
`testdata/maya/time_questions.jsonl` (30 for development: 25 answerable, 5 not) and
`time_questions_heldout.jsonl` (15, over 6 new notes in `time_heldout_notes.jsonl`, run once). Both were written
before any code. Run with `--es spike time` and `--es spike time-heldout`.

## Before

Ask answered from note text, and LFM3 wrote the dates. Key points 39%, every point in 9 of 25, and 2 of the 5
unanswerable questions declined (`run0-baseline.txt`, scored with every date format accepted). Several answers were
false:
- "When did I meet Rosa's husband?" got "You met Rosa's husband Daniel on 2026-10-24". Daniel is Rosa's brother, and
  the notes never mention a husband.
- "When did I first write about Gemma?" got 2 March. Gemma first appears on 6 May.
- "When did I last write about Jonah?" got 26 March. The last mention is 13 November.
- "When did Tom leave Northlight?" and "When did I start working at Northlight?" got made-up answers.

## The helper

`history/HistoryRules` reads what a question asks; `history/HistoryAsk` answers it from the graph and the notes; rules
write the reply, so no model writes a date. It runs early in Ask's chain and takes only these questions:

| Asks | E.g. | From |
|---|---|---|
| First or last mention | "When did I meet Daniel?", "When did I last mention Sam?" | the user's dated notes that name them, by every name memory has for them (other names, merged entities) |
| New people in a period | "Who did I meet in October?" | each person's first note |
| A story | "What happened with Halcyon over time?" | the notes that name it; for an organisation, also those naming the people who work there (EMPLOYED_BY) |
| Before a day | "What did I know about Rosa before November?" | the notes that name them, before it |
| Who, when | "Who was my contact at Halcyon in June?" | the EMPLOYED_BY or MEMBER_OF links that held then, by the facts' own days |
| An event | "When did I decide about the Leeds relocation?", "When did Tom leave Northlight?" | a sentence naming it with a form of the verb |
| A period | "What happened in the week of 12 October?" | the notes of that week |

"Rosa's husband" is followed through memory's links (PARTNER_OF). There is none, so the reply is "Your notes don't
mention Rosa's husband." If no sentence says someone started or left somewhere, the reply is that the notes don't say
so. A decision not found in so many words, or a story no note tells, goes on to Ask's other steps.

Documents are left out: they carry the day they were added. Maya's "About me" note, a summary of her year, was dated
1 March, which told memory she worked with Halcyon before her first contract (6 May). It is now dated after her last
diary note.

## Results

| Run | What changed | Key points | All points | Not in the notes, said so | Median |
|---|---|---|---|---|---|
| 0 | before | 39% | 9/25 | 2/5 | 3.8 s |
| 1 | History: first, last, new, story, before, event (start/leave) | 56% | 13/25 | 2/5 | 0.8 s |
| 2 | decisions, who-when and periods; scoring takes "don't mention", any hyphen, month abbreviations | **76%** | **18/25** | **5/5** | 0.6 s |
| 3 | names matched whatever their dots and initials (after the held-out run) | 76% | 18/25 | 5/5 | 1.0 s |
| 4 | step 2, two dates per fact: a start the note gives ("From 9 January …"), addresses as places, documents dated by the day printed on them; History answers where the user lives (after Personal) | **84%** | **20/25** | **5/5** | 0.6 s |

Runs 0 and 1 are as the bench scored them then (run 0 re-scored with every date format: 39%, 9/25). Run 1 understates
History: its 3 correct refusals said "don't mention" or "don't say", which the scorer didn't count yet.

Held out, run once, with its 6 notes loaded and removed afterwards: **key points 77% (85% with the card), every point in
10 of 13, 1 of 2 unanswerable declined** (`heldout-run.txt`). That is in line with development, on new notes and
phrasings. Its false answers:
- History said Dr Okafor was "new in your notes in December". The notes had written "Dr. Okafor" since August, and
  History's name check missed the dot. Names are now matched whatever their dots and initials, as "Who is" cards
  match them (`WhoIsModel.names`), and sentences no longer end at a title ("Dr."). Fixed after the held-out run, so
  its score above is from before the fix. Asked again, History says "Your notes first mention Dr Okafor on Fri 21 Aug";
  the development set is unchanged (run 3).
- Finance answered "When did Halcyon pay invoice #017?" with "not paid yet", though a held-out note said it was paid.
- The notes search answered "Where did I live before Brighton?" with a flat Maya never lived in.

The routing check: History's rules take one question of Maya's 28 other sets ("How has my ferritin changed?"), which
it passes on to Health because no note names ferritin (`HistorySweepTest`). On the phone, History answered 0 of the
294 routing questions (`routing-check.txt`: 214/229, 36/40, 25/26 right). Maya's 25 memory questions after the "About
me" note was re-dated: 95% of key points, 18 of 20, 4 of 5 declined (run 25).

## Step 2: two dates per fact

Memory kept "From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton" as "you live in Brighton", current
from 20 November, and "Rosa lives in Brighton". The address wasn't a place (its commas cut the entity finder's span),
and nothing kept a fact's own start.
- relate-memory (0.3.0, `feat/two-dates`): a relation can carry the start its message gives (`valid_from`); a new
  fact takes it, a known fact only moves its start earlier, and forgetting the note that gave it takes it back. A fact
  that hasn't started isn't current: listing facts, the graph view and a trace's "current" leave it out. Each fact
  already keeps when memory learned it (`created_at`).
- Nodel: `FactDates.start` reads the start from the fact's sentence, against the note's day ("From 9 January",
  written 20 November 2026, is 9 January 2027). An address the user gives for themselves is a place (Personal's rules
  find it). A document is dated by the day printed on it (`NotesConnector.printedOn`), unless that day is later than
  when it was added (a ticket's travel day).
- History answers "Where will I live from January?" and "Where am I moving from?" from those facts, after Personal,
  which answers address questions from its own records.

On the phone, after relearning the notes and documents that give Maya's addresses: "Flat 2, 14 Marlow Terrace,
Brighton" from 9 January 2027 (dated by the note), "Flat 3, 41 Ditchling Rise, Brighton" from 3 June (the insurance
letter's printed day; it was 10 December, the day the copy was added). Run 4 answers both move questions. History took
0 of the 294 routing questions (`routing-check-two-dates.txt`); memory questions 95%, 18/20 (run 26). Left: d1 also
said Rosa will live at Maya's new address.

Still missed on the development set:
- "How has my Keppra dose changed?": the note about the dose change never names Keppra.
- "What did I know about Rosa before November?" and the Leeds story are half right. The quoted sentence names Rosa or
  Leeds; the missing point is in the next sentence.
- "When did I stop saying yes to Halcyon's extra work?" goes to the notes search, as intended. LFM3 answered "September
  2026" this time, and the exact day in run 1.
