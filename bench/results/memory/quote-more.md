# Notes answers: quoting more, or d1 checking LFM3 (screened, not built)

About a third of the notes answers LFM3 writes still turn round who did what in the answer itself ("Rang Daniel told you
he'd say yes after all"). Two ways to use d1, which can't reword anything, were screened on the Mac before building
either: the phone's d1 file, through llama.cpp, on the prompts the phone saved. A screen only rules ideas out: anything
kept is built into the app and measured on the phone, since the Mac's models answer a little differently (d1 gave one
question 0.39 on the Mac, 0.43 on the phone). 9 December 2026.

## Quote below d1's 0.7 bar

Every notes question that reached LFM3 in the last phone run (47, six notes sets) was put to d1's quote step again
([`quote-more/replay.py`](quote-more/replay.py), output [`replay.jsonl`](quote-more/replay.jsonl)).

| Quote when d1 is at least | Quotes instead of LFM3's answer (of 39 answerable) | Key points vs LFM3 | Questions the notes don't answer, given a quote |
|---|---|---|---|
| 0.7 (now) | 2 | same | 0 |
| 0.6 | 3 | same | 0 |
| 0.5 | 11 | 3 fewer | 1 |
| 0.4 | 16 | 6 fewer | 2 |

A quote is true, and at 0.5 five false LFM3 answers would become true quotes ("Jonah from the studio is moving up there in
your place…"). But a quote often answers half the question ("What happened with Halcyon in September?" → only the 10pm
"small change"), or none of it ("How did I find The Overstory in the end?" → "She lent you her copy…"), and "Why did
Priya and Sam break up?" (not in the notes) would get Priya's move. Not built.

## d1 checks each sentence of LFM3's answer

Each sentence of the 46 answers labelled on 8 December ([notes-add-ons](notes-add-ons.md)) that cites a note went to
d1 with the notes it cites: "Do the notes say this: …?" ([`quote-more/check.py`](quote-more/check.py), output
[`check.jsonl`](quote-more/check.jsonl)).

| Leave out a sentence when d1's yes is below | False caught | True left out |
|---|---|---|
| All 104 sentences: 0.5 / 0.7 / 0.8 | 15 / 28 / 33 of 41 | 14 / 20 / 23 of 57 |
| The 78 the "also" rule keeps: 0.5 / 0.7 | 6 / 13 of 22 | 13 / 19 of 56 |

d1 leans the right way (median yes 0.61 for a false sentence, 0.85 for a true one) but believes the very errors in
question: "…and Rang Daniel told you he'd say yes after all" 0.81, "Gemma said she would pay invoice #017 on Friday once
she apologized and chased her politely" 0.82. They use the note's own words in the wrong roles, which a yes-or-no
reading of the same words doesn't see. Not built.

## What's left

With the "also" rule, the name check and d1's sure quotes, about a third of LFM3's notes answers still state something
false, nearly always who did what. Neither rewording LFM3's input (the "I" put back, who-did-what lines) nor d1 fixed
it; the README says so in its limits.
