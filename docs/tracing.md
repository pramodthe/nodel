# Agent traces (debug builds)

Debug builds of Brain2 can send a trace of every turn to a self-hosted [Opik](https://github.com/comet-ml/opik)
(Apache-2.0) on your laptop: the router's decision, each agent, every Qwen / Needle / Fireworks call (prompt, output,
tokens, latency, Needle's confidence), retrieval, and each Relate graph traversal with its Cypher and row counts.

**Privacy.** Traces hold raw text, so they only go to `127.0.0.1` on the phone, which reaches the laptop only through
the USB cable (`adb reverse`). Release builds never trace; a debug build traces only while that port answers, and
checks again every 30 seconds. Nothing is sent anywhere else.

## Run it

```bash
# 1. Opik on the laptop (Docker). Usage reporting off: nothing leaves the laptop either.
git clone --depth 1 https://github.com/comet-ml/opik.git && cd opik
OPIK_USAGE_REPORT_ENABLED=false ./opik.sh          # UI at http://localhost:5173   (./opik.sh --stop to stop)

# 2. Phone over USB: forward the phone's port 5173 to the laptop, then use the debug build as usual.
adb reverse tcp:5173 tcp:5173
adb shell am start -n app.brain2/.MainActivity --es ask "'How is Tom connected to Rosa?'"
```

Open **Projects → brain2** in Opik. `adb logcat -s Brain2Trace` shows when tracing switches on or off.

## What a trace contains

| Span | Type | What it records |
|---|---|---|
| `turn` | trace | The question, and the intent the router chose |
| `router` | general | Intent and who decided (`rules`, `Needle`, `Qwen…`, `default`) |
| `memory_agent`, `general_agent`, `device_agent.*`, `actions_agent.*` | general / tool | The agent's input and outcome; `*.run` / `*.execute` are real actions |
| `qwen.<task>` | llm | Prompt, raw output, parsed JSON, tokens, latency, decode speed |
| `needle.<toolset>` | llm | Tool, arguments, confidence, and whether it cleared the 0.7 threshold |
| `fireworks.<task>` | llm | The redacted payload (what the cloud saw) and its reply |
| `retrieve` | tool | Ranked results with per-signal ranks and graph depth |
| `graph_context`, `graph.relations`, `graph.path`, `graph.two_hop` | tool | Relate traversals: relations found, path and hop count, facts per hop |
| `cypher`, `relate.transaction` | tool | Each Cypher statement, parameters, row count |
| `extract_note` | trace | Background extraction of one note |
| `genui` | general | The screen designed for the answer |

## Benches as experiments

With Opik running, a bench run is also an Opik **experiment**: each test case is a dataset item (stable id, so runs
line up row by row), each run of it is a trace with every step, and its scores sit on that trace. Compare runs in
**Experiments** (select two or more → Compare).

```bash
adb shell am start -n app.brain2/.MainActivity --es spike b14-pipeline   # also b14-needle, b14-llm, b14-held, b14 (all)
adb shell am start -n app.brain2/.MainActivity --es spike b15            # graph traversal by hop depth
adb shell am start -n app.brain2/.MainActivity --es spike b10            # relation extraction (no model calls)
adb shell am start -n app.brain2/.MainActivity --es spike b10-live:held  # live extraction, held-out notes (no writes; also b10-live, b10-live:n03,n16)
adb shell am start -n app.brain2/.MainActivity --es spike b2             # retrieval, 5 ranker configurations (20 Qwen parses)
adb shell am start -n app.brain2/.MainActivity --es spike b3             # answers (25 full Qwen turns, ~5 min on the NPU)
```

| Bench | Datasets | Scores |
|---|---|---|
| B14 device actions and routing | `b14-device`, `b14-negatives`, `b14-held-out`, `b14-held-out-negatives` | `exact`, `tool_correct`, `args_correct`, `route_correct`, `no_device_leak` (each with the reason when it fails) |
| B10.1 relation extraction | `b10-relations` (one case per golden note) | per note `edge_precision`, `edge_recall`, `exact` (extras and misses listed); run `precision`, `recall` |
| B10.2 live extraction (Qwen + validator, nothing written) | `b10-live`, `b10-live-heldout` | per note `edge_precision`, `edge_recall`, `exact`; the trace has Qwen's raw JSON and every relationship the validator dropped, with why; run `precision`, `recall`; metadata records prompt hash and grammar version |
| B2 retrieval | `b2-retrieval` (one experiment per ranker configuration) | per question `hit@5`, `reciprocal_rank` (top notes and parse in the output); run `recall_at_5`, `mrr` |
| B3 answers | `b3-answers` (each question is a full memory-agent trace) | `answered`, `key_points` (missing ones as the reason), `citation_valid`, `refused` (unanswerable questions), `on_device`; run `key_point_coverage`, `citation_validity`, `refusal_rate` |
| B15 graph traversal by hop depth (`--es spike b15`, no model calls, seconds) | `graph-hops` | `correct`, `hop0…hop5.correct`, `resolve/relation/chain/path.correct`, `sound` (0 only for a wrong answer, not a missing one), `recall`, `precision`, `path_exact`, `hops_match`, `edges_in_gold`, `alias_merged`; traces tagged `cause:ok/missing_node/missing_edge/wrong_answer` |

Run-level numbers (micro precision/recall, Recall@5, MRR) are experiment scores; per-case averages are Opik's own.
Each experiment's metadata records the configuration (rules on/off, Needle on/off, Needle threshold, models, device,
app version). Nothing is executed: B14 goes through the router, the device agent's understanding and validation only.

Code: `app/src/main/java/app/brain2/trace/Experiment.kt`, `app/src/main/java/app/brain2/trace/Tracing.kt` (`Tracing.span { }`, `Tracing.score(traceId, name, value)`).
