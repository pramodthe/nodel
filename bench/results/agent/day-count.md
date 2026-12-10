# Days counted by the phone's calendar, not by LFM3

LFM3 counted 47 days from 10 December to New Year's Day (22), and in the general agent's sets said Christmas 2026 was
a Thursday (a Friday). `core/time/DayCount` now answers questions about days from the phone's calendar, as `WorldClock`
already answered "what time is it": no model. realme GT 7 Pro, 10 December 2026.

## What it answers

Days until or since a day ("How many days until Christmas?", "How many weeks until New Year?", "How many days has it
been since Halloween?"), and which day a day is ("What day of the week is 25 December?", "When is Easter next year?",
"What's the date tomorrow?", "What day was yesterday?", "What's the date this Saturday?"). Days are public days
(Christmas Eve and Day, Boxing Day, New Year's Eve and Day, Halloween, Valentine's Day, Easter and Good Friday, Bonfire
Night, St Patrick's Day, April Fools' Day), dates ("14 February", "the 1st of March", "March 17th"), weekdays, today,
tomorrow, yesterday. A question counts only when its whole day phrase is one of these: "until my birthday", "when is
book club", "my dentist appointment" go on as before (to memory). "Next Friday" is the next Friday to come, as Nodel's
reminders read it; every answer names the date ("There are 15 days until Christmas Day, Friday 25 December.").

`WorldClock.asks`, which the router uses to send clock questions to the general agent, now includes these. All 667
labelled messages in `testdata/maya/` were checked: the only ones it catches are date questions labelled for the general
agent (and two of Live's clips), so no agent's set routes differently.

## Results

Two sets written before the change, with the answers for 10 December 2026
(`testdata/maya/general_questions_dates.jsonl`, 16; `..._dates_heldout.jsonl`, 14), asked of the general agent on the
phone (`--es spike general-dates`, `general-dates-heldout`).

| | Right before (LFM3, read by hand) | Right after |
|---|---|---|
| Development | 4/16 | **16/16** |
| Held-out (run once) | 5/14 | **14/14** |

Before, besides the wrong counts: Easter "March 30, 2027" (28 March), "Easter this year falls on Sunday, April 5th"
(that was Easter 2026, gone), "Yesterday was Wednesday, December 2", "Boxing Day in 2025 was on April 27", and answers
that argued with themselves ("Next Friday is December 12… Wait—let me check"). After: the clock's sentence, in about a
millisecond (LFM3 took 4.3 s). The general agent's own sets are unchanged (30/30 and 26/26 replies with nothing unasked,
no key fact missing); their two day counts are now the clock's ("How many days until New Year?": 22, was 47).

Raw: [`general/dates-*`](general/), [`general/dev-daycount.jsonl`](general/dev-daycount.jsonl),
[`general/heldout-daycount.jsonl`](general/heldout-daycount.jsonl).

## Limits

- Only the phrasings in `DayCount`'s rules: "How far off is Christmas?" or "Is Christmas on a weekend?" still go to LFM3.
- Public days are the UK's common ones and Easter by the Western churches' rule; Mother's Day, Thanksgiving, Diwali and
  other days aren't known.
- The sets' answers are for 10 December 2026: run on another day, the scorer's numbers no longer fit.
