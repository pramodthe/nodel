# Supersession (task 40, R25.3–25.4) — 2026-11-22

Reference device, Maya memory (46 notes). `extract/Supersession.kt`: deterministic, no model call, recomputed over the whole memory after each note write (~ms).

**Rule:**
- **Candidates:** same fact type (Decision, Commitment, Observation, Instruction; events and purchases are never "replaced"), a newer date, and the same topic. Same topic means ≥ 2 shared content words in the normalised summaries, or 1 shared word plus a shared entity. A shared person alone does not count.
- **Accept** a candidate when one of these holds:
  - a change cue in the newer fact, or in the newer note's sentence about that topic ("Changed my mind about the Kemp Town flat");
  - a polarity flip on the same specific thing;
  - it resolves a tentative decision ("considering…");
  - a commitment is rescheduled (different day words, high similarity).
- **Ignored:** musings ("considering", "asked if I'd think again") never replace anything.

| Gold chain | Found |
|---|---|
| n27 "Decided not to go for the Kemp Town flat" → n29 "Changed my mind… take it together" | ✓ change cue |
| n28 "Considering splitting the Kemp Town flat" → n29 | ✓ change cue |
| "send the Leeds deck… Sunday night" (17 Nov) → "…Thursday night" (20 Nov) | ✓ rescheduled |

**3/3 found, 0 false positives** over all 102 facts. The first rule version produced 5 false positives, found by inspecting every pair:
- a shared person only (Mum);
- an accepted vs a declined *different* work request;
- a promise that was kept, not replaced ("answer Tom next week" → "turned down Leeds"); that is a `fulfils` link, task 41;
- a cue read from an unrelated sentence.

Each now has a unit test (`SupersessionTest`).

**Answers (answer.v4 + CHANGES section of the context packet):**
- "Did I end up taking the Kemp Town flat, and with whom?" → "You decided not to go for the kemp town flat initially due to financial constraints [2]. However, you later changed your mind and decided to take it with Priya…"
- "When is the Leeds deck due?" → before the CHANGES section, Nano reversed the order ("…a later promise was Sunday"). After: "You promised to send the Leeds deck by Thursday night [1]. This is the current commitment, as it replaced a promise to send it by Sunday night [2]."
- "What happened with the Kemp Town flat in October?" → GenUI Timeline: Oct 15 details; ~~Oct 19 declined~~ *changed Oct 27*; ~~Oct 24 considering~~ *changed Oct 27*; **Oct 27 took it with Priya**. A list that shows a replaced fact also pulls in its replacement, even when extraction did not link it to the same entity.

**Graph:** replaced facts get `valid_to`, plus a `LINK {kind:'supersedes'}` edge (newer → older). Single-valued relationships (`lives_in`, `works_at`, `partner_of`) get `valid_to` when a new value arrives. The Maya data has no such change yet.
