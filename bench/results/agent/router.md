# Which agent answers: a router for Nodel's agents, measured

The idea was a d1 router: give d1 a description of each agent and let it choose which one answers a question, so a
question isn't taken by the wrong agent and one that needs two agents ("What's Rosa's number, and how much did I pay
her?") gets both. Before any code, every benchmark message was labelled with the agent that should answer it and 15
questions that need two agents were written; then today's chain and d1 were measured on them, each miss was traced to
its cause, and only what the causes called for was built. realme GT 7 Pro for the phone runs; the Mac for d1 and LFM3
experiments (the phone's model files, temperature 0).

**Result:** questions that need two agents now get both: 0 → 12 of 15 sent to the right two agents, and their replies
hold 90% of the key points (all of them in 12 of 15), with nothing false in any of them. Questions for one agent:
213 → 216 of 229 sent to the right one, and every earlier question set scores as before. On 45 messages written before
the router code and run once on each build: routed right 34 → 36 of 40, both agents 0 → 5 of 5, key points in the
answers 72% → 78%. Fixing the misses that run found inside Finance and Personal, then a second held-out set of 30, run
once before and after those fixes: key points 63% → 94%. d1 alone, as the router, would have been worse (below), so it
is used for the one thing the measurements showed it does well.

## The labels

[`testdata/maya/route_labels.jsonl`](../../../testdata/maya/route_labels.jsonl), made by
[`router/make_labels.py`](router/make_labels.py): 244 messages, each with the agent that should answer it (health,
finance, personal, notes, tasks, phone, fitness, general) and any other that holds the answer too ("Who has my spare
key?" is a note, but Personal could answer it).

- 229 that need one agent: the Health, Finance and Personal sets with their held-out sets, Maya's 25, the 10 to-do
  requests and the router benchmark's 39 messages.
- 15 that need two, written before any router code
  ([`two_agent_questions.jsonl`](../../../testdata/maya/two_agent_questions.jsonl)), e.g. "Am I allergic to anything,
  and what medicines am I on?" (Personal + Health), "Who is Gemma, and which invoice hasn't Halcyon paid?" (notes +
  Finance).
- 45 more, written then and kept back for one final run
  ([`route_questions_heldout.jsonl`](../../../testdata/maya/route_questions_heldout.jsonl)).

## Today's chain and d1 alone

| | One agent wanted (229) | Two wanted (15) |
|---|---|---|
| Today's chain (first agent whose words match answers) | 213 | 0; given the whole question, both agents answered in 5 |
| d1 choosing among the 8 agents' descriptions, alone | 211 | 10 with both in its top two, but no cut-off works (below) |
| **Now** | **216** | **12** |

Raw: [`router/chain-before.txt`](router/chain-before.txt), [`router/d1-alone.txt`](router/d1-alone.txt),
[`router/chain-after.txt`](router/chain-after.txt).

The two get about as many right, but not the same ones. Today's chain misses mostly go to the notes, which then answer
("Which insurer is my contents cover with?" → "Harbour Mutual Insurance") or say they don't have it: right for the
user, though not the agent labelled. d1's misses would lose answers: "Who is Gemma?" to the general agent, the dental
card's patient number to Health, "How do I unlock my bike?" to the general agent.

**Two agents from d1:** its answer is one probability shared among the agents, so a question for two splits it. A
second agent chosen when it gets at least 5% found both agents for 10 of 15, and gave a second agent to 132 of the 229
questions that need one; at 30%, 3 of 15 and 17 of 229. So d1 can't tell that a question needs two agents.

## What caused each miss, and what was built

| Cause | Example | What was built |
|---|---|---|
| Health and Finance answered requests and statements | "Remind me tomorrow at 8am to take the Keppra refill to the pharmacy" got the medicines list; "I've paid Priya back for the concert" got the debt | They answer only questions, as Personal did (`RouterRules.isQuestion`); "Can you call Rosa?" is a request too |
| An agent answered a general question that has its words | "Is it rude to text after 10pm" got Personal's "I don't have that" | For a message that names no one memory knows and isn't in the first person, d1 chooses among the agents' descriptions first; Health, Finance and Personal answer only if it chooses one of the agents that answer from memory (`Router.mayBeAboutUser`). On all 244, this stopped every such case and none of the graph agents' right answers ("What's the Wi-Fi password?" isn't in the first person; d1 chose Personal, 0.90) |
| A question asks two things; the first agent took both | Personal read "What's my contents insurance policy number, and how much was my energy bill?" as one detail and refused it | A rule splits it at "and" before a second question word (`agent/Parts`); he/she/his/her in the second part become the one person memory knows that the first names ("…and what's his sister's number?" → Daniel's sister's). Each part goes to the agent that answers it alone; if both go to the same agent, it answers the whole question as before. A part that leans on the other ("When is it due?", "the rent there") isn't split |

d1 checks 23 of the 244 messages (about 0.3 s each); the rest pass on a rule. The median message takes 12 ms longer
to route.

## One reply from two agents

Finance and Personal hand over labelled facts (see [`agent-replies.md`](agent-replies.md)). Two ways to reply to a
two-part question were tried on 10 questions on the Mac ([`router/combine.py`](router/combine.py), output
[`router/combine.txt`](router/combine.txt)):

- **Each part written alone, joined:** one of 10 false: "Your new address is Flat 3, 41 Ditchling Rise" (that's the
  current one; the new one is from 9 January).
- **One LFM3 call from both agents' facts, as Nodel:** nothing false, and shorter ("Rosa's phone number is 07700 900123,
  and you paid her £150 on 4 November 2026."). But three times LFM3 went on after the answer: a repeated sentence, "(Note:
  The date on the energy bill appears to be in the future…)", and once its own working. The first paragraph was right
  each time.

So Nodel writes one reply from both (`AgentReplyModel.writeTwo`), keeps only its first paragraph, checks every value
against both agents' facts, and checks that each part's answer is there; otherwise each part is answered alone. Health's
part keeps Health's own reply; a part only the notes hold is answered as Ask answers it alone (a stored document's
detail, the person card's sentence for "Who is…", or the notes).

## On the phone

| Run | Two-agent questions: key points | All points | What was wrong |
|---|---|---|---|
| 1 | 73% | 8 of 15 | below |
| 2, after fixing the causes | **90%** | **12 of 15** | t03, t10, t13 (below) |

Run 1's misses and their causes:

- **"Who is Daniel?" and "When's my next check-up at the dentist?" as parts went to the notes search**, which answered
  "You are Daniel…"; alone, Ask sends them to the person card and the stored dental card. → The notes part is answered
  by those same steps.
- **"…what's my share of the rent now?" said "Your share of the rent is £1,150"** (false: £575 each). The note says
  "£575 each" about "the flat", so no share record matched "rent", and Finance handed over the full rent. → A share
  is also found as a regular payment split two, three or four ways (£1,150 ÷ 2), and when none is found the facts say
  "Your share of it: not recorded" instead of leaving the full amount to be read as the share.
- **"How much does Jonah owe me?" and "How much did I pay Rosa?" got "I don't have what that cost"**: Finance offered
  "what one thing cost" for any "how much", and d1 chose it. → Not offered for a debt or a payment to someone.
- **"What email did I give Rosa?" was refused**: the note says "Gave her my email", so "Rosa" was looked for in it. →
  The one an email was given to isn't whose it is.
- **Live said only "It's on your screen…" when one part was a password**, not the other part's answer. → It says both.

Run 2's misses: **t03** ("…what's my share of the rent there?") stays whole because of "there", so Finance answers
it alone: the share right (£575), the address not ("not listed in the information I have"). **t10** ("What did Priya
lend me, and have I paid her back…?"): both parts go to Finance, which knows money, not the book she lent.
**t13** ("Who is Dr Okafor, and…"): memory has no person called that, so the person card isn't found and the notes
search answers ("You are Maya Hart, who sees Dr A. Okafor…"); asked alone, "Who is Dr Okafor?" gets the same answer
today, so this is the notes search's, not the router's. (Who-is now ignores punctuation in names, "Dr Okafor" for "Dr.
Okafor"; it didn't change this one.) A third run after that change: the same 90%, 12 of 15.

## Nothing else changed

| Set | Before | After |
|---|---|---|
| Health's 25 | 100%, 5/5 not found | **100%, 5/5** |
| Health's held out 16 | 100%, 4/4 | **100%, 4/4** |
| Finance's 25 + 16 + 16 | 100% each, all "not recorded" | **100% each, all "not recorded"** |
| Personal's 25 + 16 + 16 | 100% each, all "not recorded" | **100% each, all "not recorded"** |
| Maya's 25 | 95% | **98%** twice; "not in the notes" said for 3 of 5, as before (q05's made-up surname; "Dr. Okafor's first name is A." from the letter's "Dr A. Okafor") |
| Answer in the first sentence, Finance's and Personal's six sets | 86/88 | **86/88** |

## The held-out 45, run once

[`route_questions_heldout.jsonl`](../../../testdata/maya/route_questions_heldout.jsonl): 40 messages for one agent
(health, money, personal details, notes, to-dos, phone, fitness, general questions that use the agents' words: "What is an
NHS number used for?", "How does a holding deposit work in the UK?") and 5 for two. Written with the 15 above, before the
router code; run once on the build before the router (commit c5c6767) and once on this one. 25 of them have key points
and were answered in full.

| | Before the router | After |
|---|---|---|
| One agent wanted: routed right | 34/40 | **36/40** |
| Two wanted: both agents | 0/5 | **5/5** |
| Answers: key points (25 messages) | 72%, all in 17 | **78%, all in 19** |

Raw: [`router/heldout-routing-before.txt`](router/heldout-routing-before.txt),
[`router/heldout-routing-after.txt`](router/heldout-routing-after.txt),
[`router/heldout-answers-before.txt`](router/heldout-answers-before.txt),
[`router/heldout-answers-after.txt`](router/heldout-answers-after.txt).

What changed: "Remind me to chase Halcyon about the invoice tomorrow" got Finance's answer before, and is a reminder now;
"What is an NHS number used for?" got the user's own NHS number before, and goes to the general agent now; three of the
five two-part questions went from half an answer to all of it ("What email did I give for the tenancy, and how much was
my half of the deposit?": before, "A payment of £300…"; now "You gave maya.example@example.com as the email for the
tenancy, and your half of the holding deposit was £150.").

One got worse: "What's Mum's number and when am I visiting her?" Before, the notes answered the whole question, both
parts right. After, the second part went to the notes as "When am I visiting her?": "her" wasn't given a name, because
"Mum" is a family word, not a person in memory's list, and the notes search answered with a clinic appointment. Fixed
after this run (a family word in the first part names the person too; on the phone the part is now "When am I visiting
Mum?" and gets "You promised to visit on the 29th"), so this fix hasn't had a held-out run of its own.

Still wrong after, and not the router's (the Finance and Personal ones are fixed in round 2, below): "Has my thyroid improved since February?" and "Were my iron levels low in the
summer?" go to the notes (Health knows TSH and ferritin, not "thyroid" or "iron levels"); "Am I owed anything by
Halcyon?" ("I don't have any money you owe Halcyon": Finance read the debt the wrong way round) and "Did I get paid for
the guidelines?" (Finance gave the payment to Rosa); "How much am I chipping in for Mum's spa weekend?" (the note says
"fifty pounds" in words, and Finance reads only £ amounts); Personal refused "If my bike gets stolen, what frame number
do I give the police?" and "What's my blood type and my donor number?" (two details, no second question word, so not
split); "How does a holding deposit work in the UK?" still goes to Finance (d1 chose Finance for it).

## Round 2: the misses inside the agents

The held-out run's misses were inside Finance and Personal, not in the routing. Before touching them, 30 more messages
were written ([`route_questions_heldout2.jsonl`](../../../testdata/maya/route_questions_heldout2.jsonl)), new wordings
of the same kinds plus the rest, run once on the build before these fixes (commit f3cf8cc) and once after.

| Cause | Fix |
|---|---|
| "Am I owed anything by Halcyon?" was read as a debt the user owes | A client who owes the user is an unpaid invoice; "am I owed" is owed to the user |
| "Did I get paid for the guidelines?" got the payment to Rosa | "Get / got / been paid" is income ("paid back" stays a debt) |
| "chipping in fifty pounds" (a voice note) wasn't money | `MoneyText` reads an amount said in words before "pounds" or "quid" |
| "If my bike gets stolen, what frame number…" was refused: no record says "stolen" or "police" | Personal asks what follows a lead-in ("…, what frame number…"); a record whose name is the word before "number", "password", "code" ("frame number") answers |
| "What's my blood type and my donor number?" was refused, or got only the donor number | Personal answers two details asked together one at a time and joins them |

| Held out 2 (30 messages, 24 with key points) | Before | After |
|---|---|---|
| Routed right: one agent / two | 24/26 / 4/4 | 24/26 / 4/4 |
| Answers: key points | 63%, all in 13 | **94%, all in 22** |

Raw: [`router/heldout2-answers-before.txt`](router/heldout2-answers-before.txt),
[`router/heldout2-answers-after.txt`](router/heldout2-answers-after.txt) (and `heldout2-routing-*`). The first held-out
45, after these fixes: 100% of key points (it found them, so it no longer tests them;
[`router/heldout-answers-after-fixes.txt`](router/heldout-answers-after-fixes.txt)). Every earlier set as before:
Finance and Personal 100% on all six, every "not recorded" right, the answer first in 86 of 88; two-agent questions 90%;
Maya's 25 98%. Finance's graph has one record more (Maya's £50 for Mum's present).

One reply before shows why the right function matters more than the check: "When did I get paid for the brand
guidelines?" got "You were paid £150 by Rosa on 4 November 2026…". Every value was one of the facts', so the check
passed it; it was the payment the user made, said the other way round. Read as income, the facts are the right ones.

Read reply by reply, four of the 24 after state something false, all from the notes and memory, which these fixes didn't
touch:

- **"Who is Tom?" → "Jonah is moving to Leeds…"** Memory learned "tom" as another name for Jonah, so the person card
  for Tom is Jonah's. A copy of the phone's memory shows it, and more: "Dr A. Okafor" was learned as a person "Dr A"
  (the name cut at its dot), which is why "Who is Dr Okafor?" finds no person and the notes answer "You are Maya Hart,
  who sees Dr A. Okafor…". Both are fact learning's errors.
- **"…when can I look round the flat?"**, answered from the notes: "You can visit on the 29th as promised to Mum" (it's
  Saturday 14th at 11).
- **"What did I promise Tom?"**: the notes' answer turns who asked whom around ("You also asked him to come up").
- **"When is Mum's 60th lunch?"** went to the health log: the router's rules take "lunch" for food.

And "What's the difference between an NHS number and a National Insurance number?" went to Personal (d1 chose it).

## "What did I…" with a health word (9 December 2026)

"What did I decide about the gym in October?" (a notes question written to be refused) went to Health by the rules:
"gym" is a health word, and only "when/where/who/why did I…" counted as a question about the user's life. Health
answered from today's log: "For today's 8,000‑step goal you've only recorded zero steps and no meals yet; rough ideas
could be a banana (100 kcal)…". Now "What did I / have I…" counts too, unless it asks what the user ate, had, drank,
weighed or burned (`HealthRules.LIFE`: "What did I eat on Monday?" and "What did I have for dinner on Monday?" stay
Health's). Among the labelled messages only this one has that shape.

| | Before | After |
|---|---|---|
| The gym question | Health's step goal | "I couldn't find that in your notes." |
| Which agent answers: 229 / held out 40 | 214 / 36 | **214 / 36** (two agents 12 of 15 / 5 of 5) |
| Health: 25 / held out 16 | 100% / 100% | **100% / 100%** |

Raw: [`router/what-did-i/`](router/what-did-i/). A first run went wrong because the phone was locked: Android doesn't let
Nodel start a model's service from behind the lock screen, so every notes answer said "I couldn't answer that just
now". It isn't counted.

## Limits

- The split is a rule on English words: one "and", a second question word after it. "What's my blood type and my donor
  number?" stays whole (Personal answers both); a part that says "it" or "there" can't be split.
- d1 checks only messages that name no one and aren't in the first person; a general question in the first person ("What
  should my TSH be?") still goes to Health.
- "How much…" debts and payments, shares as a split of a regular payment, and a recipient not being the owner were fixed
  on the 15 two-agent questions; round 2's fixes on the first held-out set's misses, then measured on a second.
- What these sets still get wrong is mostly the notes' answers and what memory learned (a wrong alias, a name cut at its
  dot), not which agent answers.
- The labels, the questions and the code are by one author; the held-out 45 were written before the router code and run
  once on each build.
