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
| 1 (7 Dec, baseline) | the documents, re-read by rules for each question | 45% | 85% | 7/20 | 1/5 | 0.19 s |
| 2 (7 Dec) | **Health's part of the memory graph**: d1 picks a graph function, code fills it in and writes the answer | **100%** | 100% | **20/20** | **5/5** | 0.50 s |
| held out, run once | the same, on 16 questions written after run 2 (`health_questions_heldout.jsonl`) | **100%** | 100% | **12/12** | **4/4** | 0.65 s |

**Run 1.** Health's answers follow one template over the latest report ("Your TSH was 6.8…, last time it was 5.1"), so
they fail when a question pins something down: "ferritin in June" gets November's 14; "how has my TSH changed" gives
two of the three values; "which labs", "which pharmacy dispensed my levetiracetam", "how many reports" and "which
results were out of range" aren't answered in the text (the card shows some of it). The traps get a value from the
wrong report: "TSH in 2025" gets 2026's, "potassium in November" gets September's 4.3.

**Run 2: answers from the graph** (`health/HealthAsk`). Each answer is one of eight fixed graph functions, each a
Cypher query over Health's nodes: one result (at a month, a year or the latest), a result over time, what was out of
range in a report, the reports, one report, one medicine, every medicine, and what came from a place. d1 chooses the
function among those that apply to what the question names; code fills in its arguments from the graph's own names (the
tests, medicines and places it holds) and a date read by rule; code writes the answer from the rows, so every number is
copied from a report. "What was my ferritin in June?" → "Your Ferritin on 15 June 2026 was 28 ug/L, inside the lab's
range (15–150)."; "How has my TSH changed this year?" → "3.9 on 10 February 2026, 5.1 on 15 June 2026 and 6.8 on 11
November 2026: going up"; and when nothing matches, it says so: "I don't have a Potassium result from November. Your
Potassium results are from 2 September 2026." The questions that went to other answers before ("When was my last blood
test?" to a pharmacy label's date; "Has my cholesterol gone up?" to the notes) now reach Health: Health's answer comes
first in Ask, and "cholesterol" said alone now names the total. Slower (0.5 s median): the graph is read and d1 asked.

**Held out.** 16 new questions, written after run 2 with other wording ("my June bloods", "where do I pick up my
levetiracetam", "my haemoglobin at the moment") and four new traps ("CRP in November": only September's report has CRP;
"which pharmacy dispensed my colecalciferol": the slip is from a surgery; "TSH in August"; "cortisol"), run once with
no change to the code: 12/12 and 4/4. Two passed less neatly than the score says: "Who did my September blood test?" and
"Which blood tests came from Sussex Pathology?" were answered with the list of all four reports (each with its lab and
date), not a sentence about that one.

**Read this honestly:** one author wrote the documents, both question sets and the graph functions; the questions are
about seven documents. Maya's 8 document questions and her 25 questions were unchanged by run 2 (8/8, 95%).

Raw output: [`health-run1.txt`](health-run1.txt), [`health-run2.txt`](health-run2.txt), [`health-heldout-run1.txt`](health-heldout-run1.txt).
