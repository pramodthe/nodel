# Finance questions on Maya's notes and documents

**60% → 100%** on 25 questions; held out, run once: **83%** and **96%**. Finance answers from its own typed part of the
memory graph, built from the notes and documents by d1 and code.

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
| 2 | **Finance's graph**, first version | 70% | 70% | 14/20 | 5/5 | 0.62 s |
| 3 | an amount kept once per kind, not per value; a client named in the invoice's own sentence; debts and income offered to d1 only for their words | 85% | 85% | 17/20 | 5/5 | 0.55 s |
| 4 | every function offered only for its words (a bill for "bill", "energy", "water"…) | 95% | 95% | 19/20 | 5/5 | 0.54 s |
| 5 | (spending functions gated the same way) | 95% | 95% | 19/20 | 5/5 | 0.66 s |
| 6 | the fixes the two held-out sets showed (below); "invoice", or a client paying, offers only income | **100%** | 100% | **20/20** | **5/5** | 0.60 s |

**Run 1.** Maya's notes state most amounts in plain words, so note search answers many questions (the deposit, the rent,
savings, the book). What fails: answers that need the *direction* of money or a link across notes. "Who owes me money?"
and "When will Jonah pay me back?" both said "You owe Jonah £60" (he owes her); "When was invoice #017 due?" said 14
December; "How much has Halcyon paid me so far?" and "How much have I invoiced Halcyon in total?" found nothing (the
payment and the invoices are in different notes); "How much was my gym membership?" went to the health log; "Until when
is the desk lamp under warranty?" gave the purchase date; "What did I spend in November?" listed a repayment and a loan,
not her purchases. Without the "must not" phrases the same answers scored 75%.

## Finance's graph

Run 1 showed what search over the notes can't do: say which way money went, and join a payment in one note to an
invoice in another. So Finance got its own part of the memory graph, like Health (`finance/`):

- **Records.** Each amount in a note ("£60", "£1,800") is found by rule with its sentence (`MoneyText`), and d1 says what
  it is, choosing among ten kinds (bought, a price someone else paid, regular, income, received, lent, owed, paid back,
  paid out, saved; 18 of 19 of Maya's amounts right on a Mac before any app code). Code reads the rest: who it is with
  (a name memory already knows, from the amount's own sentence first), when it is due ("within 30 days", "on payday,
  the 28th", a bill's "Due date: 1 December 2026"), an invoice's number, "a month", "cancelled". Receipts, bills and
  warranty cards come from the documents' own fields.
- **Nodes and links.** `Spending`, `Bill`, `Income`, `Payment`, `Loan`, `Regular`, `Saving` and `Warranty` nodes, linked
  to the shops, clients and people memory knows (`AT`, `BILLED_BY`, `FOR_CLIENT`, `WITH`, `BETWEEN`, `SOLD_BY`). Cypher
  then settles them: a payment back of the same amount `REPAYS` a loan, a payment received from a client `PAYS` its
  invoice. Finance's ontology (`assets/memory/finance-ontology.yaml`, 90 rules) is added to the memory file the way
  Health's is, and Relate refuses a write that breaks it (none did: `refused=0`).
- **Answers.** `FinanceAsk` has twelve functions (spent at, spent in a month, what something cost, a bill, who owes me,
  what I owe, income, an invoice, regular payments, a payment, savings, a warranty). d1 chooses among those the
  question has words for ("pay me back" offers only money owed to the user; "invoice" never offers a debt), code fills
  in the person, place, month, invoice number or topic from the graph's names and the question's words, and the answer
  quotes the note's own sentence. Nothing matching is said plainly: "I don't have any spending at Tesco".
- **Kept in step.** The graph is rebuilt from the notes and documents when they change (8 s after the last change). A
  rebuild during which d1 can't read every amount (its engine can't start while Nodel is in the background) changes
  nothing and is retried a minute later.

**Runs 2–6.** The first graph run failed on code, not the model: a value appearing twice in a note was kept once
whatever each was (right for a receipt's "£24.00 … TOTAL £24.00", wrong for two different records of the same amount);
invoice #014 was linked to "the tea range team", named later in the note than Halcyon; "How much was my Waitrose shop?"
asked "Which shop do you mean?". Offering d1 only the functions the question has words for took it from 85% to 95%.
The last miss, "Which invoice hasn't Halcyon paid?", went to a different wrong function in each run (a debt, the energy
bill, spending at Halcyon, a deposit) until run 6, where "invoice" or a client paying leaves only income.

## Held out, twice

**Held-out set 1** (`finance_questions_heldout.jsonl`, 16 questions written after run 5, run once): **83%** (10 of 12),
**2 of 4** "not recorded" right. Its misses were four general faults, not wording:

- *which way a debt runs:* "Is anyone due to pay me back?" and "How much did I lend Priya?" were answered with Maya's
  debt to Priya;
- *a client paying is income:* "How much did Halcyon pay for the brand guidelines?" was taken for a purchase;
- *income ignored the topic:* "How much did I get paid for the rebrand?" (she turned it down) listed all her income;
- *contractions in the topic:* "What's my phone bill?" became "I don't have a what's phone bill".

The fixes were rules for the direction ("pay me back", "owes me" against "I owe", "pay Priya back"; both ways offered
when the words don't say), a client named with "pay" counted as income, income narrowed by its topic and saying so when
none is about it, and contractions kept out of topics.

**Held-out set 2** (`finance_questions_heldout2.jsonl`, 16 new questions phrased unlike both earlier sets, written
after those fixes and run once): **96%** (11 of 12), **3 of 4**. It found three more faults: a bill's due date wasn't
read from the document ("Due date: 1 December 2026"); "How much was my train to London?" (her ticket shows no price)
matched Jonah's "train back to Leeds" on one word of two; "How much did I give Rosa for the deposit?" led with other
payments. After fixing those (one or two topic words must all match, a payment to the person named first, the bill's
due date read), all three sets score 100% (below); both held-out sets have now been used for fixes, so those are no
longer held-out numbers.

| Set | Run once | After the fixes | "Not recorded" (once → after) |
|---|---|---|---|
| Finance's 25 (built against) | — | **100%** (20/20) | 5/5 |
| Held out 1 | **83%** (10/12) | 100% (12/12) | 2/4 → 4/4 |
| Held out 2 | **96%** (11/12) | 100% (12/12) | 3/4 → 4/4 |

## The rest of Nodel, after Finance

Finance answers right after Health in Ask's chain, so its gate (words about money, or "how much" with a word of a
record) must not take questions that need the notes. Same build, same phone:

| Check | Before Finance | After |
|---|---|---|
| Health's 25 | 100%, 5/5 | **100%, 5/5** |
| Maya's document questions | 8/8 | **8/8** (the energy bill now also gives its due date, from Finance's graph) |
| Maya's 25 questions | 95%, 18 all points, 4/5 said so | **95%, 18 all points, 4/5 said so** |

Six of Maya's 25 are about money. Four now come from Finance's graph in about 0.2 s instead of 3–6 s (q07 "You paid
Rosa £150 on 4 November 2026", q18 invoice #017, q19 Jonah, q21 Lighthouse Home Store), q20's trap ("my train ticket
to Leeds", never bought) is still refused, and "Why did I cancel my gym membership?" is left to the notes, since a
reason is in their words. One number fell: "cited the evidence" went from 16 to 12, because a graph answer quotes the
note's sentence but isn't linked to it as a citation the way a search answer is.

**Found on the way: questions were being learned as facts.** Every Ask turn used to be learned from, questions too, and
a question's assumptions became facts: "How much was my Netflix subscription?" taught "user MEMBER_OF Netflix", "What
did my Lighthouse Home Store receipt come to?" taught "user EMPLOYED_BY Lighthouse Home Store". On the test phone all 53
facts that only chat messages stated came from benchmark questions. Now a turn is learned from only when it tells Nodel
something (`learnsFrom`, Router's `tells` rule); questions and requests are still saved, so the next message sees them.
The 53 facts, one preference ("takes ferrous fumarate regularly", from "How often do I take ferrous fumarate?") and the
entities only those questions had named (Netflix, Tesco, "council tax"…) were removed from the phone with a debug hook
(`--ez memory_drop_question_facts true`, `--ez apply true` to remove), after a backup. Maya's 25 scored the same
afterwards (95%).

## Limits

- The data is Maya's: 16 notes with amounts and 6 money documents. A month of a real person's spending would have
  amounts with no sentence around them, shops memory doesn't know, and currencies other than pounds (only £ is read).
- d1 reads each amount once per sync and the answer is code: an amount d1 reads wrongly stays wrong (Maya's £575 share
  of the rent is read as a payment rather than a regular one; the answers still find it under "rent").
- Answers quote the note but don't link it, and income totals count only invoices with a number.

Raw output: [`finance-run1.txt`](finance-run1.txt) (baseline), [`finance-graph-run1.txt`](finance-graph-run1.txt) to
[`-run4`](finance-graph-run4.txt), [`finance-graph-final.txt`](finance-graph-final.txt),
[`finance-heldout-run1.txt`](finance-heldout-run1.txt), [`finance-heldout2-run1.txt`](finance-heldout2-run1.txt), and
both held-out sets after the fixes ([1](finance-heldout-after-fixes.txt), [2](finance-heldout2-after-fixes.txt)).
