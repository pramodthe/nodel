# Evaluating Brain2: why the memory is a graph, and what we measured

Brain2 keeps a private second brain on an Android phone. Its memory is a **context graph in an embedded Relate by Neo4j
database**, built on the phone from the user's own notes. This page records the research behind that choice: the
questions a personal memory has to answer, how we measured each part of the system, what the numbers show, and where
it still falls short.

Everything here was measured on one phone (realme GT 7 Pro, Snapdragon 8 Elite) on 2026-11-24, with every step traced
into a self-hosted [Opik](https://github.com/comet-ml/opik) on the developer's laptop. The data is the synthetic
"Maya" dataset in [`testdata/maya`](../testdata/maya); nothing here is real personal data.

## Summary

| Question | Answer | Evidence |
|---|---|---|
| Does Relate return the right answer when the graph holds the facts? | **Yes, always.** Every answer returned was correct (precision 1.0), every path had the golden length, no invented connections. | B15, 46 queries, 0–5 hops |
| Is it fast enough on a phone? | **Yes.** Single traversals take 1–15 ms, a two-hop neighbourhood about 20–60 ms, inside a turn that takes seconds. | Traces; [Relate on Android](../bench/results/relate/relate-on-android.md) |
| Does the graph answer what text search can't? | **Yes.** "How is Tom connected to Rosa?" spans notes seven months apart; the answer is the cited typed path, written with **no model call**. | Trace of that turn |
| Does the graph help retrieval? | **Yes, as a signal.** Graph-only retrieval finds the right note in the top 5 for 80–85% of questions, with no text matching; adding it to keywords raises MRR (0.71 → 0.71–0.74). | B2 |
| What limits answer quality today? | **Building the graph, not querying it.** Every B15 failure is a node or edge extraction never created. Fixes found through the traces took the stored relationships from 93.3% / 60.9% (precision / recall) to 100% / 73.9% and B15 from 24/46 to 30/46, at half the extraction time per note. | B15 failure causes, B10.1, B10.2, 3.7 |

## 1. The use case: what a personal memory has to answer

People ask their memory questions about **people and how they connect**, not only about words:

| Kind | Example (Maya's data) | What answering needs |
|---|---|---|
| Who is someone | "Who is Daniel?" | Typed relationships with the quote that states them |
| Connection | "How is Tom connected to Rosa?" | A path across notes: Tom appears in March, Rosa in October; **no note mentions both** |
| Multi-hop | "Where does Mum's sister live?", "What's the phone number for Daniel's sister?" | Follow a relationship, then look up the other person |
| What changed, and why | "Did I end up taking the Kemp Town flat, and with whom?" | Facts that replace earlier ones, decisions with their reasons |

Keyword or vector search retrieves passages that *contain* the right words. It has no notion of "Rosa is Daniel's
sister" as a fact that can be followed, so connection and multi-hop questions fall apart across notes. A graph stores
exactly that, and Cypher can follow it: `shortestPath` for connections, typed patterns for "Mum's sister's town".

**Why embedded, on the phone.** The notes hold diagnoses, money and other people's secrets, so the graph has to live
where the notes are. A phone can't run a database server; Relate runs in-process as a single file (`brain2.rl`), which
also makes the whole memory one file the user can export and open on a laptop (`relate`, or read-only over MCP).
Relate ships no Android build; Brain2 cross-compiles its Rust engine for `arm64-v8a` with no engine changes (README,
"Built on Relate by Neo4j").

## 2. How we measured

```mermaid
flowchart LR
    G[Golden data<br/>testdata/maya] --> B[Bench on the phone<br/>--es spike …]
    B --> T[Every step traced<br/>router · agents · Qwen / Needle · Cypher]
    T -->|USB only<br/>adb reverse| O[Opik on the laptop<br/>experiments + scores]
```

- **Golden data** (synthetic): 40 notes; 25 questions with the notes that hold each answer and the key points a
  correct answer must contain (5 are unanswerable); 23 relationships, each with the quote that states it; 46 graph
  queries at 0–5 hops **generated** from those relationships by
  [`scripts/make_graph_queries.py`](../scripts/make_graph_queries.py), so they can't drift from them; 8 **held-out**
  notes (13 relationships), written before any tuning and never used for it; 100 device-agent requests.
- **Tracing.** Debug builds record every turn as a tree of spans (router decision, each agent, every model call with
  prompt, output, tokens and latency, every graph traversal down to its Cypher) and send it to `127.0.0.1` on the phone,
  which reaches the laptop only through the USB cable. Release builds never trace. See [`tracing.md`](tracing.md).
- **Experiments.** Each bench run is an Opik experiment: one trace per test case, scored, with the reason when a case
  fails, and the run's configuration (models, thresholds, prompt and grammar versions) in its metadata, so runs can be
  compared case by case.

| Bench | Measures | Model calls |
|---|---|---|
| **B15** graph traversal | Relate traversals by hop depth over the live graph: entity lookup, relationships, typed patterns, shortest paths, negatives | none |
| **B10.1** stored relationships | Relationships in the phone's record vs the golden ones | none |
| **B10.2** live extraction | The current extractor on golden or held-out notes, nothing written | Qwen per note |
| **B2** retrieval | Recall@5 and MRR, five ranker configurations | Qwen question parse |
| **B3** answers | Key points, citation validity, refusals, end to end | Qwen parse + answer |
| **B14** device agent | Routing, tool choice and arguments; nothing is executed | rules → Needle → Qwen |

## 3. Results

### 3.1 Relate's traversals are exact (B15)

46 queries over the phone's live graph. Each failure is classified: the graph **lacks** the node or edge, or the graph
**returned something wrong**.

| Hops | 0 (find the entity) | 1 | 2 | 3 | 4 | 5 | no path expected | All |
|---|---|---|---|---|---|---|---|---|
| Correct, first graph | 6/8 | 6/13 | 6/14 | 3/6 | 1/2 | 0/1 | 2/2 | 24/46 |
| **Correct, rebuilt graph (3.7)** | **7/8** | **9/13** | **7/14** | **4/6** | 1/2 | 0/1 | 2/2 | **30/46** |

| Score | Value |
|---|---|
| Precision of returned answers (chains) | **1.0** |
| Paths with the golden hop count / edges all golden | **1.0 / 1.0** |
| False paths on the negatives | **0** |
| Failures caused by a missing node / missing edge / wrong answer | 9 / 12 / **1** (rebuilt graph: 1 / 14 / **1**) |

The one "wrong answer" is entity resolution, not traversal: the nickname "Pri" became a separate place instead of
Priya. Accuracy falls with depth only because a longer route needs more edges, so it is likelier that one of them was
never extracted. Relate itself did not return a wrong result.

### 3.2 The graph answers connection questions without a model (traces)

"How is Tom connected to Rosa?", one turn on the phone (7.7 s):

| Step | Time |
|---|---|
| Router (rules) | 7 ms |
| Qwen parses the question on the NPU | 7,457 ms |
| Retrieval, including the graph's two-hop neighbourhood | 104 ms (two-hop: 47 ms) |
| Graph context: relationships + `shortestPath` | 43 ms (path: 2 ms) |
| Answer | written from the path, **no model call** |

> Tom is connected to Rosa in 4 steps: you and Tom are colleagues [1]; you and Priya are friends [3]; Daniel and Priya
> are friends [4]; Rosa is Daniel's sister [2].

Every step is a cited relationship with its quote. Compare "Who is Daniel?", where the on-device model writes the
answer: the graph context said correctly "Rosa is Daniel's sister", and the model wrote "Daniel is also the sister of
Rosa". When the graph holds the answer, writing it from the graph is both faster and more reliable than a small model.

### 3.3 The graph as a retrieval signal (B2)

20 answerable questions, top 20 results. "Now" is the rebuilt graph (3.7) with the retrieval fixes below, two runs:

| Ranker | Recall@5, first graph | MRR, first graph | **Recall@5, now** | **MRR, now** |
|---|---|---|---|---|
| Keyword only | 85% | 0.637 | **95%** | 0.710–0.718 |
| Graph only | 75% | 0.511 | **80–85%** | 0.549–0.586 |
| Keyword + graph | 80% | 0.665 | **90%** | **0.709–0.743** |
| Hybrid (keyword + graph + vector) | 80% | 0.665 | 90% | 0.709–0.743 |
| Vector only | 0% | 0 | 0% | 0 |

Graph-only retrieval, which matches no text at all, puts the right note in the top 5 for four questions in five.
Combined with keywords it ranks the right note higher on average, though it can push one question out of the top 5.
Vector scores are 0 because no embedding model was installed on the phone during these runs, so "hybrid" equals
keyword + graph here. Repeated runs differ by about one question, because the on-device question parser is not
perfectly repeatable on the NPU (the same question came back as `recall_fact` in one run and `people` in another).

### 3.4 End to end (B3)

25 questions, all answered on the phone:

| Score | First graph | **Now** (3 runs) |
|---|---|---|
| Key-point coverage | 59.4% | **78.1–84.4%** |
| Citation validity (an answer cites a note that holds the evidence) | 100% | 94.4–94.7% |
| Correct refusals (unanswerable questions) | 4/5 | 3/5–4/5 |
| p50 latency | 10.0 s | 8.5–10.3 s |

The refusals counted as misses are prose refusals ("the sources do not state a reason why they broke up [1]"); the
scorer only accepts the explicit not-found answer. The invalid citations are the model's: it cited the note where the
user finished *The Overstory* to answer why Priya wanted them to finish it. Key points are matched as exact text, so
"November 26" misses "26 november"; the scorer is strict on purpose, to stay comparable across runs.

### 3.5 Building the graph is the bottleneck (B10.1, B10.2)

The phone's stored relationships against the golden 23: **precision 93.3%, recall 60.9%**. The one extra edge is
"You colleague_of Tom"; the nine missing ones (places someone lives, works_at, client_of, owns, ex_partner_of,
part_of, a shop's town) are exactly the gaps B15 traced its failures to.

The traces made the causes visible:

- **A grammar bug, found and fixed.** The on-device model's JSON is grammar-constrained. The grammar allowed 3
  whitespace characters before a list's first item but 6 for an empty list, and the model indents by 4, so every
  entity list came out empty: places like Hove never became nodes. Raising the limit fixed it (`gbnf.v2`); the device
  agent bench was unchanged (53/54).
- **Relationship recall.** With the fix, live extraction (B10.2) is precise (100% on what it returns) but finds 31%
  of the held-out relationships. Where it fails, the model usually never proposes the relationship. The validator's
  evidence checks mostly drop wrong proposals; where they dropped correct ones ("Bea, who runs the print studio at
  Halcyon"), the evidence wording was widened.
- **A full re-extraction was not better.** Re-extracting all 40 notes with the current pipeline lowered B15 from 24/46
  to 17/46 (it lost "her friend Daniel", which carried most multi-hop paths) and B10.1 to 81%/57%. The stored graph was
  restored; extraction improvements are now checked note by note with B10.2 and the held-out set before the stored
  graph is rebuilt.

**Fixes, measured before touching the stored graph.** The traces of that re-extraction pointed at four causes, each
fixed with unit tests on sentences outside the bench notes:

| Cause (from the traces) | Fix |
|---|---|
| Entity resolution merged "Brighton" into "42 Western Road, Brighton" (a shared word) | Surname-only matching applies to people only |
| "Her friend Daniel joined us": the model linked Daniel to the writer, which the validator rightly dropped | Rule: "her/his friend X", "his sister is called X" link X to the one person named just before, and say nothing when there are several |
| "Aunt Carol, Mum's younger sister" came out as "Carol is Mum's aunt" | A family role must be the one the quote states, and a role stated relative to the relationship's object wins ("Mum's … sister") |
| Filled entity lists made the JSON longer, and one note hit the 900-token output limit and was cut off | Limit raised to 1,500 tokens |

One fix needed fixing: the first version of the role check *corrected* a mismatched role to whatever role word the
quote held, which turned "Mum's younger sister" into "Mum is my sister". It now drops such a relationship instead,
which lets the rule's correct one through; B10.2 caught it on the phone before anything was written.

| Live extraction (B10.2), nothing written | Precision | Recall |
|---|---|---|
| Stored graph, the 15 notes with golden relationships | 93.3% (14/15) | 60.9% (14/23) |
| After the fixes above, same 15 notes | 94.1% (16/17) | 69.6% (16/23) |
| **After the speed changes (3.6), same 15 notes** | **100% (17/17)** | **73.9% (17/23)** |
| Held-out notes, before the fixes | 100% (4/4) | 30.8% (4/13) |
| Held-out notes, after the fixes above | 71.4% (5/7) | 38.5% (5/13) |
| **Held-out notes, after the speed changes** | **83.3% (5/6)** | **38.5% (5/13)** |

The fixes recover "Daniel friend_of Priya", the edge most multi-hop paths run through, and Carol's role. The
two held-out extras after the first fixes are borderline rather than invented ("Leila family_of(wife) Marcus" where the golden label is
partner_of; "Bea works_at the print studio" where it is Halcyon). The gains are 2 edges of 23 and 1 of 13, and live
extraction scores only the notes that have golden relationships, so false relationships elsewhere are not counted;
places someone lives, client_of, owns and part_of are still never proposed by the model.

### 3.6 Extraction speed: the model writes, the graph waits

Extraction was slow enough to matter: about 40 seconds a note, so rebuilding the graph from 40 notes took most of an
hour of NPU time, and the phone's thermal protection can stop the app before that. The traces (105 extraction calls)
showed where the time went:

- **It is all model output.** Qwen on the NPU writes a steady **14.5 tokens/s** (13.8–15.0 over every run, so no
  thermal throttling); reading the ~1,350-token prompt takes about 3 s. Time grows in a straight line with output
  length. Validation, entity resolution and the Relate transaction take milliseconds.
- **A quarter of the output carried nothing.** The model pretty-printed its JSON: newlines and indentation were 13% of
  the tokens. Empty optional fields (`"due": null`, `"reason": null`, about 9.5 per note) were another ~10%.
- **One call stalled for 27 minutes** in the runtime, with no time limit to stop it.

Changes (`gbnf.v3`): the grammar admits one-line JSON only (at most one space between tokens) and lets the model leave
out an optional field instead of writing null; null stays allowed, so the model is never forced to make up a value.
Each model call now has a time limit (30 s plus 0.15 s per allowed token; 255 s for extraction) after which the
runtime's stop call ends it and the drainer retries the note.

| Live extraction, same notes | Output tokens per note (median) | Seconds per note (median) |
|---|---|---|
| Pretty-printed JSON | 634 | 46.5 |
| **One-line JSON, optional fields omitted** | **259** | **19.7** (slowest 33 s) |

The shorter output first cost precision (83.3% on the 15 golden notes), and the traces showed why: different wording
from the model exposed three gaps in the validator, not a worse model. "Rosa family_of(sister) His" used a pronoun as
an endpoint; "Tom friend_of me" came from "all my friends are here", a sentence that doesn't name Tom; and "Carol,
Mum's younger sister" slipped past the rule because of "younger". The validator now rejects pronoun endpoints, needs
each named side in the quote's sentence (or, when that sentence has a pronoun, in one of the two before it: the rule
holds for 35 of the 36 golden relationships, and the 36th comes from the receipt rule), and the rule takes
adjectives and Mum or Dad as the owner. With those, precision and recall both rose (table in 3.5). The device agent
bench, which uses the same grammar, was unchanged: 53/54, 0/20.

### 3.7 Rebuilding the stored graph

With the fixes measured live (3.5, 3.6), the phone's 40 notes were re-extracted (`extract.v5`), with the phone awake
and the app in front. It took **26 minutes** for 39 notes (one note's extraction failed long before this and has no
facts in either graph), with the phone at most 44 °C. The new graph was compared with the old one before deciding
which to retain:

| Stored graph | B10.1 precision | B10.1 recall | B15 | Facts |
|---|---|---|---|---|
| First graph | 93.3% (14/15) | 60.9% (14/23) | 24/46 | 91 |
| **Rebuilt** | **100% (17/17)** | **73.9% (17/23)** | **30/46** | 140 |

Hove and Brighton are now nodes (the grammar fix), and "Priya ex_partner_of Sam" and "Gemma works_at Halcyon" are
edges. The 16 remaining B15 failures are the same gaps as before: places someone lives, client_of, owns, part_of, and
the nickname "Pri". The one wrong answer is still that nickname.

One slip on the way, caught by comparing backups: raising the rules version runs a one-time check over stored
relationships, and that check deleted three correct "Aunt Carol family_of(aunt) me" edges, because the quote "Aunt
Carol" has no "my". A family title the writer uses as a name now counts as the writer's own relative (`relrules.v8`),
and the first graph was restored and re-measured unchanged before the rebuild.

**What the rebuild exposed, and fixed.** The first B2/B3 runs on the rebuilt graph were *worse* (keyword 80%, key
points 43.8%), although its relationships were better. The traces showed four causes, none of them the graph:

| Cause (from the traces) | Fix |
|---|---|
| Keyword search scores facts and text chunks, but chunks were written only by the embedding step, and no embedding model was installed: notes were findable only through fact summaries ("Bought a desk lamp for £24.00" doesn't name the shop) | Notes are chunked without a model; embedding waits for one |
| The question parser, asked for "2 to 6" keywords, padded "Who is Sam?" with "diary" and "identity". The first graph's runs never saw this: the grammar bug (3.5) left every parsed list empty | Parsed keywords and names must appear in the question |
| With entity lists filled, the model listed "she", "hers", "sister", "8pm", "£60"…; privacy redaction then replaced every "she" with a token | Junk entities are rejected; a one-time cleanup deleted 20 stored ones |
| "Who is Sam?" was answered "your ex": Sam and Daniel carried a "relationship to the writer" label that belonged to Priya, and "Sam and Priya used to be partners" left room to misread | A label to the writer needs the note to say so; relationships between two others read "Sam is Priya's ex-partner" |

Each fix has unit tests built from the traced case. B10.1 and B15 were unchanged by them.

### 3.8 The device agent (B14)

54 phone requests and 20 messages that must not reach the device agent; nothing is executed. Exact tool and arguments
**53/54**, wrongly routed **0/20**. Traces explain the miss: for "Make it louder" the router's small model chose the
right meaning with confidence 0.009, so the request escalated to Qwen, which read "louder" as "maximum". The fix is a
rule, not a model change.

## 4. What this shows

1. **The graph is the right structure for this use case.** Connection and multi-hop questions cross notes written
   months apart; a typed graph answers them with a cited path, and Relate's traversals were exact in every case
   measured.
2. **Relate makes it possible on the phone.** An embedded, single-file graph with Cypher runs in milliseconds next to
   a model that takes seconds, keeps the memory on the device, and exports as one file.
3. **Quality now depends on what goes into the graph.** Querying is solved; extraction recall is the limit (73.9%
   of the golden relationships in the rebuilt graph, from 60.9%), and the evaluation setup measures each improvement before it touches the
   user's memory.

## 5. Limits

- **Small, synthetic data, one person, one phone.** 13–54 cases per bench; differences of one or two cases are noise.
- **We wrote the golden data.** The held-out notes reduce the risk of tuning to the test, but don't remove it.
  Public long-term-memory benchmarks (e.g. LoCoMo, LongMemEval) would be a stronger, independent test; they are
  future work.
- **No embedding model** was installed during these runs, so vector retrieval is untested here.
- **Rebuilding needs the user present.** Brain2 extracts only while the app is open, so a rebuild needs the phone
  awake and the app in front (26 minutes for 40 notes); an unattended attempt before 3.6 stopped at 9 notes when the
  screen went to sleep.
- **The phone's thermal protection ends long runs.** One bench run was stopped by the phone at 51 °C after 14 notes;
  benches now run in batches of five with a cool-down to 34.5 °C between them.
- Timings are single runs on a warm process.

## 6. Reproduce

```bash
# Laptop: Opik (usage reporting off)
git clone --depth 1 https://github.com/comet-ml/opik.git && cd opik && OPIK_USAGE_REPORT_ENABLED=false ./opik.sh
# Phone (debug build) over USB
adb reverse tcp:5173 tcp:5173
adb shell am start -n app.brain2/.MainActivity --es spike b15            # graph traversal (seconds, no model)
adb shell am start -n app.brain2/.MainActivity --es spike b10            # stored relationships (no model)
adb shell am start -n app.brain2/.MainActivity --es spike b2             # retrieval
adb shell am start -n app.brain2/.MainActivity --es spike b3             # answers (~5 min on the NPU)
adb shell am start -n app.brain2/.MainActivity --es spike b14-pipeline   # device agent
adb shell am start -n app.brain2/.MainActivity --es spike b10-live:held  # live extraction, held-out notes
```

Results: **http://localhost:5173 → Experiments** (compare runs case by case) and **Projects → brain2** (every trace).
