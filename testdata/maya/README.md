# Maya golden dataset

Benchmark data for Brain2.

**All data is synthetic.** Maya is a fictional persona; every person, note, amount and
identifier is invented. The phone number (07700 900123, an Ofcom drama-reserved number)
and email (maya.example@example.com) are fake and planted to test PII redaction.

## `notes.jsonl` (40 lines)

One note per line, roughly date-ordered (2026-03-02 to 2026-11-21); ids are not date-ordered.

```json
{"id":"n01","date":"2026-03-18","kind":"text","text":"..."}
```

| Field | Meaning |
|---|---|
| `id` | `n01`–`n40` |
| `date` | ISO date the note was captured |
| `kind` | `text` (32), `voice` (7, unpunctuated transcript), `photo` (1, receipt OCR) |
| `text` | Note body; paragraphs separated by `\n\n` |

Threads: work (Northlight, Tom, the Leeds studio, Jonah), freelance (Halcyon, Gemma),
friends (Priya, Daniel, Sam, Rosa), family (Mum, Aunt Carol), money, the Kemp Town flat, and
health (5 of 40 notes).

Deliberate edge cases: alias "Pri" for Priya (n22), relative date "last Tuesday" (n33),
a reversed decision (n27, then n29), two near-identical Halcyon invoices with different facts
(n19 #014 £1,800, n32 #017 £950), and planted PII (n30).

## `questions.jsonl` (25 lines: 20 answerable, 5 unanswerable)

```json
{"id":"q08","question":"Why did I turn down the Leeds job?","answerable":true,"expected_notes":["n01"],"key_points":["friends","neurologist"],"type":"recall_decision"}
```

| Field | Meaning |
|---|---|
| `id` | `q01`–`q25` |
| `question` | What the user asks |
| `answerable` | `false` means the notes never say it, so the correct behaviour is to refuse (B3.3) |
| `expected_notes` | Every note id holding the evidence (1–3); used for Recall@5 / MRR (B2) |
| `key_points` | 1–3 lowercase substrings of the expected notes that a correct answer must contain (B3.1) |
| `type` | `recall_fact`, `recall_decision`, `people`, `commitments`, `money`, `period_summary` |

q06 and q07 need two hops: the question names "Daniel's sister", but the answer is in a note
that only names Rosa (n30, n31). n26 links Daniel to Rosa.

## `relations_expected.jsonl` (23 lines)

Golden typed relationships for the context-graph extractor: one relationship per line, tied
to the note that states it.

```json
{"note":"n07","subject":"Daniel","predicate":"friend_of","qualifier":null,"object":"Priya","quote":"Her friend Daniel joined us"}
```

| Field | Meaning |
|---|---|
| `note` | Id of the note that states the relationship |
| `subject`, `object` | Entity name as written in that note (canonical capitalisation, e.g. `Aunt Carol` for voice-note `aunt carol`; alias `Pri` retained in n22), or `me` for the writer |
| `predicate` | One of `family_of`, `partner_of`, `ex_partner_of`, `friend_of`, `colleague_of`, `manages`, `works_at`, `client_of`, `lives_in`, `owns`, `located_in`, `part_of` |
| `qualifier` | `family_of` only: the subject's role relative to the object (`Rosa` family_of `sister` `Daniel` = Rosa is Daniel's sister); `null` otherwise |
| `quote` | Exact substring of the note text that states the relationship |

Counts: `family_of` 12, `friend_of` 2, `lives_in` 2, `owns` 2, `ex_partner_of` 1,
`works_at` 1, `client_of` 1, `part_of` 1, `located_in` 1 (`partner_of`, `colleague_of`,
`manages` have no explicit instance).

Rules: only what the note itself explicitly says, never inferred across notes; a fact stated
in several notes is listed once per note (e.g. `Mum` family_of `mother` `me` appears in 7 notes).
Precision over recall — deliberately excluded because they are only implied: Tom manages me,
me works_at Northlight, Jonah lives_in Leeds (n33), Priya partner_of Sam (n28), Rosa owns the
Kemp Town flat. Symmetric relations are listed in one direction only.
Mirrored at `app/src/main/assets/spike/relations_expected.jsonl`.

## `graph_queries.jsonl` (46 lines)

Graph traversal by hop depth (B15). **Generated, not hand-written:** `python3 scripts/make_graph_queries.py .`
computes every expected answer and shortest path from `relations_expected.jsonl` (with `Pri` = `Priya`), so the
set can't drift from the golden relationships. Run it again after editing those.

| `kind` | `hops` | Checks | Count |
|---|---|---|---|
| `resolve` | 0 | `name` finds exactly one node of `expect_class`; a nickname finds the same node as `expect` | 8 |
| `relation` | 1 | `from` has the golden `predicate` (+ `qualifier`, `direction`) to `to` | 13 |
| `chain` | 2–3 | the typed pattern `steps` from `from` returns exactly `expect` | 9 |
| `path` | 2–5 | the typed shortest path `from` → `to` is one of `expect_paths` | 14 |
| `path` | `null` | negatives: nothing in the notes links them, so there must be no typed path | 2 |

```json
{"id":"g22","kind":"chain","hops":2,"question":"Where does Mum's sister live?","from":"Mum","steps":[{"predicate":"family_of","qualifier":"sister","direction":"in"},{"predicate":"lives_in","direction":"out"}],"expect":["Hove"],"notes":[]}
```

`direction` is relative to the walk (`out`: from the current node, `in`: towards it, `any`: symmetric predicates).
Mirrored at `app/src/main/assets/spike/graph_queries.jsonl`.

## `heldout/` (8 notes, 13 relationships)

Held-out notes for live relationship extraction (B10.2, `--es spike b10-live:held`): new people, places and wording,
written **before** any prompt or rule tuning and never used for it, so they measure whether a change generalises
rather than fits the 40 notes above. Same formats as `notes.jsonl` and `relations_expected.jsonl`; mirrored at
`app/src/main/assets/spike/heldout_notes.jsonl` and `heldout_relations.jsonl`.

