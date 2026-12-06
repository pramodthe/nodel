# Fact learning with LFM3 and d1

How Nodel learns facts from a message on the phone, measured on relate-memory's extraction gold set (14 conversations,
28 messages) and a held-out set written for this work (`heldout.py`, 14 conversations, 28 messages). All numbers are
from relate-memory's own `score()` (`evals/extractors.py`).

## Results (realme GT 7 Pro, Snapdragon 8 Elite, all on the NPU)

| Setup | Set | Facts F1 | Precision / recall | Ended | Traps (lower is better) | Preferences | s per message |
|---|---|---|---|---|---|---|---|
| Qwen3.5-4B, one call (before December 2026) | gold | 0.52 | 0.52 / 0.53 | 3/6 | 1/7 | 4/4 | 12.7 |
| LFM3-1.7B, one call | gold | 0.22 | 0.57 / 0.13 | 0/6 | 0/7 | 3/4 | 5.7 |
| **LFM3-1.7B + d1 (`LfmExtraction`)** | gold | **0.79** | 0.76 / 0.83 | 4/6 | 1/7 | 3/4 | 4.5 |
| **LFM3-1.7B + d1 (`LfmExtraction`)** | held-out | **0.80** | 0.81 / 0.79 | 4/5 | 1/6 | 3/3 | 3.9 |

The two LFM3 + d1 rows ran inside Nodel (`--es memory_gold nano`), with the Kotlin code. `results/` holds each run's output.

## What was tried, on the gold set (from a laptop, against the same llama.cpp build on the phone)

| Variant (`variants.py`) | Facts F1 | Precision / recall | What happened |
|---|---|---|---|
| `baseline`: relate-memory's prompt (8,000 characters) and the schema's grammar | 0.22 | 0.57 / 0.13 | LFM3 listed the right entities, then no facts; it copied the context ("Alex is my partner now" gave Sam) |
| `facts_v1`: short prompt, the ontology in the grammar (only allowed types between allowed kinds) | 0.33 | 0.26 / 0.43 | more facts, but it reasoned inside the name fields ("none mentioned? Actually…") and copied the examples |
| `facts_v2`: names only from the message or memory, the evidence first | 0.30 | 0.23 / 0.43 | it made "user" the source of nearly everything, and listed every verb |
| `facts_v3`: thinking first (up to 1,200 characters), then the grammar | stopped | | it spent its thinking restating the instructions, and heated the phone |
| `decide_v1`: LFM3 names things, d1 says yes or no to every fact the ontology allows | 0.33 | 0.20 / **0.90** | finds nearly everything, but d1 also says yes to related facts (KNOWS next to SIBLING_OF) |
| + d1 ≥ 0.8, one fact per pair | 0.74 | 0.64 / 0.87 | |
| + no dates, amounts or generic words as entities; fragments take the longer name | 0.79 | 0.76 / 0.83 | the rules in `LfmExtraction` |
| + a specific fact wins over a vague one (≥ 0.6 against ≥ 0.8) | 0.83 | 0.86 / 0.80 | replayed from d1's saved answers |

The held-out set was written after the first five rows and before any run on it; the first held-out run scored 0.74.
The "specific fact first" rule came from its errors (d1 gave "Kenji likes Nintendo" 0.80 and "Kenji works for Nintendo"
0.73), so the held-out set is no longer untouched: 0.80 is after that change. The rule was checked on the gold set
first (0.83 offline, 0.79 in the app).

## Known misses

- d1 reads only the new message, so a pronoun for something in an earlier one ("My friend Ingrid works there") loses its
  fact.
- Vague facts the message implies but doesn't state still get through at d1 ≥ 0.8 ("the user likes aisle seats" next to
  the preference).
- An entity that is a role word for someone ("my GP") can become a thing of its own ("Dr Patel OWNS GP").

## Run it

From relate-memory's Python checkout (for `evals.extractors`), with the phone's llama.cpp servers forwarded (LFM3 on
9935, d1 on 9932; see `run_gold.py`):

```bash
python bench/extraction/run_gold.py <relate-memory dir> decide_v2 [--set heldout]   # live, on the phone
python bench/extraction/run_gold.py <relate-memory dir> r_specific                 # replayed from results/
python bench/extraction/score_set.py <relate-memory dir> name=results/gold-lfm3-d1.json
```

Running three models at once on the phone heated it to a battery temperature of 52 °C; one or two at a time stayed
under 40 °C.
