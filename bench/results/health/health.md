# Health questions on Maya's documents

`HealthBench` (`--es spike health`, debug builds) asks the 25 questions of `testdata/maya/health_questions.jsonl`
through Ask, as typed, over Maya's health documents: 4 lab reports (Sussex Pathology in February, June and November;
Brighton Health Diagnostics in September, a photo), the Boots label for levetiracetam, Preston Park Surgery's repeat
slip (colecalciferol, ferrous fumarate) and the Fernhill clinic letter. The questions were written from those documents
before Health answered from the graph: values, a value at a date, trends, results out of range, which lab or pharmacy,
medicine details, counts, and 5 the documents don't answer ("What was my TSH in 2025?", "What was my potassium in
November?": November's report has none).

An answerable question (20) scores the share of its key points in the reply's text. What the card adds is scored apart:
its data holds every value it can draw, so a short key point ("4", "28") can be found there by chance. A question the
documents don't answer is right when the reply says Nodel doesn't have it. realme GT 7 Pro, all on the phone.

| Run | Health answers from | Key points in the reply | (with the card) | All points | Not in the documents: said so | Median |
|---|---|---|---|---|---|---|
| 1 (7 Dec, baseline) | the documents, re-read by rules for each question | **45%** | 85% | 7/20 | **1/5** | 0.19 s |

**Run 1.** Health's answers follow one template over the latest report ("Your TSH was 6.8…, last time it was 5.1"), so
they fail when a question pins something down: "ferritin in June" gets November's 14; "how has my TSH changed" gives
two of the three values; "which labs", "which pharmacy dispensed my levetiracetam", "how many reports" and "which
results were out of range" aren't answered in the text (the card shows some of it). The traps get a value from the
wrong report: "TSH in 2025" gets 2026's, "potassium in November" gets September's 4.3.

Raw output: [`health-run1.txt`](health-run1.txt).
