# Memory tidy (Phase 2)

Nodel looks after its memory by itself once a day (`memory/MemoryTidy.kt`). It runs as the user leaves Nodel, not at
night: on ColorOS a background job gets a few seconds and no model can start ([night spike](spike.md)). So it uses rules
and graph queries only. Measured on the reference phone with Maya's synthetic data, 11 December 2026.

## What it does

1. Copies memory to `files/backups/` once a week, keeping one copy. The copy is written as a part file and renamed when
   whole, so a copy cut short is never taken for a backup.
2. Removes leftover names: entities with no relationship except to the user. Nothing mentions them, no fact is about
   them, and no agent's record points to them.
3. Lists the current facts that their own messages don't support by the cue rule new facts get (`FactCues`). Home
   asks about them, one a day: "Still true: …?", answered Yes, No or Not sure.
4. Moves a document kept twice to the trash, keeping the one dated earliest. "Twice" means the same words and numbers
   in the same order. Marks and line breaks a reading catches differently ("***4417" or "****4417") and the line Nodel
   adds itself ("📷 Receipt from …") don't count. Home says so once, with "Put back".

## Why it asks instead of retiring facts

The plan was to retire facts the rules no longer support, with undo, and only if precision reached 97% or more. On
Maya's phone the rule doubts one fact, "you use Levetiracetam tablets", learned from a pharmacy receipt. The fact is
true: it's her epilepsy medicine. So retiring would have been right 0 times out of 1. Asking costs one tap, and a wrong
"No" can be seen in the graph's history.

## Measured

| Check | Result |
|---|---|
| Dry run (`--ez tidy_now true --ez dry_run true`) | 59 ms; would remove 1 leftover ("gig"); 1 fact to check; nothing changed |
| Leaving Nodel (Home button) | ran by itself, 2.9 s in all |
| Copy of memory | 566 MB in 1.15 s, same size as `memory.rl` |
| Leftovers removed | 1 ("gig", left after its only fact was removed) |
| Leaving again the same day | did not run |
| Home | "Still true: you use Levetiracetam tablets?", with the receipt it came from |
| Yes | card gone for good; the fact still current |
| No (its query, on an in-memory Relate graph) | ends the fact as "corrected" once; a second No changes nothing |
| Your week, 12–18 Oct (`--es week_review 2026-10-12`) | "New in memory: Daniel, Rosa." (Maya met Daniel on 12 Oct and heard of Rosa on 15 Oct) |

## Documents kept twice

Maya's documents were on the phone twice: the demo's eight (dated their own day) and the same files read again by the
`maya-docs` bench (dated the day they were added). Finance counted the copies, so Ask said £80.98 was spent at
Lighthouse Home Store, where the real total is £52.49, and Your week counted a Waitrose shop twice.

| Pair | Text | The check |
|---|---|---|
| Lighthouse receipt, lamp warranty, Boots label, Octopus bill | identical | copy |
| Argos receipt | one mark read differently ("***4417" or "****4417") | copy |
| Waitrose receipt | only Nodel's own line differs | copy |
| Southern tickets | different days (15 December, 27 November) | kept: another document |
| Fernhill clinic letters | two versions (next review 20 or 12 March) | kept: another document |

On the phone: the dry run listed the 6 copies in 0.9 s. The real run moved exactly those 6 (notes 152–155, 157, 160)
to the trash, and memory forgot the 2 facts only they taught. Finance then held the Lighthouse purchase and the
Waitrose shop once each, and Your week for 12–18 October said "You spent £10.75 on 1 thing." "Put back" brought all 6
back and the next dry run didn't flag them; they were then moved to the trash again for the demo. 

The two clinic letters disagreed because the demo drew its letter with dates relative to the day it ran (next review
20 March when drawn on 10 December), while Maya's own letter, which her questions are labelled against, says 12 March.
The demo now draws the letter with her letter's dates (`DocBench(demo = true)`). The redrawn letter differed from the
PDF only where a sentence wrapped onto two lines, so the check compares the words and numbers in order, not line by
line. The next run then kept the redrawn letter (dated 18 November, its own day) and moved the copy added on
10 December to the trash. One letter is left.

`TidyRulesTest` covers when it runs, the weekly copy, the log's wording and the card. `WeekRulesTest.memorysChangesFromNotes`
covers the memory lines.

## Limits

- There's no restore in the app: copy the backup over `files/memory.rl` with Nodel stopped. The copy doubles the
  space memory takes (566 MB more for Maya).
- "Changed in memory" was checked only by the unit test, because Maya's notes hold no real change.
- Home builds its brief when it opens, so a question the tidy adds shows up the next time Home is built.
- A photo of a receipt taken twice is read a little differently each time, so the copy check, which needs every word
  and number the same, may miss it. Sharing the same file twice is caught.
