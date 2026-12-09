# Agents write their own replies: what made them wrong, and the logic that fixed it

Finance's and Personal's replies were right but read like printouts: "Which invoice hasn't Halcyon paid?" got the whole
income summary, with "#017 £950 (unpaid)" at the end. The fix asked for was that each agent writes its reply for the
question from what its graph query found. This report is how that was done, and how each error it caused was traced to
a cause by experiment before anything was changed. realme GT 7 Pro for the runs; the experiments on a Mac with the
phone's LFM3 file (temperature 0, so the same input always gives the same output).

**Result:** the answer is in the first sentence in 115–116 of 120 replies (112 before), the longest reply is 47 words
(122 before), every key point and every "not recorded" is kept, and in the last run no rewritten reply states anything
false. A reply takes 1.0–1.4 s instead of 0.3 s.

## How it works now

1. The agent's graph query finds the records, by code, as before.
2. The agent states them as **labelled facts, one a line**, with only the records that answer the question:
   ```
   - You lent Jonah £60 on 9 November 2026; for: his train back to Leeds.
   - Jonah owes you £60, due back by 28 November 2026.
   ```
3. LFM3 writes the reply from those lines (`agent/AgentReplyModel`): the answer first, at most two sentences, every
   amount, date, number and name copied.
4. Code checks it: every number, amount, date and code must be one of the facts' own (a whole value: "2" isn't accepted
   because "2026" is there), it mustn't refuse what the facts answer, and it must be shorter than the agent's own reply.
   Otherwise the agent's own reply is shown. A refusal ("I don't have your passport number…") isn't rewritten.
5. Health keeps its own replies: they already gave the answer first in 31 of 32, and rewording them misstated a
   medicine's quantity (below).

## Runs on the phone

All 141 questions the three graph agents answered across their eight question sets (Health, Finance, Personal, with
their held-out sets). Every rewritten reply was read against what the agent found and marked false if it states
anything the facts contradict or don't support.

| Run | What LFM3 was given | Answer first | Median / longest | Rewritten replies false |
|---|---|---|---|---|
| 0 | (no rewriting: the agents' own replies) | 112/120 | 22 / 122 words | — |
| 1 | the agent's own reply | 117/120 | 15 / 57 | **8 of 62** |
| 2 | the same, plus: every number a whole value of the output; Health not rewritten; debts said as "You lent Jonah…" | 116/120 | 16 / 47 | **4 of 55** |
| 3 | labelled facts, only the records that answer, what each amount was for | 115/120 | 16 / 47 | **2 of 56**, both from agent bugs |
| 4 | Finance after fixing those two bugs | 43/44 (Finance) | — | **0 of 29** |

Key points stayed at 100% and "not recorded" at 35/35 in every run. One reply in run 3 was garbled though not false
("You gave me the email … to Rosa").

**The 12 false replies of runs 1–2**, labelled in [`replies/labelled.json`](replies/labelled.json):
"You got 2 levetiracetam tablets" (56 dispensed); "he lent it" (twice; the user lent); "for her half of the holding
deposit" (twice; her own half); "take it together on 27 October" (the note's date); "Your colecalciferol and iron tablets
were both prescribed at Preston Park Surgery" (nothing was found about the iron tablets); "the rent was £1,150
initially… now £575 each"; "Your current address is Flat 2, 14 Marlow Terrace" (from 9 January); "the remaining £150 by
6 November" (worked out, and wrong); "you cancelled it twice" (she had been twice).

## Finding the causes, one change at a time

For each false reply, LFM3 got the same question with what the agent found changed in one thing only
([`replies/ablate.py`](replies/ablate.py), output [`replies/ablate.txt`](replies/ablate.txt)):

| Error | Note quote removed | Facts said plainly / labelled | Cause shown |
|---|---|---|---|
| "he lent it" (2) | still wrong | fixed | the agent's "lent on 9 November" doesn't say who lent; not the quote |
| "her half" | fixed | fixed (also by reordering the quote) | the quote's word order: "Paid Rosa your half" |
| "take it together on 27 October" | worse | fixed ("from your note of 27 October") | a date next to an amount reads as the amount's date |
| "2 tablets" | fixed | fixed ("Directions:", "Tablets dispensed: 56") | the dose sits next to the quantity, unlabelled |
| future address as current | — | fixed ("now", "from 9 January") | unlabelled; also fixed by putting the current one first |
| "the remaining £150" | worse | fixed | the amount asked for and the amount paid, both given for a "total" question |
| "rent was £1,150 initially" | still wrong | still wrong; fixed by giving only the rent records | a share record given for a full-rent question |
| "iron tablets too" | — | fixed by "Nothing was found about iron tablets" | the question asks for two things, the agent covered one |
| "paying it twice" | — | fixed only without the sentence | the note's own words ("you've been twice") misread every time |

So removing the notes' sentences was not the fix by itself (it fixed one error and worsened three); the cause was the
form of what the agent handed over. Three rules follow, and run 3 applies them:

- **Labelled facts that say who did what**, one a line, dates marked as the note's.
- **Only the records that answer the question**: the rent for "the full rent", the share ("£575 each", "my half") for
  "my share", what was asked for in a "total" question and what was paid in a "how much did I pay" one.
- **No note sentences**, but what each amount was for, as a field.

## What each amount was for

The facts need "for: the gym", "for: the concert tickets", without the sentences around them. Three ways were tried on
the 19 amounts in Maya's notes:

- LFM3 asked for the note's words: **0 of 19** usable; it restated the amount every time ("£34 a month").
- LFM3 held to the note's word spans by a grammar: about **5 of 19**; it took the wrong span ("Gemma who seems very
  organised" for a £1,800 fee).
- **Rules on the words around the amount** (`MoneyText.purpose`): "£40 for the concert tickets", "a £300 holding
  deposit", "Bought Priya a thank-you book… £12.99", "Cancelled the gym." before "£34 a month…". Unit-tested on
  Maya's sentences and five she didn't write. Stored on each record as `purpose` when the graph is built.

Run 3 found two bugs in that code: "£1,150 a month on my own is more than half my take-home pay" was taken for a share
("half") with a nonsense purpose ("on my own…"), so LFM3 said the share was £1,150; and the cost function didn't pick
out shares. Fixed in code (a share says "each", "split", "share" or whose half; "on" gives a purpose only before "a",
"the"…), then run 4: no false reply.

## Can d1 catch a false reply?

d1 answers yes/no with a probability. On the 117 labelled replies it was given the facts and the reply with three
wordings of "is everything in the reply what the facts say?" ([`replies/d1-check.txt`](replies/d1-check.txt)). It
ranked false replies somewhat higher (AUC 0.70–0.90) but rated nearly everything faithful (the highest score any false
reply got was 0.47), and the role swaps ("he lent it", "her half") were among the lowest. Catching even 3 of the 12
would also reject 2 right replies. Not used.

## The rest of Nodel

| Check | Before | After |
|---|---|---|
| Health's 25 + 16 held out | 100%, 9/9 | **100%, 9/9** (own replies) |
| Finance's 25 + 16 + 16 | 100% each | **100% each**, answer first 43/44 |
| Personal's 25 + 16 + 16 | 100% each | **100% each**, answer first 43/44 |
| Maya's 25 | 98% | **95%**; q19 accepts "28 November" as well as "28th" (the note's "the 28th" is 28 November); q05, a trap, was answered by Ask's LFM3 with a made-up surname this run (said so 3/5) |
| Live's 9 clips | 8–9/9 | **9/9** |

## A person from the question that the facts don't name (9 December 2026)

Asked "What did Daniel tell Rosa about the deposit?" (the notes don't say), Finance found that Maya paid Rosa £150 and
LFM3 wrote "Daniel told Rosa that you paid £150 on 4 November 2026 for your half of the holding deposit." Every value was
right, so it passed. Now a person the question names, one memory knows, may be in the written reply only if the facts
name them too; otherwise the agent's own reply is shown, as when a value changes (`AgentReplyModel.problem`).

A first version counted every capitalised word of the question and dropped correct replies for "Kemp Town", "Monday",
"Dr" and "Until" (the question's first word), costing Plans' held-out set a question. Limited to people memory knows,
over Finance's, Personal's and Plans' sets, two-agent and the held-out notes set, it dropped 7 written replies:

| Dropped | |
|---|---|
| False or garbled: 4 | "Daniel told Rosa…"; "Gemma said Halcyon would pay in invoice #014" (it was #017, and accounts said so); "You gave me the email … to Rosa"; "I don't have any information about Priya's activity at Sunday lunch…" |
| Correct: 3 | "You don't owe Tom anything by Monday…"; "You gave the email … to Rosa" (twice; the facts say "her") |

Each was replaced by the agent's own reply, which is true. Key points unchanged on every set: Finance 100% ×3,
Personal 100% ×3, Plans 89% and 64% (its one change since the last run, "When do I need to finish The Overstory by?",
is the notes' name check, [notes-add-ons](../memory/notes-add-ons.md)), two-agent 93%. "What did Daniel tell Rosa
about the deposit?" now gets Finance's own "You paid Rosa £150 on 4 November 2026 (your note: …)": true, but not "the
notes don't say". Raw: [`replies/names/`](replies/names/).

## Limits

- LFM3 still words things: "You gave me the email … to Rosa" once, and it may say "noted on" where the facts say a note's
  date. The value check sees values, not meaning; what keeps meaning right is what the agent hands over.
- The purpose rules know English money notes in Maya's style; a note they don't fit gets no purpose (the reply then
  says less, not something wrong).
- One author, one phone, Maya's data. The four runs were read by the same person who wrote the code.

Raw output for every run is in [`replies/`](replies/): `app-run1-*` to `app-run4-*` (each reply, the facts it was
written from, what the agent found, and the reply step's log).
