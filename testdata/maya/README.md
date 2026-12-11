# Maya golden dataset

Benchmark data for Nodel.

**All data is synthetic.** Maya is a fictional persona; every person, note, amount and
identifier is invented. The phone number (07700 900123, an Ofcom drama-reserved number)
and email (maya.example@example.com) are fake and planted to test PII redaction.

## `notes.jsonl` (47 lines)

One note per line, roughly date-ordered (2026-03-02 to 2026-11-21); ids are not date-ordered. n41–n47 were added on
7 December 2026 for Personal's benchmark: personal details (an NHS number, a passport's expiry and where it is kept, the
Wi-Fi and its password, a bike lock combination, an emergency contact, a blood group and an allergy, a donor number, a
new address), with numbers from ranges kept for fiction and testing (07700 900xxx, 01632 960xxx, an NHS number
starting 999).

```json
{"id":"n01","date":"2026-03-18","kind":"text","text":"..."}
```

| Field | Meaning |
|---|---|
| `id` | `n01`–`n47` |
| `date` | ISO date the note was captured |
| `kind` | `text` (38), `voice` (8, unpunctuated transcript), `photo` (1, receipt OCR) |
| `text` | Note body; paragraphs separated by `\n\n` |

Threads: work (Northlight, Tom, the Leeds studio, Jonah), freelance (Halcyon, Gemma),
friends (Priya, Daniel, Sam, Rosa), family (Mum, Aunt Carol), money, the Kemp Town flat,
health (5 of 47 notes), and personal details (n41–n47).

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
| `must_not` | phrases a reply must not contain, because they state something false (`"you owe jonah"` when Jonah owes the user); one of them scores the question 0 |
| `key_points` | 1–3 lowercase substrings of the expected notes that a correct answer must contain; `a\|b` when either will do (q17: the next appointment is 26 November from the notes alone, 12 March from her clinic letter once her documents are added) |
| `type` | `recall_fact`, `recall_decision`, `people`, `commitments`, `money`, `period_summary` |

q06 and q07 need two hops: the question names "Daniel's sister", but the answer is in a note
that only names Rosa (n30, n31). n26 links Daniel to Rosa.

## Health and finance question sets

Same fields as `questions.jsonl`, scored by key points in the reply (`spike/HealthBench`):

| File | Questions | Written |
|---|---|---|
| `health_questions.jsonl` | 25 (5 not recorded) on her lab reports and prescriptions | before Health's graph |
| `health_questions_heldout.jsonl` | 16 (4 not recorded) | after Health's graph, run once |
| `finance_questions.jsonl` | 25 (5 not recorded): spending, bills, income, debts both ways, regular payments, savings, a warranty | before any finance code |
| `finance_questions_heldout.jsonl` | 16 (4 not recorded) | after Finance's graph, run once (83%) |
| `finance_questions_heldout2.jsonl` | 16 (4 not recorded), phrased unlike both earlier sets | after fixing what set 1 found, run once (96%) |
| `personal_questions.jsonl` | 25 (5 not recorded): ID numbers, passwords and codes, contact details, expiry dates, an address, blood group, allergy | with n41–n47, before any personal-details code |
| `personal_questions_heldout.jsonl` | 16 (4 not recorded) | after Personal's graph, run once (92%) |
| `personal_questions_heldout2.jsonl` | 16 (4 not recorded) | after fixing what set 1 found, run once (83%) |

All are mirrored in `app/src/main/assets/spike/`.

## `calendar.jsonl` (8 lines)

Maya's made-up phone calendar, for Plans' and the phone agent's answers (`core/time/PhoneCalendar`): one event a line, `{title, start, end?,
all_day?, location?}`, three before 12 December 2026 and five after, consistent with her notes (the Leeds opening on the
25th, books with Priya on the Saturday, Mum on the 29th, the Kemp Town flat from 9 January, the dentist card's
check-up). `--es calendar maya` stands it in for the phone's calendar, and every `--es spike` run does when none is set,
so tests never read the real one. Copied to `app/src/debug/assets/maya_calendar.jsonl` (`PhoneCalendarTest` checks
they match).

## `relations_expected.jsonl` (23 lines)

Golden typed relationships for the context-graph extractor: one relationship per line, tied
to the note that states it.

```json
{"note":"n07","subject":"Daniel","predicate":"friend_of","qualifier":null,"object":"Priya","quote":"Her friend Daniel joined us"}
```

| Field | Meaning |
|---|---|
| `note` | Id of the note that states the relationship |
| `subject`, `object` | Entity name as written in that note (canonical capitalisation, e.g. `Aunt Carol` for voice-note `aunt carol`; alias `Pri` kept in n22), or `me` for the writer |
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
