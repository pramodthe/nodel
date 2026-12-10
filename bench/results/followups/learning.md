# What check-ins learn from the answers

The third part of follow-ups that close loops (Phase 1 of making Nodel persistent). Check-ins already changed how
many notifications they send a day from what the user did with them (the budget, 1 to 3). Now they also learn which
kinds aren't wanted and when questions get answered. `agent/loop/LoopLearning.kt`; rules only, like the rest of the
loop, so it works with Nodel closed. 10 December 2026.

## The rules

Both are worked out again on every run from the outbox's history (what was sent, and what the user did with it), so
there is no new state to keep:
- **A kind that isn't wanted pauses.**
  - When it pauses: the user swiped away, or left unanswered for 2 days, 3 of the last 4 messages of one kind
    (appointment reminders, repeat prescription nudges, questions about what they said they'd do).
  - For how long: that kind isn't sent for 14 days, and starts again with a clean slate after.
  - The other kinds go on. "Not now" counts neither way.
  - Queued messages of a paused kind are dropped, and "What check-ins did" says why: "appointment reminders paused
    until Mon 30 Nov (you swiped away or didn't answer 3 of the last 4)".
- **Questions come when the user answers them.**
  - The hour: a question about what the user said they'd do is asked at the middle hour of the last 5 answered from
    their notification (Done, Not yet, Drop it, or opened), once there are 3.
  - Limits on the hour: it is kept between 08:00 and 21:00, so never in quiet hours. Until there are 3 answers, it is
    09:00.
  - Questions already set to go at the old hour move with it: `LoopDao.moveUnfired`. A question's timer is set when it
    is first planned, days ahead, so without this the new hour would only reach questions planned after it was
    learned.

## The replay

`LoopLearningTest.eightWeeks` replays 2 November to 28 December hour by hour, with a fake clock, through the loop's own
rules (`LoopRules`, `Pacing`, `Budget`). Its user:
- swipes away the weekly physio reminder an hour after it comes;
- taps the two repeat-prescription nudges;
- answers every question at about 20:10, or 10 minutes after it comes if it comes later.

What happened (26 notifications in 8 weeks, never in quiet hours or over the day's budget):

| When | What |
|---|---|
| 2, 9, 16 Nov | Physio reminders, swiped away |
| 16 Nov, 19:00 | Appointment reminders pause until 30 Nov |
| 23 Nov | No physio reminder |
| 20 Nov | The repeat nudge goes during the pause |
| 30 Nov, 21:00 | The physio reminder comes back (the pause ended at 19:00; the appointment is the next morning) |
| 30 Nov, 7 and 14 Dec | Swiped away again, so a second pause: no reminder on 21 Dec |
| 3, 6, 9 Nov | Questions at 09:00, answered at 20:10 |
| From 12 Nov | Every question at 20:00 (15 of them) |

The other tests check one rule at a time:
- 2 of 4, or "Not now", don't pause;
- an old swipe falls out of the last four;
- 2 days unanswered counts only once the 2 days are up;
- after a pause, one swipe isn't three;
- the hour needs 3 answers and uses only the last 5;
- a swiped question, or another kind's answer, says nothing about the hour.

## On the phone

A quick check that the runner, its database queries and the log work, on Maya's data:
1. `--ez loop_now true`, then `--ez loop_post_now true` and `--es loop_answer ignored`: three appointment reminders
   swiped away.
2. The appointment reminder still waiting was dropped: "Dropped 1: appointment reminders are paused".
3. `--ez loop_plan true` logged "Looked at your documents and prescriptions: 4 coming up, appointment reminders paused
   until Thu 24 Dec (you swiped away or didn't answer 3 of the last 4)", down from 8.
4. The follow-up question waiting stayed in the queue for the next day's budget.
5. `--ez loop_reset true` cleared it afterwards.

The ask hour wasn't checked on the phone: it needs three answers on three days.

## Limits

- **Measured on a script, not on a person.** Real answers come one tap at a time over weeks, and no real person's
  history is used in tests, so whether 3 of 4, 14 days and the middle hour are the right numbers isn't known. They
  were chosen, not measured.
- **A notification left unseen for 2 days counts as unwanted.** Someone who reads check-ins but never taps or swipes
  them would see each kind pause.
- **A pause can't be ended early.** Switching the kind off and on doesn't end it either.
- **Only the last 90 days count.** The loop's own database starts afresh when its schema changes, which forgets what
  was learned. The answers to questions stay in Nodel's database either way.
