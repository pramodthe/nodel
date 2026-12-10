# Which promises to ask about, and which a later note shows were done

The first part of follow-ups that close loops (Phase 1 of making Nodel persistent): rules that pick, from Plans'
Promise and Deadline records and the promises in texts and emails the user opened, what Nodel should ask about ("Did
you send the Leeds deck to Tom?"), on which day, and what a later note or text already shows was done. No model, so the
check-in loop can run it with Nodel closed ([`../night/spike.md`](../night/spike.md)). `agent/loop/FollowUpRules.kt`.
realme GT 7 Pro, 10 December 2026.

## The sets

Labels were written before any code:

| Set | What | Verdicts |
|---|---|---|
| Dev (`testdata/maya/followups.jsonl`) | The last Plans probe's 27 Promise and Deadline records, and Maya's 13 opened phone actions | ask 7, kept 7, same as another line 5, skip 21 |
| Held-out 1 (`followups_heldout*.jsonl`), run once, then dev | 12 new December notes | ask 6, kept 6, decoys 4 |
| Held-out 2 (`followups_heldout2*.jsonl`), written before the fixes and run once | 12 new January notes | ask 5, kept 3, decoys 4 |

Scored on the phone: `--es spike followups-probe` runs the rules over Plans' records. `--es notes_add <file>` /
`notes_remove <file>` put a set's notes in and take them out again. `bench/followups/score_probe.py` matches labels
to records by sentence.

## Results

| | Asks right | Asks found | On the labelled day | Kept right | Kept found |
|---|---|---|---|---|---|
| Dev, on the Mac (`FollowUpDevTest`), naive: every record asked | 7/30 | 7/7 | 7/7 | — | 0/7 |
| Dev, on the Mac, rules | 7/8 | 7/7 | 7/7 | 6/6 | 6/7 |
| Held-out 1 (run once) | 4/6 | 4/6 | 4/4 | 4/4 | 4/6 |
| Dev on the phone, after the fixes below | 7/8 | 7/7 | 7/7 | 6/6 | 6/7 |
| Held-out 1, now dev, after the fixes | 6/6 | 6/6 | 6/6 | 6/6 | 6/6 |
| **Held-out 2 (run once)** | **5/8** | **5/5** | **5/5** | **0 wrong** | **0/3** |

Never wrong about "kept": across every run, no promise was called done that wasn't. When the rules miss, they ask,
which costs the user a tap. Decoys (other people's promises, habits, a moved appointment, a ticket's departure, a bill
paid by direct debit) were never asked about.

**What held-out 1 found, and the fixes** (each a unit test in `FollowUpRulesTest` or `PlanWordsTest`):
- "told her I'd send them on Monday" was no promise to Plans: "told (her|Tom) I'd" are now promise words (`PlanText`,
  `PlanWords`).
- "send them" kept no object: "them" is resolved like "it" ("send the meter readings").
- "Booked the table at Bangkok Kitchen" didn't count for "book a table": the promise's own verb done, with one word in
  common, now counts.
- "review the Leeds case study" joined "send the Leeds deck" through a deadline with no verb: groups now keep to one
  verb, and the closest pairs join first.
- "Did you must post the Christmas cards?": "must", "need to" and "told Tom I'd" are left out of questions.
- A promise due "in October" was asked on 2 October: Plans keeps "only the month" on events only, so a due date on the
  1st with no "1st" in its sentence is now the month.

**What held-out 2 found, not yet fixed:**
- Done words outside the verb list were missed: "Took Mum to the garden centre" (take), "Transferred Rosa the £20"
  (transfer). "Registered for council tax online" for "sort out the council tax registration" is a different verb
  altogether.
- Questions: "Did you write Tom up evening?" (the "them" of "I'll write them up tomorrow evening" is "my notes", which
  Plans doesn't resolve), "Did you transfer the shared cleaning?", and "Did you reply?" (nobody named).
- Also on dev: "Tom wanted an answer by Friday" is asked though the same note says "I sent the email". Words alone
  can't tell the email was the answer.

## Plans, after the word change

`plans` and `plans-heldout` were run on the phone with Maya's data only (the test notes taken out). They were run with
the new words and with `main`'s, on the same data:
- `plans`: 85% of key points, all of them in 19, with both. Every question was answered the same.
- `plans-heldout`: 64% with the new words. The first 14 of 16 questions were answered the same with `main`'s; the run
  stopped there when Nodel left the screen.

Both are lower than the last report (89%, 71%) for a reason that has nothing to do with this change. The demo draws its
documents with dates counted from the day they are drawn (`DocBench`: blood test today + 10 days, departure today +
5), so on 10 December the ticket says 15 December and the questions' expected dates no longer fit.

Raw: [`runs/`](runs/).
