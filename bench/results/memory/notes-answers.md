# Answers from the notes: what LFM3 gets wrong, and what was tried

Ask answers a question the agents don't hold from the user's notes: the hybrid search finds up to 12 note pieces, LFM3
writes the answer with `[n]` citations (`retrieval/AskEngine`). Its key-point scores are high (93–98% on Maya's 25
and the notes sets), but reading every reply against Maya's notes found something false in about half of them. This is
what was measured. realme GT 7 Pro for the runs (`--es spike notes`, `notes-heldout`, `notes-heldout2`, which save
every prompt LFM3 was given); the experiments on the Mac with the phone's LFM3 and d1 files (temperature 0).

**Result:** the false statements come from LFM3-1.7B rewording diary sentences with more than one person in them, and
no change to its input or its output fixed that without losing answers. What was kept: when d1 is sure a sentence of
the notes answers, Ask quotes it instead of asking LFM3 (true by construction, and a second faster); otherwise
nothing changed. On 15 questions written for it and run once: false replies 7 → 6 of 13, key points 73% → 73%.

## What is false

`testdata/maya/notes_questions.jsonl` (Maya's 25, the routers' held-out notes questions and three parts of two-part
questions), phone run, 22 replies from the notes, read one by one: 13 state something false. Three kinds:

- **Who did what, turned round** (the most common): "You also texted Daniel about it but he said no" (she said no);
  "She also asked if the evening dose could move to 8 pm" (Maya's questions for Dr Okafor); "You also asked him to
  come up for the day" (Tom asked her).
- **More than was asked, wrongly:** "Aunt Carol, your younger sister" (Mum's); "…and that you need to tell her about
  the flat changes".
- **An earlier note over a later one:** "pay Priya back the £40" (paid on 2 November).

## One change at a time

The 24 prompts from the phone, replayed on the Mac ([`../agent/router/notes_ablate.py`](../agent/router/notes_ablate.py),
output [`notes/notes-ablate.txt`](notes/notes-ablate.txt)):

| Change | Effect |
|---|---|
| Only the top 4 sources, not 12 | Worse: the note that answers is often ranked 8th–12th ("Why did I turn down the Leeds job?" was answered about the flat) |
| Every source turned into "you" ("I texted" → "you texted") | The same swaps |
| "1 or 2 sentences, only what was asked" | The same swaps |

## What was tried on the output

| On 15 questions written for the test, run once | Key points | Notes replies stating something false |
|---|---|---|
| LFM3's answer, as it was | 80% | 7 of 13 |
| Only the first sentence (two when two things are asked, three for "what happened") | 67% | 4 of 13 |

Most false statements come after the answer, but LFM3 sometimes puts the answer second ("What did Daniel say…" kept
the garbled first sentence and lost "He laughed and said he'd tell Rosa tonight"). Not kept.

| On the 33 answerable questions of the first two sets, from the phone's prompts | Answer in it |
|---|---|
| d1 picks the sentence of LFM3's answer that answers | 22 of 27 multi-sentence replies (first sentence: 19), but 5 of the picks false |
| d1 picks a sentence of the notes to quote, alone | 16 of 33: an answer often spans two sentences ("Cancelled the gym." / "£34 a month and I've been twice since January.") |
| …when d1 is sure (0.7 or more) | 10 of 11 held the answer, and none can be false |

## What Nodel does now

`AskEngine.quote`: the sentences of the retrieved notes that share a word with the question (one that starts with
he/she/they/it comes with the sentence before it) are offered to d1 with "none of these"; when d1 picks one at 0.7 or
more, it is the answer, said to the user ("I" → "you") and cited: "“Set two alarms now, 8:30pm and 8:50pm.” [2]".
Otherwise LFM3 answers as before. The threshold was chosen on the first 33 questions; then measured once on 15 new ones
(`notes_questions_heldout2.jsonl`):

| | Before | After |
|---|---|---|
| Key points | 73% | 73% |
| Notes replies stating something false | 7 of 13 | 6 of 13 |
| Answers quoted | — | 4 of 13, all true |
| Median reply | 4.6 s | 3.4 s |

Maya's 25 95% and the first notes set 89% in the same run (98% and 93% before): every reply that missed was LFM3's,
which words them differently from run to run; none was a quote.

## Limits

- Half of what the notes search says can still be wrong in a detail; the key-point scores don't show it. A larger model,
  or answers built from what memory's graph states (as the agents' are), would be the next steps.
- A quote of a voice note is a long run-on sentence ("Gemma rang again about the rebrand they want the logo…").
- A quote can be too short: "Ran into Sam at the station." for "What happened with Sam at the station?".
- "When is Mum's 60th lunch?" goes to the health log (the router's rules read "lunch" as food), and "How much have I
  been sleeping…" to Finance ("how much").


## A word's forms in the quote step (9 December 2026)

"Who did I message…?" wasn't offered "Messaged Tom…" to quote: "messaged" and "message" had different stems. Now a
word's forms share one; one question gained its answer, nothing else changed. See [quote-stems](quote-stems.md).

## Sentences added on with "also" (9 December 2026)

Most false statements were in a sentence LFM3 adds after the answer with "also" ("You also texted Daniel about it but
he said no"). Such sentences are now left out: false replies 19 → 10 of 28, no key point lost. See
[notes-add-ons](notes-add-ons.md).

## Names the cited notes don't write (9 December 2026)

"What is Priya's surname?" (not in the notes) was answered "Priya's surname is Maya [8]": note 8 says "Gave her my
email, maya.example@example.com", and nothing else in the answer's notes names a surname. Ask kept any answer that
cited something. Now each sentence must name only people and things its cited notes write, or the question or what
memory or the conversation gave the model, an email address or a link not counting (`Verifier.unnamed`); a sentence
that doesn't is left out, and with nothing left the notes don't say. A sentence's first word isn't taken for a name (a
first version left out "Later you changed your mind: Priya and you are taking the Kemp Town flat together [1]").

| Set | Before | After |
|---|---|---|
| Maya's 25 | 95%, "not in your notes" 4/5 | 95%, 5/5 |
| Notes (35 answerable) | 94%, all points in 31, 4/5 | 94%, all points in 32, 5/5 |

Every sentence it left out was read: in the last run, only "Priya's surname is Maya [8]" (in both sets). In the runs
before, also a leaked "Wait, need to answer: …" (rightly) and the "Later…" sentence above (wrongly, fixed). Limits: it
sees names, not who did what to whom ("This was also part of her breakup with Sam" passed, a wrong link between true
names); LFM3's replies differ a little between runs on the NPU, so "Why did Priya and Sam break up?" was "not found"
in some runs and wrongly answered in others.

**A short form of a name (9 December 2026).** Plans' held-out "When do I need to finish The Overstory by?" lost its
answer to this check: "…before your book club in October, as you promised Priya [6]" was left out, since note 6 writes
"Sunday lunch at Pri's", not "Priya". A name now counts as written when the note writes its first three or more letters
as a word. And the "also" rule now reads which sentence came first before this check leaves any out (read after, the
answer's "You also bought a thank-you book…" had become the first sentence and stayed). Plans' held-out set 64% → 71%
(that question); every other question of Plans, the five notes sets, Maya's 25 and two-agent kept its result; the check
still left out "Priya's surname is Maya [8]" and "You were told by Daniel to call his sister Rosa on Thursday" (he said
to call him). Raw: [`notes-answers-runs/short-names/`](notes-answers-runs/short-names/).
