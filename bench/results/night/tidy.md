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

`TidyRulesTest` covers when it runs, the weekly copy, the log's wording and the card. `WeekRulesTest.memorysChangesFromNotes`
covers the memory lines.

## Limits

- There's no restore in the app: copy the backup over `files/memory.rl` with Nodel stopped. The copy doubles the
  space memory takes (566 MB more for Maya).
- "Changed in memory" was checked only by the unit test, because Maya's notes hold no real change.
- Home builds its brief when it opens, so a question the tidy adds shows up the next time Home is built.
- The same week's money line counts a Waitrose receipt twice (£21.50 is £10.75 twice). Maya's documents are on the
  phone twice; that's a separate problem.
