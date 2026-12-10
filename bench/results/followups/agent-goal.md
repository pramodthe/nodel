# Nodel's own goal: no promise slips by

The goal of a persistent agent, as LangChain's "Building persistent agents" puts it, is an outcome the agent works
toward over days, not a task. Nodel's is about check-ins: **no promise the user writes down slips by**. Nodel measures
it every week and changes how it asks when it falls short. Rules only (`agent/loop/LoopGoal.kt`), so it runs in the
background check-in loop. 10 December 2026.

## The measure

Of the promises whose day fell in the 4 weeks before the last one (so each had a week), how many were closed within
7 days of their day: answered Done or Drop it, or shown done by a note, a text or a ticked to-do. The aim is 80%.

The others are sorted by how they slipped:
- **never asked:** the day's budget went to other check-ins, or they were paused;
- **asked, never answered;**
- **"Not yet", then nothing.**

## What Nodel may change

One thing at a time, each aimed at one way of slipping:

| Way promises slipped | Change |
|---|---|
| Never asked | Questions go before appointments and repeats in the day's budget |
| Asked, never answered | An unanswered question is asked once more, 2 days later |
| "Not yet", then nothing | Asked again the next day, not 3 days later |

**The weekly look.** It happens on the first check-in of a week (`LoopRunner.goalWeek`).
- **Starting a change.** Below the aim, with at least 3 promises to judge, Nodel turns on the change for the commonest
  way promises slipped. It skips a change undone in the last 8 weeks.
- **Judging it.** After 2 weeks, it scores the promises due since the change started. It keeps the change if they
  reached the aim or rose by 10 points, and undoes it otherwise.
- **Limits.** Only one change is ever being tried. No change sends more than the day's budget or posts in quiet hours;
  each only reorders or re-times questions.

**Governance.** You → Check-ins → **Nodel's goal** shows:
- the goal and this week's score;
- what Nodel may change;
- every change it made, with why, and Undo on those in force;
- the switch "Let Nodel change how it asks", which stops it and undoes everything in force.

The state is kept in the loop's preferences (`LoopGoalStore`). Your week has a line for it too.

## Checked

`LoopGoalTest`, 10 tests:
- **The score.** Closed in time, or late, never asked, unanswered, "Not yet", too recent to judge.
- **The change it picks.** The one for the commonest way of slipping; once a week; not judged before two weeks.
- **Judging.** Kept when it helped, undone when not, still trying when too few promises came due since.
- **The user's Undo.**
- **What each change does to the rules.** `nextAsking`, `askDay`, `Pacing.decide`.
- **12 weeks of two users:**
  - One ignores a question the first time but answers the second. Nodel turns on "ask once more", keeps it, and reaches
    the aim.
  - One never answers. Each change is tried, judged and undone, one at a time, never retried within 8 weeks.

**On the phone**, on Maya's outcomes as of 10 December (`--es goal_week 2026-12-10`):
- Nodel scored itself 5 of 7 promises closed in time (71%).
- Both misses were "Not yet, then nothing": telling the surgery and returning Priya's book. So it turned on asking
  again the next day.
- The dialog showed the change with its reason, and Undo turned it off ("you undid it").

## Limits

- **A few promises a month make a noisy score.** A change can be kept or undone by chance. The 3-promise minimum and
  the 2-week trial only soften that.
- **The score can't tell a promise forgotten from one done without telling Nodel.** It counts what the user answered,
  wrote or ticked.
- **Its levers are three, all about asking.** It can't, for example, choose a different wording or channel.
