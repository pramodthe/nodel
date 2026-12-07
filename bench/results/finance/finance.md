# Finance questions on Maya's notes and documents

`--es spike finance` (debug builds; the same check as Health's, `spike/HealthBench`) asks the 25 questions of
`testdata/maya/finance_questions.jsonl` through Ask, as typed. They were written from Maya's notes and documents before
any finance code: spending (her Argos, Lighthouse Home Store and Waitrose receipts, a £12.99 book, concert tickets), her
Octopus Energy bill, income (Halcyon: invoice #014 for £1,800, paid in July; invoice #017 for £950, due 14 November and
unpaid), money owed (she owed Priya £40 and paid it back; she lent Jonah £60, due back on the 28th), regular payments
(the gym at £34 a month, cancelled; her £575 share of the Kemp Town rent), her £150 share of a deposit, £400 into savings,
a lamp's warranty, and 5 the data doesn't answer ("How much was invoice #015?", "What's my salary?").

Key points are scored in the reply's text, as for Health. A question can also list phrases a reply **must not** contain,
because they state something false: "you owe jonah" (Jonah owes Maya), "december" (invoice #017 was due on 14 November).
One of them scores the question 0, whatever else it gets right. realme GT 7 Pro, all on the phone.

| Run | Finance answers from | Key points in the reply | (with the card) | All points | Not recorded: said so | Median |
|---|---|---|---|---|---|---|
| 1 (7 Dec, baseline) | the notes (Ask's search and LFM3), documents' own fields, the health log | **60%** | 80% | 12/20 | 5/5 | 2.7 s |

**Run 1.** Maya's notes state most amounts in plain words, so note search answers many questions (the deposit, the rent,
savings, the book). What fails: answers that need the *direction* of money or a link across notes. "Who owes me money?"
and "When will Jonah pay me back?" both said "You owe Jonah £60" (he owes her); "When was invoice #017 due?" said 14
December; "How much has Halcyon paid me so far?" and "How much have I invoiced Halcyon in total?" found nothing (the
payment and the invoices are in different notes); "How much was my gym membership?" went to the health log; "Until when
is the desk lamp under warranty?" gave the purchase date; "What did I spend in November?" listed a repayment and a loan,
not her purchases. Without the "must not" phrases the same answers scored 75%.

Raw output: [`finance-run1.txt`](finance-run1.txt).
