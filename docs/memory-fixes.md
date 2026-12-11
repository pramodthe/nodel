# Memory problems we found, and how we fixed them

Nodel's memory is a Relate graph on the phone, written by [relate-memory](https://github.com/pramodthe/relate-memory).
These are problems we found in it, on Maya's synthetic data on the reference phone. Each has what we saw, why it
happened, the fix, and the counts before and after.

## 1. A note saved only in part was never learned

**What we saw.** Running a public benchmark ([LoCoMo](https://github.com/snap-research/locomo)), memory reported all of a
conversation's notes as learned within a second, with 0 facts. Some notes had no parts. Others had parts marked neither
"waiting to be learned" nor "learned".

**Why.** Memory saves a note in steps:
1. the note, with a fingerprint of its text;
2. each part;
3. the parts, marked as waiting.

The steps don't run in one transaction. When Android killed Nodel between them, the note kept its fingerprint but lost
its parts or their marks. The next save of the same text matched the fingerprint, counted as "unchanged", and saved
nothing. So the note was never learned. ColorOS kills apps in the background, so this can happen to real notes.

**Fix.**
- relate-memory writes the fingerprint last, after every part is saved and marked (`Sources.save`). A save stopped
  part way leaves no fingerprint, and the next save of the same text saves it whole.
- Nodel's start-up sync finds sources left half-saved by older versions, and saves them again from scratch
  (`SourceSync.halfSaved`). Nothing had been learned from them, so nothing is lost.

**Result.**
- A relate-memory test stops a save between two parts. It fails without the fix and passes with it.
- On the phone, two test notes were broken both ways (`--es source_break`). At the next start both were saved again and
  learned into 5 and 2 facts. None of Maya's other sources was flagged.

## 2. Memory's history recorded changes that never happened

**What we saw.** Maya's memory held 122 facts.
- **Every recorded change was false**, 7 of 7:
  - 6 were a shop's street and its city replacing each other ("Boots Pharmacy is at North Street" ↔ "is at
    Brighton"), all from one receipt, in the same second;
  - 1 was "Sam knows you" replaced by itself, ending on 5 July, before it started on 24 October.
- **Every ended fact was wrongly ended**, 10 of 10:
  - the 6 above;
  - "you want to work at Halcyon", by a note about a flat;
  - "you want to work at Northlight", by a note about Halcyon's rebrand (Maya still works at Northlight);
  - "Dr Okafor booked the November appointment", by the clinic letter that confirms it;
  - "Sam knows you", by "Talked about her breakup with Sam".
- **4 facts started in the future**, from 11 to 15 December. "Tom knows you" was one of them, though Maya's notes say it
  in March.
- **Start dates depended on which note was learned first.** "You live in Brighton" started on 10 November, though Maya's
  note of 1 March says it.

**Why.** Storing and sorting by date worked. The decisions before storing were wrong:
1. **Two values in one message ended each other.** A shop has one location, so a new location ends the old one. The
   receipt gave two at once, the street and the city, and each ended the other.
2. **Notes aren't learned in date order.** An older note could end a newer fact, so it ended before it started. An
   older note could also bring an ended fact back with a later start. And a fact started at whichever of its notes was
   learned first.
3. **Forgetting a note didn't take back what it did to dates.** Test notes dated 15 December brought "Tom knows you"
   back after a false ending, then were deleted. The fact stayed current from 15 December.
4. **Endings were trusted without the message naming them.** The phone's yes/no model ended facts about things a
   message never mentioned ("Northlight" for a note about Halcyon). It also ended lasting relationships ("Sam knows you",
   for "her breakup with Sam").

**Fix.**
- relate-memory (`entities_cypher.py`, `sources_cypher.py`; Kotlin's queries are generated from them):
  - facts one message states don't end each other;
  - no ending applies to a fact that began after the message;
  - only a statement made after a fact ended brings it back;
  - a fact starts at its oldest statement;
  - forgetting a note moves a start it gave to the oldest remaining statement, and ends again a fact it brought back.
- Nodel (`LfmExtraction.endable`):
  - an ending counts only when the message names both sides of the fact;
  - knowing someone, family ties, other names and past events end only as corrections ("Tom was never my brother").

**Result.** Measured on the phone, after relearning the 23 notes and documents behind those facts:

| | Before | After |
|---|---|---|
| False changes ("X was replaced by Y") | 7 | 0 |
| Ended facts | 10, all wrong | 0 |
| Facts starting in the future | 4 | 0 |
| Facts ending before they start | 1 | 0 |
| Facts no message states | 1 | 0 |
| Facts | 122 | 118 |

- **No real fact was lost.** The 4 that went:
  - "Gemma works as tea" and "you are at the bathroom floor", junk the model didn't say again;
  - "Daniel knows you", dated 11 December from a test note since removed, which Maya's own notes don't teach again;
  - "Daniel booked a gig", which no message stated any more. A deleted test chat had left it, and it was removed with
    `--ez memory_drop_unstated true --ez apply true`.
- **13 facts now start at their oldest note.** Examples: "you live in Brighton" moved from 10 November to 1 March,
  "Tom knows you" from 15 December to 2 March, and the Boots receipt's facts from 10 to 20 November.

**Tests.**
- relate-memory's `TemporalEndingsTest` has 8 cases. 6 fail without their fix. The other 2 guard what must still work:
  a real move (an office from Leeds to York) still ends the old place, and a fact brought back keeps its new start.
  All 103 of the library's Kotlin tests pass.
- Nodel's `EndedFactsTest` uses Maya's own sentences.

**Limits.**
- Maya's notes hold no real change, so the phone run shows that false endings are gone, not that real ones are caught.
  Real endings are covered by the tests ("I moved out of Hove last week").
- An ending must now name both sides. "I left last week" doesn't end "you work at Northlight".
- When a forgotten note had brought a fact back, the fact ends again as "changed", even if it first ended as a
  correction. It also loses its link to the fact that replaced it.

## 3. A move announced for later ended the old home the day it was written

On 20 November Maya wrote "From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton". Memory kept the new
address from 9 January, but ended her current flat, 41 Ditchling Rise, on 20 November: until 9 January it said she
lived nowhere. d1 said the flat ended, and the naming check let it through ("Flat" and "Brighton" are words of both
addresses).

**Fix** (relate-memory 0.3.1, "planned endings"). A change whose replacement starts later only plans the ending: the old
fact stays current, with `ends_at` (the replacement's start), and memory ends it on that day as changed, linked to its
replacement (`settleEndings`, after each message is learned; Nodel also calls it each time it comes to the front, since
a day can pass with nothing learned). A correction still ends a fact at once; forgetting the note drops the plan. A fact
0.3.0 ended this way is current again with the plan the first time it runs.

**On the phone.** Maya's flat is current again, ending on 9 January 2027, when Flat 2, 14 Marlow Terrace starts.

**Tests.** 4 new Python and 3 new Kotlin cases in relate-memory's temporal tests (a move announced for 2099 keeps the old
home; one announced for 9 January 2021 ends it on that day; forgetting the note drops the plan; a 0.3.0 early ending
is repaired). Python 114 and Kotlin 110 pass.

## Not fixed yet

- A fact has one date: when it became true, or for a document, the day it was added. Keeping both, "true from" and
  "recorded at", would let memory tell a document's old news from a change.
- Ask quotes the notes it finds without checking whether memory knows the fact changed since.
