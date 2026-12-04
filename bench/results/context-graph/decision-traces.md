# Decision traces (task 41, R25.5–25.6) — 2026-11-22

Reference device, Maya memory. `extract/Traces.kt`: deterministic, recomputed together with supersession after every note write.

**Links found on the device**

| Kind | Link | Judgement |
|---|---|---|
| fulfils | "Owe Priya £40 for concert tickets" (Apr 11) ← "Paid Priya back £40" (Nov 2) | ✓ |
| fulfils | "Promise to finish The Overstory before the book club" (Aug 9) ← "Finished The Overstory" (Nov 19) | ✓ |
| fulfils | "Call Daniel on Thursday to ask about the rent" ← "Called Daniel about the flat like I said I would" (Oct 15) | ✓ |
| fulfils | "Split a £300 holding deposit…" ← "Paid Rosa my half of the holding deposit, £150" (Nov 4) | ✓ |
| led_to | "Decided to walk to work instead of the gym" → "Cancelled gym membership £34/month" | ✓ |
| led_to | "Turned down the Leeds relocation" → "Tom took the Leeds answer better than expected" (8 days later) | ✓ |
| led_to | "Agreed 24 icons for £950" → "Complete the icons by 31 Oct" | ✓ |
| led_to | "Decided to give an answer to Tom next week" / "Tom requested an answer by Friday" → "Tom took the Leeds answer…" | plausible |
| led_to | "Decided to design invitations" → "Will design invitations for Mum's surprise lunch" | restatement |

Still open, and correctly left open: "Need to return Priya's copy of The Overstory".

**False links caught while building, each now a unit test (`TracesTest`):**
- "Finished The Overstory… cried at the end, **as promised**" first marked "return Priya's copy" as kept. Now the promise's own verb must appear in completed form (return → returned, owe → paid back, call → called, split → paid my half).
- Same-note events were linked as consequences of the decision they had actually *caused* ("drinks with Priya" → "considering splitting the flat"; "Gemma rang about the rebrand" → "not pursuing the rebrand").
- "Accepted… **despite** feeling drained" was a *because*.

**Why questions (WHY lines in the context packet + DecisionCard in GenUI):**

| Question (gold key points) | On-device answer |
|---|---|
| Why did I turn down the Leeds job? (friends, neurologist) | "…because the trip back to see Mum would be four hours, all my friends were already there, and you would have to find a new neurologist" ✓ |
| Why did I first decide against the Kemp Town flat? (£1,150) | "…the monthly cost of £1,150 on your own was more than half your take-home pay" ✓ |
| Why did I cancel my gym membership? (£34, twice) | "…because you decided to walk to work instead… because you actually enjoy it" — partial (no £34 / twice) |

The DecisionCard shows the decision, the reason in the user's own words, what it led to, and whether it later changed.

**Brain2 promises in answers:**
- "What do I need to do for Priya?" first answered "You need to pay Priya back £40 [3]". Source [3] was literally "Paid Priya back the £40… Finally."; Nano misread the completion. The TRACES/KEPT line did not fix it either.
- An on-device check now drops any sentence that presents something as still to do while citing only sources that show it was done. After it: "You need to return her copy of The Overstory [4]." ✓
- The promise card reads "3 open · 1 kept".
