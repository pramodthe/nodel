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

The two LFM3 + d1 rows ran inside Nodel (`--es memory_gold phone`), with the Kotlin code. `results/` holds each run's output.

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

## GLiNER2.5 for the entities (7 December 2026, measured on a Mac)

The weakest step was LFM3 listing the entities: on Maya's 40 notes it stored "Rang Daniel", "Chased Gemma", "Sam She
asked" and "I'm" as people. GLiNER2.5 base (`fastino/gliner2.5-base-v1`, 194M parameters, Apache 2.0) is made for that
step: it marks the spans of a message that are people, organizations and so on, with the labels given at run time. In
`gliner_specific` it lists the entities and everything after is unchanged: d1 says yes or no to each fact the ontology
allows, then the same rules (`specific_first`). A title joins the name after it ("Dr" + "Okafor" is "Dr Okafor").

Both setups ran on a Mac (M4) with llama.cpp b13024, the phone's build, and the same LFM3 and d1 files copied from the
phone; GLiNER ran in Python (`gliner2` 2.2.0, CPU) behind `gliner_server.py`. Today's pipeline scored 0.78 here against
0.79 on the phone, so the Mac stands in fairly.

| Setup | Set | Facts F1 (lenient) | Precision / recall | Ended | Traps | Entities F1 | s per message |
|---|---|---|---|---|---|---|---|
| LFM3 lists the entities, d1 decides (`lfm_specific`, today's) | gold | 0.78 (0.81) | 0.79 / 0.77 | 4/6 | 1/7 | 0.88 | 6.5 |
| **GLiNER2.5 base lists them, d1 decides** (`gliner_specific`) | gold | **0.83** (0.88) | 0.77 / 0.90 | 4/6 | 2/7 | **0.97** | **1.7** |
| LFM3 lists the entities, d1 decides (`lfm_specific`, today's) | held-out | 0.70 (0.76) | 0.63 / 0.79 | 4/5 | 0/6 | 0.88 | 7.6 |
| **GLiNER2.5 base lists them, d1 decides** (`gliner_specific`) | held-out | **0.80** (0.91) | 0.81 / 0.79 | **5/5** | 0/6 | **0.97** | **1.4** |

**In the app, on the phone** (`--es memory_gold phone`, gliner-rs in `libnodel_gliner.so` on four CPU cores, d1 and
LFM3 on the NPU), against the earlier phone runs of today's pipeline:

| Setup (phone) | Set | Facts F1 (lenient) | Precision / recall | Ended | Traps | Preferences | Entities F1 | s per message |
|---|---|---|---|---|---|---|---|---|
| LFM3 lists the entities (`LfmExtraction` before) | gold | 0.79 (0.83) | 0.76 / 0.83 | 4/6 | 1/7 | 3/4 | 0.89 | 4.5 |
| **GLiNER2.5 base lists them** | gold | **0.86** (0.89) | 0.82 / 0.90 | 4/6 | 1/7 | 2/4 | **0.97** | **2.0** |
| LFM3 lists the entities (`LfmExtraction` before) | held-out | **0.80** (0.84) | 0.81 / 0.79 | 4/5 | 1/6 | 3/3 | 0.87 | 3.9 |
| **GLiNER2.5 base lists them** | held-out | **0.80** (**0.87**) | 0.81 / 0.79 | 4/5 | 1/6 | 3/3 | **0.97** | **1.5** |

With GLiNER, LFM3 writes preferences only when d1 says the message states one. The first wording of that question
("…what the writer likes, dislikes, needs…") missed allergies and budgets (1/4 preferences on the gold set); the
second was chosen on the gold set's messages, so its 3/3 on the held-out set is the fair check. Also from these runs:
a family tie the message names ("my mother Rosa") now decides that fact's direction (`LfmExtraction.byRole`): d1 had
written "the user is Rosa's parent" (held-out 0.73 → 0.76). Then, from Maya's re-learned notes: a family tie or "manages"
needs a word for it in the message (`withCues`: d1 had said "the user manages Tom" and "the user is Rosa's parent" from
notes that only mention them), and "His sister" or a test code ("MCV") isn't taken for a person (held-out 0.76 →
0.80; gold unchanged at 0.86). Last, d1 is asked whether a one-word name GLiNER called a place or an organization
is a person (`LfmExtraction.retype`): on Maya's notes Priya had been stored as a place ("drinks with priya…") and had
no card; scores unchanged (0.86 gold, 0.80 held-out). The held-out set's remaining strict misses are mostly name forms
("Dr Patel" for "Dr. Patel"). GLiNER reads a sentence in about 420 ms on
the phone's CPU (69 ms on the Mac); learning the whole gold set took under a minute.

The title rule was added after the first gold run (0.80 before it). GLiNER finds no preferences: these runs reused
LFM3's saved ones on the gold set and had none on the held-out set, so the preferences column is left out. On Maya's 127
sentences it took 69 ms a sentence on the Mac's CPU. Outputs: `results/gliner/`.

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
python bench/extraction/run_gold.py <relate-memory dir> gliner_specific,lfm_specific [--set heldout]   # GLiNER: gliner_server.py on 9960
```

Running three models at once on the phone heated it to a battery temperature of 52 °C; one or two at a time stayed
under 40 °C.

## Cue words near the fact (8 December 2026, phone)

d1 said yes to facts the words don't support once memory held Maya's documents (a letterhead as the user's employer,
lab results as things she owns). `memory/FactCues` now asks, for 23 types, for a cue word near the fact's other end
(`bench/results/memory/fact-cues.md`).

| Set | Facts F1 (lenient) | Precision / recall | Ended | Traps |
|---|---|---|---|---|
| gold, before | 0.86 (0.89) | 0.82 / 0.90 | 4/6 | 1/7 |
| gold, with cues | **0.89** (0.92) | 0.87 / 0.90 | 5/6 | **0/7** |
| held-out, before | 0.80 (0.87) | 0.81 / 0.79 | 4/5 | 1/6 |
| held-out, with cues | **0.87** (0.87) | 0.89 / 0.86 | 4/5 | 1/6 |
| gold, 23 types (final) | **0.90** (0.93) | 0.90 / 0.90 | 5/6 | 0/7 |
| held-out, 23 types (final) | **0.89** (0.89) | 0.92 / 0.86 | 4/5 | 1/6 |

Results in `results/cues/`.
