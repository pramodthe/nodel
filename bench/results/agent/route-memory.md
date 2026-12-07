# The router remembers corrections

When Nodel sends a message to the wrong helper, Ask offers a correction: **Search my notes** under a general answer or
a phone command it couldn't do, **I was asking** under something it kept. Until 7 December a correction fixed that one
turn only; the same words went wrong again next time. Now each correction is kept in memory's graph, and a close
rewording of a corrected message follows it (`agent/RouteMemory`).

**Nothing new in the graph library.** relate-memory already has a reasoning memory: one `ReasoningTrace` per task,
with its steps, tool calls, an embedding of the task, the user's feedback ("up" or "down"), and `similarTraces` to find
earlier tasks by meaning. Nodel had stopped recording traces when Ask moved to answering from the notes. A correction
now writes two traces in the session `routes`: the route the router took, marked "down", and the one the user gave,
marked "up", each with a `route` call that says who chose it (rules, d1 and its probability, or the user). Only
corrections are written: the first version wrote every route, an embedding and a graph write per message. The idea came
from Relate's cookbook ([tool-call provenance](https://relatedb.ai/cookbook/tool-call-provenance)), which records each
tool call in the graph for audit; reusing a corrected route is Nodel's addition.

## Similar words aren't the same request

A corrected route is only worth reusing for a message that needs the same route. LFM2.5-Embedding (the phone's model
file, on the Mac with llama.cpp b13024) scored pairs of messages, as relate-memory stores traces (query vectors,
(1 + cosine) / 2):

| Pairs | Scores |
|---|---|
| 10 that need the same route ("what was the name of that ramen place" / "what's that ramen place called again") | 0.78–0.99 |
| 10 that look alike but need different routes ("how long do I boil an egg" / "how long **did** I boil the egg": 0.97; "remind me to call Daniel" / "did I call Daniel": 0.94) | 0.51–0.97 |
| 4 unrelated | 0.50–0.55 |

No score separates the first two rows. The pairs that need different routes differ in their **shape**: a question, a
command or a statement; about the user (I, my, me) or not; about the past (did, was, -ed) or not. Requiring the same
shape rejected all 10 look-alike pairs and kept 8 of the 10 same-route pairs (it misses "where did I put the spare key"
/ "where's the spare key": a missed reuse, never a wrong one). One more pair had the same shape and different routes:
"what was the name of that ramen place" / "what was the first ramen shop in Japan", 0.84. So a route is reused only
when the user gave it, the shape is the same, and the score is **0.88** or more: close rewordings, not new topics.

## On the phone (`--es spike routes`, 7 December)

| Step | Result |
|---|---|
| "what was the name of that ramen place", asked in Ask | general (d1, 0.65) |
| corrected with the call "Search my notes" makes | memory; the graph holds the general route "down" and the memory route "up" |
| "what was that ramen place called" | **memory, following the correction** |
| "what's that ramen place called again" | **memory, following the correction** |
| "what was the first ramen shop in Japan" (0.84, same shape) | general (d1): not reused |
| "what's a good ramen place in Brighton", "who wrote Pride and Prejudice", "turn on the flashlight" | memory (rules: Brighton is a name memory knows), general (rules), device (rules): not reused |

6/6. The router benchmark then scored 38/39 with the app's router, one more than before, because its message "what was
the name of that ramen place" was the one corrected here: not a general gain. d1's own choices were unchanged (37/39).

**Cost.** Nothing until the user has corrected a route. Then each message is looked up (an embedding and a vector
search) before the rules: routing with the lookup took under 0.2 s warm. On a cold start memory may still be opening, so
the router waits at most 0.5 s and goes on without it (Live's first turn from cold: 6.5 s, as before the change).

**Limits.** It helps only a close rewording of a message the user corrected, not a new topic. Corrections exist only
where Ask offers them, all towards memory. Raw output: [`route-memory-run1.txt`](route-memory-run1.txt) (the first
version, which wrote every route) and [`route-memory-run2.txt`](route-memory-run2.txt) (corrections only: 6/6 again).
