# Quoting the notes: a word's forms are one word

Before LFM3 writes an answer from the notes, d1 is offered the notes' sentences that share a word with the question,
and when it is sure one answers (0.7 or more), that sentence is quoted (`AskEngine.quote`). Sharing a word meant
sharing a stem, the word with its ending cut off, and the stems of one word's forms often differed. realme GT 7 Pro,
Maya's synthetic notes, 9 December 2026.

## The question that found it

"Who did I message the morning after my seizure?" was answered "I don't have that in what you've asked me to do on
this phone" (Actions, which hands such a question to the notes only for a quote). The answer is in Maya's note of
3 June: "Messaged Tom that I'd be offline until tomorrow."

The first guess, written into the [add-on report](notes-add-ons.md) as the cause, was wrong: that "after" sent the
question through LFM3's reading of dates and a date range hid June. Nodel now logs the dates each question is given
("dates for …"); over the three notes sets, LFM3 gave no dates to any of the 10 questions whose only time word is
"after" ("after my seizure", "after the walk on the Downs"), and only the named months got a range, by rule
([`runs/dates-ask.txt`](quote-stems/runs/dates-ask.txt)). Mapping the search's sources to the notes then showed the
seizure note found, as source 5, first by words and by meaning.

The step after the search was at fault. d1 was offered 4 sentences ("Rough morning.", the seizure sentence, two with
"after") and rightly said none answered: "Messaged Tom…" wasn't among them, since "messaged" became "messag" and
"message" stayed "message". The same split "called" ("cal") from "call", "phoned" from "phone", "decided" from
"decide".

## The fix

`AskEngine.stems`: after the ending, a doubled last letter and a last "e" are cut too, so a word's forms meet
("messag", "cal", "phon", "decid"; "cancelled" and "cancel" still "cancel").

| | Before | After |
|---|---|---|
| "Who did I message the morning after my seizure?" | "I don't have that…" | "“Messaged Tom that you'd be offline until tomorrow.” [5]" (d1 0.72, 8 sentences offered) |
| Notes / `notes-heldout` / `notes-heldout2` | 94% (32) / 73% (11) / 87% (13) | the same, every question's result the same, every quote the same |
| `notes-heldout3` (15, held out this morning) | 83% (10) | **92% (11)**: the question above |
| Maya's 25 / two-agent | 95%, 5 of 5 / 93% (13) | the same |
| Actions' sets | 100%, 6 of 6 "not in the history" | the same |

**Held out, run once on each side.** [`notes_questions_heldout4.jsonl`](../../../testdata/maya/notes_questions_heldout4.jsonl):
12 questions written before measuring, worded with another form of the note's word ("What did I cancel in May?",
"Who did I sign my first freelance contract with?"), 2 not answerable. Before (this build with `main`'s `AskEngine`)
and after: **90% of key points, all in 9 of 10, 2 of 2 refused; every reply the same.** d1 already had a sentence it
was sure of for 7 of them before the fix. The one miss went to Personal (below).

Raw: [`quote-stems/runs/`](quote-stems/runs/).

## Found, not fixed

- "How did I feel when I sent the email turning down Leeds?" went to Personal, which read "email" as a contact
  detail: "I don't have the email turning down Leeds in your notes or documents". Fixed the same day
  ([personal](../personal/personal.md)).
- "What did I decide about the gym in October?" was refused, but the reply ran on into the health log: "For today's
  8,000‑step goal you've only recorded zero steps and no meals yet; rough ideas could be a banana…". The router's rules
  had sent it to Health; fixed the same day ([router](../agent/router.md)).
- "What did Tom do after my seizure?" is still "not found": LFM3 listed what each source says ("Source [1] says…"),
  and the tidy-up cut that to a first sentence with no citation.
