# Notes answers: the sentences LFM3 adds on with "also"

When d1 isn't sure that one sentence of the notes answers a question, LFM3 writes Ask's answer from the notes
(`retrieval/AskEngine`). Reading its replies against Maya's notes had found something false in about half of them
([notes-answers](notes-answers.md)). This change looked at where the false statements are, and found most of them in one
place: a sentence added after the answer with "also". realme GT 7 Pro, Maya's synthetic notes, 9 December 2026.

## Labelled first

The 50 answers the phone saved on 8 December ([`notes-add-ons/prompts-2026-12-08.jsonl`](notes-add-ons/prompts-2026-12-08.jsonl),
the three notes sets), 46 of them answerable, were read against `testdata/maya/notes.jsonl`, each false phrase and each
true phrase that answers something else written down ([`labels-2026-12-08.json`](notes-add-ons/labels-2026-12-08.json)).
33 of the 46 state something false (small slips count: "she made a promise", when Maya promised).

Most false sentences come after the answer, added on with "also": LFM3 answers, then takes something from another note
and writes a link between them that the notes don't make.

- "Why did I first decide against the Kemp Town flat?" … "You also texted Daniel about it but he said no." (Maya said no.)
- "Why did I miss my evening Keppra in September?" … "This also made you feel lighter already." (Another note, another week.)
- "What did Priya think I should do about the rebrand?" … "She also told you to call Daniel Thursday." (Daniel did.)
- "Why were two of my doses late?" … "Two late doses also occurred when you took them late on 11 December."

## The rule

`Verifier.addOns`: a sentence after the first with "also" among its first four words is left out, with a piece that is
only citations right after it ("…at 1 a.m. [2]."). The first sentence never is, since "also" there was copied from a
note ("Also need to return her copy of The Overstory"). A question that asks two things is left as it is
(`Parts.asksTwo`), since a "You also want to ask…" may answer its second part. Sentences no longer split after a title
or an initial ("Dr. Okafor also said…" was two sentences, the second "Okafor also said…"); the name check
(`Verifier.unnamed`) now splits the same way.

On the saved answers, with no model call ([`add_ons.py`](notes-add-ons/add_ons.py)):

| 46 answerable, saved 8 December | As saved | Add-ons left out |
|---|---|---|
| Answers stating something false | 33 | **18** |
| Answers with something true but not asked | 7 | **0** |
| Key points | 52 of 55 | 52 of 55 |

26 sentences left out: 18 false, 7 true but not asked, 1 a copy of a note's own line.

## On the phone

The rule acts on LFM3's finished answer, so one run gives both sides on the same LFM3 output: the reply shown is
"after", and the reply plus the sentences the log says were left out is "before". The 28 replies LFM3 wrote in the
three notes sets were read again ([`labels-2026-12-09-dev.json`](notes-add-ons/labels-2026-12-09-dev.json)); the other
answers were d1's quotes of Maya's own sentences, another agent's, or "not in your notes".

| Three notes sets, 9 December (dev) | Before | After |
|---|---|---|
| LFM3's replies stating something false | 19 of 28 | **10 of 28** |
| …with something true but not asked | 3 | **0** |
| Sentences left out | — | 17: 12 false, 5 true but not asked, **none with a key point** |
| Key points: notes / Maya's 25 | 94% (all in 32 of 35) / 95% | **94% (32) / 95%**; "not in your notes" 5 of 5 in both |

**Held out, run once.** [`notes_questions_heldout3.jsonl`](../../../testdata/maya/notes_questions_heldout3.jsonl), 15
questions written before the rule (3 not answerable): **83% of key points, all in 10 of 12, 3 of 3 "not in your
notes"**. d1 quoted Maya's sentence for 7, one went to Actions, and LFM3 wrote 4. The rule left out one sentence, false
("He's also moving up to that job in your place", about Tom; it was Jonah), with no key point
([`labels-2026-12-09-heldout3.json`](notes-add-ons/labels-2026-12-09-heldout3.json)). Two of LFM3's four replies state
something false before and after, in sentences the rule doesn't touch ("You felt a mix of flattered and sick about Tom
taking the Leeds answer better than expected": the feeling was about his offer).

**Nothing else moved:** two-agent questions 93% (all points in 13 of 15), which agent answers 214 of 229, both agents
chosen in 12 of 15. Raw: [`notes-add-ons/runs/`](notes-add-ons/runs/).

**"Additionally" too (9 December 2026).** A sentence starting "Additionally," is the same kind: of the four in the
saved answers, one false ("Additionally, she needs a £300 holding deposit", of Priya; Rosa does) and three true but not
asked, none first. Now left out the same way. In the next run of the four notes sets and Maya's 25 it appeared once
(true, not asked) and was left out; key points and "not in your notes" unchanged on all five
([`runs/additionally-*`](notes-add-ons/runs/)).

## Tried and not kept: putting back the "I" a diary sentence leaves out

"Rang Daniel to say yes after all." came back as "Rang Daniel told you he'd say yes after all", and "Paid Priya back the
£40" as "you need to pay Priya back". [`subjects.py`](notes-add-ons/subjects.py) replayed the saved prompts on the Mac
with the phone's LFM3 (temperature 0), as saved and with "I" put back ("I rang Daniel…"): 42 of 46 answers changed,
two for the better ("Rang Daniel" gone), as many for the worse ("you've been cancelling it twice since January"; "Priya
needs references and a £300 deposit, which you provided"), and the who-said-what swaps stayed
([`subjects-replay.json`](notes-add-ons/subjects-replay.json)). As with turning the notes into "you" before, no gain. The
Mac's answers also differ from the phone's: the plain replay said Maya took her Keppra "at 1 am" (11, on the phone).

## Found in the same runs: Actions took questions the notes answer

"What alarms did I set so I don't miss my evening Keppra?" went to Actions (it asks what "I set" in the past), which
answered "I don't have that in what you've asked me to do on this phone". True, but Maya set those alarms herself and
her note says so; before Actions the notes answered it. The notes set it belongs to fell from 87% to 80% when Actions
came in, and that set wasn't run when Actions was measured.

Letting LFM3 answer instead would bring back what Actions was built to stop ("What alarm did I set for the dentist?"
had got the Keppra alarms). So when Actions holds nothing for a question about what the user did (not "did you…"), Ask
answers only with the user's own sentence when d1 is sure of one (`AskEngine.ask(quoteOnly = true)`), and otherwise
Actions' reply stands.

| | Before | After |
|---|---|---|
| The alarms question | "I don't have that in what you've asked me to do" | "“Set two alarms now, 8:30pm and 8:50pm.” [2]" |
| Notes set (`notes-heldout2`) | 80%, all points in 12 | **87%, 13** (as before Actions) |
| Actions' sets | 100%, 4 of 4 and 2 of 2 "not in the history" | **100%, 4 of 4 and 2 of 2** (the dentist alarm: d1 sure of no sentence) |

## Limits

- **Half of what LFM3 writes from the notes can still be wrong** (10 of 28 in the dev run, 2 of 4 held out): who did
  what turned round in the answer itself ("Rang Daniel told you he'd say yes after all", "You asked Gemma back…").
- A true extra added with "also" is lost too ("You also said you're still not allowed to drive", for "Why do I walk to
  work now?").
- A question that asks two things keeps its add-ons, false ones included ("You also want to know if you must take
  levetiracetam by 9 pm": Dr Okafor told her that).
- When the name check leaves out the first sentence, an "also" sentence can become the first and stay ("He also said
  he'd ask her about the rent", true, but not the answer).
- "Who did I message the morning after my seizure?" still got Actions' "I don't have that". The search did find the
  seizure note (first by words and by meaning); its answer, "Messaged Tom…", wasn't offered to d1 to quote, because
  "messaged" and "message" didn't share a stem. (An earlier version of this line blamed LFM3's reading of dates; the
  dates it read, logged since, show it gave none. Fixed in [quote-stems](quote-stems.md).)
