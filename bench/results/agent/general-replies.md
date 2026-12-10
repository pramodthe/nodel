# The general agent: LFM3 sees a rule only when the message calls for it

In Live, "What is the temperature of Sydney?" was answered with today's date, that Nodel has no live weather data, and a
line about asking a doctor or pharmacist; "Today is today." with the date and a "Regarding your…" paragraph. The general
agent's prompt (`agent/general/GeneralModel`) gave LFM3 every rule with every message: the date and time, "if they ask
about their own life, say you can look it up in their notes", the doctor line for health questions, "you cannot see live
data", and the last two exchanges. LFM3 (1.7B) read the rules out as part of its answers. realme GT 7 Pro, 10 December
2026.

## The sets

Written before any change: 30 everyday questions for development (`testdata/maya/general_questions.jsonl`: the router's
12 general messages and 18 more) and 26 held out (`general_questions_heldout.jsonl`), each with what its reply may
mention besides the answer (`ok`: the date, a doctor, that live data can't be seen, the exchange before) and key facts.
Ten have the exchange before them, as Ask passes it. `--es spike general` / `general-heldout` asks them straight to the
general agent (nothing goes into Ask's conversation or memory); `bench/general/score.py` scores the replies. LFM3 answers
at temperature 0, so one run per version.

## What was tried (development set)

| Prompt | Replies with something unasked | Missing a key fact |
|---|---|---|
| Every rule, every message (before) | **23/30** (notes 19, live data 15, doctor 9) | 0 |
| Rules worded "Only if they ask about…" | 19/30 | 1 |
| Live and health lines only when the message calls for them (code decides) | 11/30 | 1 |
| … and the date only for a question about time, the user line only when it's about the user, no "if you don't know" | 3/30 | 0 |
| … and the exchange before only for a follow-up, no date for a live question | **0/30** | 0 |

Wording the rules "only if…" made LFM3 say it can't see live data in most answers and refuse questions it can answer
("I don't have any information about cats", the days until Christmas, the distance to the Moon). Leaving a line out
when it doesn't apply is what worked.

## The change

`GeneralAgent` decides, by rules on the message, which lines LFM3 sees:
- the date (no time of day): only for a question about a day or date ("How many days until Christmas?"), not for a live
  one (`asksTime`); the clock already answers "what time is it" without LFM3;
- "you can't see live data": only when the message names something only live data answers (`asksLive`: the router's
  live-data words, `RouterRules.webWords`, and "temperature of/in…"; routing is unchanged);
- the doctor or pharmacist line: only for health or a medicine (`asksHealth`);
- "never make up facts about the user": only when the message is about the user (`aboutUser`);
- the exchange before: only for a follow-up ("And in French?", "What about Chile?", "Make it shorter", three words or
  fewer: `followsOn`);
- the notes line is gone: it was read out as "I can look up … in your notes", which the general agent can't do.

## Results

| | Replies with something unasked | Missing a key fact | Replies with something false (read by hand) |
|---|---|---|---|
| Development, before | 23/30 | 0/30 | about 8 |
| Development, after | **0/30** | 0/30 | 3 |
| Held-out, before | 20/26 | 2/26 | 13 |
| Held-out, after (run once) | **0/26** | 0/26 | about 6 |

Most false statements before were offers to look things up in the notes; also "Louvre Museum in France painted the Mona
Lisa", "Addie" for good night. After, the false ones are LFM3's own knowledge and date arithmetic: the Moon "1.3 million
kilometers or 150 times the distance from Earth to the Sun", Nairobi "along the coast", "apt" rhyming with "cat", 47 days
from 10 December to New Year's Day (the old prompt said 22, right), "Yesterday was indeed Sunday" (both prompts; it was
Wednesday), "Today is Monday." answered with "I don't have information about days of the week" (both), and "I enjoy
watching them sleep on my lap" about cats. Replies are also shorter to make: 3.3 → 2.0 s (development), 3.8 → 2.1 s
(held-out).

Raw replies: [`general/`](general/) (`dev-v1` … `dev-v4` are the rows above in order).

## Limits

- The checks are word lists: a health question without one of its words gets no doctor line, a follow-up without a cue
  word and over three words loses the exchange before.
- Days and dates are still LFM3's arithmetic: counting days to a named day is a job for code (as `WorldClock` does for
  times), not done here.
- The scorer counts what it can match; the false statements above were found by reading every reply.
