# Ticked to-dos close promises

The fourth part of follow-ups that close loops. Ticking off a to-do about one of your promises ("Send Tom the Leeds
deck") now counts as doing it. Check-ins don't ask about it, and Ask answers "Did I send Tom the Leeds deck?" with
"Yes: you ticked off the to-do “Send Tom the Leeds deck” on 21 Nov". 10 December 2026.

## How

- **One tick path.** Home, the To-dos screen and Ask's "mark it done" all tick through `ReminderScheduler.tick`. It
  keeps when the to-do was ticked (`Action.done_at`, NodelDatabase v7, migrated without loss), stops its reminder and
  wakes check-ins.
- **Matching by words** (`FollowUpRules.tickedBy`). A to-do says what, not that it was done, so it's matched on its
  words:
  - the promise's own verb with one word of what it's about, or its person ("Visit Mum");
  - or two of its words;
  - a to-do with another verb is another thing;
  - a promise that lists several things ("tell the surgery, the bank and Harbour Mutual") needs all of them;
  - a to-do with no verb does for a job whose verb says little ("get the invitations done").
- **Only to-dos ticked from the day the promise was written count.** A ticked to-do overrides "Not yet", like a note
  that shows it done. Opening the to-do again takes that "done" away.

## Measured

11 labelled to-dos (`testdata/maya/todos.jsonl`, written before the rule; `FollowUpTodosTest`), against Maya's
promises, decided as on 10 December:

| | Result |
|---|---|
| To-dos that should close a promise | 4 of 4 close it; 2 more were already closed by a note |
| To-dos that shouldn't | 0 of 5 close one: unrelated, another verb ("Send Mum a birthday card"), one of three things ("Tell the bank my new address"), never ticked |

The labels are a development set only, with no held-out set. One rule was changed after the first run: t03, "Invitations
for Mum's 60th", was missed because that job is grouped with "design the invitations", so now one light verb in the
group is enough.

**On the phone** (debug `--es todo_done`, `todo_open`, `todo_remove`):
- Ticking "Return Priya's Overstory" closed "Did you return Priya's copy of The Overstory?", which Maya had answered
  Not yet.
- Ticking "Tell the bank my new address" left "tell the surgery, the bank and Harbour Mutual" at Not yet.
- Ask answered "Yes: you ticked off the to-do “Return Priya's Overstory” on 10 Dec."
- Opening the to-do again took the answer away.

## Limits

- **Words, not meaning.** A to-do worded unlike the promise ("Deck → Tom") isn't matched. Then Nodel asks, which costs
  a tap.
- **Opening a to-do again doesn't bring back an earlier "Not yet".** The question is simply open again.
- **Only to-dos ticked after this change count,** since older ones have no tick time.
