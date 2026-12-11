# Maya's 25 questions, answered by Ask on the phone

`MemoryBench` (`--es spike memory`, debug builds) loads Maya's 40 demo notes with the app's own loader, waits until
memory has learned every part, then asks the 25 questions of `testdata/maya/questions.jsonl` through Ask, as typed.
An answerable question (20) scores the share of its key points in the answer ("sound engineer", "priya" for "Who is
Daniel?") and whether the answer cites a note that holds the evidence; a question the notes don't answer (5) is right
when Nodel says so. realme GT 7 Pro, 7 December 2026, all on the phone.

Learning the 40 notes took 596 s (LFM3 + d1) and gave 327 facts.

| Run | What changed | Key points | All points | Cites the evidence | "Not in your notes" right | Median |
|---|---|---|---|---|---|---|
| 1 | as it was (stopped at 45 °C after 10 questions) | | | | | |
| 2 | the notes answer first; the graph's links searched too | 53% | 9/20 | 6/20 | 1/5 | 14.4 s |
| 3 | the blind agent replaced by the chat's statements; "what happened with" a known name goes to memory; the agenda passes on what it doesn't hold; a phone number not in the contacts is looked for in the notes | 63% | 12/20 | 10/20 | 4/5 | 12.4 s |
| 4 | the answer prompt reworded (below) | **83%** | 15/20 | 14/20 | **5/5** | 12.4 s |
| 5 | memory emptied and learned again with GLiNER2.5 listing the entities (285 s for 53 parts; 227 facts) | 68% | 12/20 | 12/20 | 3/5 | 6.7 s |
| 6 | learned again with the family-word rules; LFM3 reads a question only when it names a time; a refusal from the general agent goes to the notes | 70% | 13/20 | 13/20 | 3/5 | **4.1 s** |
| 7 | the graph's link named in the prompt; a cited answer with a stray NOT_FOUND kept | 80% | 15/20 | 15/20 | 3/5 | 4.6 s |
| 8 | learned again: d1 checks one-word "places" that may be people (Priya had been stored as a place); cards rank their facts and open with a sentence from the notes | 78% | 14/20 | 15/20 | 3/5 | 4.0 s |
| 9 | a month ("in October") read by a rule, not by LFM3; the card's sentence from its own prompt over the notes that name the person | 88% | 17/20 | 16/20 | 3/5 | 5.4 s |
| 10 | the graph's link only for a question that names someone through another ("Daniel's sister") | 83% | 16/20 | 16/20 | 4/5 | 5.9 s |
| 11 | the card's sentence kept more often ("the user" reads "you") | **93%** | **18/20** | **16/20** | 3/5 | 6.1 s |
| 12 | an answer to "why" must give a reason ("because", "so"…), or it is "not found" | **93%** | **18/20** | **16/20** | 4/5 | 5.8 s |
| 13 | the app renamed (`app.nodel`, a new install): its memory learned again from the 40 notes alone; contacts not yet allowed, so "Daniel's sister's number" asks for them | 89% | 17/20 | 15/20 | 3/5 | 4.3 s |
| 14 | the card's sentence: one short sentence from a new prompt, cut at a comma before 120 characters; the card and its spoken answer open with it | 85% | 16/20 | 15/20 | 4/5 | 3.5 s |
| 15 | contacts allowed; an answer that opens "[5] states…" says what the source says, a closing "No other source…" dropped | 90% | 17/20 | 16/20 | 4/5 | 3.7 s |
| 16 | a card's "your friend" kept only if a note says "my friend" about them; q17 takes either date; key points ignore spaces ("8 pm") | **95%** | **18/20** | **16/20** | 4/5 | 4.7 s |
| 17 | Finance's graph answers money questions first (q07, q18, q19, q21 from it, q20 refused by it) | **95%** | **18/20** | 12/20 | 4/5 | 3.4 s |
| 18 | a chat turn learned from only when it tells Nodel something; the 53 facts earlier questions had taught removed | **95%** | **18/20** | 12/20 | 4/5 | 3.5 s |
| 19 | Maya's 7 personal-detail notes and 3 documents added (47 notes); q06's answer found, then refused by LFM3 | 93% | 18/20 | 11/20 | 4/5 | 3.4 s |
| 20 | Personal's graph answers detail questions (q06 "Daniel's sister's number" through memory's link to Rosa) | **98%** | **19/20** | 11/20 | 4/5 | 3.3 s |
| 21 | Finance and Personal write their replies from labelled facts ([agent replies](../agent/agent-replies.md)); q19 also accepts "28 november" | 95% | 18/20 | 11/20 | 3/5 | 3.4 s |
| 22 | relate-memory 0.2.1 (facts end and start in time order: [memory fixes](../../../docs/memory-fixes.md)); since run 21 the phone has Maya's documents twice (q17 quoted the older clinic letter's 20 March; q21's total, £80.98, counts the Lighthouse receipt twice, a false answer the key points miss) and Plans answers q14 with her own promise day, Sunday | 90% | 17/20 | 10/20 | 3/5 | 3.2 s |
| 23 | the memory tidy moved the 6 documents kept twice to the trash ([tidy](../night/tidy.md)): q21's total is £52.49, as it should be (£80.98 in run 22); q17 still quotes the drawn letter's 20 March | 90% | 17/20 | 10/20 | 3/5 | 3.3 s |
| 24 | the demo's clinic letter drawn with Maya's own letter's dates (next review 12 March), and the tidy took the copy for one: one letter left, so q17 says 12 March and what she wants to ask | **95%** | **18/20** | 10/20 | 3/5 | 3.3 s |
| 25 | History in Ask's chain ([time questions](../time/history.md)), answering none of these; Maya's "About me" note dated after her diary (22 Nov, not 1 March) | 95% | 18/20 | 10/20 | **4/5** | 2.7 s |
| 26 | facts start when their note says (relate-memory 0.3.0 built locally); addresses as places; documents dated by their printed day | 95% | 18/20 | 10/20 | 4/5 | 2.7 s |

**Runs 17–18.** Four money questions now come from Finance's part of the graph ([finance](../finance/finance.md)) in
about 0.2 s, with the note's sentence quoted, so they no longer count as citing it: "cites the evidence" fell from 16 to
12 while the key points stayed at 95%. Run 18 is the first in which the benchmark's own questions weren't learned as
facts: until then each one was, and "Who is Daniel?" could show "Daniel INTERESTED_IN birthday" from an earlier run's
"When is Daniel's birthday?".

**Run 21.** q19 ("How much does Jonah owe me and when will he pay me back?") is now answered "…due to pay it back by 28
November 2026": right, but the key point was the note's own "28th", so it now takes either (as q17 does). q05, a trap
("What is Priya's surname?"), was answered by Ask's LFM3 with a made-up surname taken from another note, which no change
of this run touches.

**Runs 19–20.** The data grew to 47 notes and 16 documents for Personal ([personal](../personal/personal.md)). With the
new notes in its sources, LFM3 found Rosa's number for q06 and then wrote NOT_FOUND ("No source gives a separate phone
number for Daniel's sister; only Rosa's"); Personal's graph now answers it, which made run 20 the best so far.

**What was wrong.** Since the cloud was removed (6 December), Ask's first step was relate-memory's agent, which on the
phone runs without tools: its prompt held the user's preferences and the chat, never the notes or the graph's facts. It
answered "I need to check my memory… there's no mention of a Leeds job", or from preferences ("you're not going for
the Kemp Town flat due to cost"), while the notes say plainly. The search over the notes ran only when it declined.

**What Ask does now** (`retrieval/AskEngine`): it searches the notes by meaning and by words, adds the people memory's
graph links to the people the question names (`NoteMemory.linkedPeople`: "Daniel's sister" also searches Rosa), adds
what the user told Nodel in the chat that shares words with the question (`NoteMemory.toldInChat`), and keeps only an
answer that cites those sources. The graph finds the way; the answer's words come from the notes, because a fact a
small model learned can be wrong ("you are Rosa's parent" was in the graph).

**The prompt.** Replayed on a Mac with LFM3 (llama.cpp b13024, the phone's build) on the exact sources the phone found
in run 3 (`answer_eval.py`), 21 questions (the four "Who is" cards come from the graph):

| Answer prompt | Key points | All points | Cites the evidence | "Not in your notes" right |
|---|---|---|---|---|
| as it was | 37% | 6/20 | 9/20 | 4/5 |
| answer first, two sources may be needed | 58% | 10/20 | 14/20 | 3/5 |
| **+ connect only what a source connects, nothing beside the answer** (now) | **60%** | **11/20** | **14/20** | **4/5** |
| the same with 8 sources instead of 12 | 52% | 9/20 | 13/20 | 3/5 |

With the old wording LFM3 found Rosa's number and still wrote "NOT_FOUND [5] states Rosa's number is 07700 900123… NOT_FOUND".

**Runs 5–7.** With GLiNER2.5 the people are stored by their names ("Daniel", not "Rang Daniel"), so the "Who is"
cards no longer read "Daniel: your Rang". Re-learning dropped some facts d1 had wrongly kept, and with them two answers
that the old graph's links had helped; the link now goes into the prompt as a pointer ("Memory links the people in the
question to: Rosa"), because the phone's LFM3 found "Rosa's number is 07700 900123" and still concluded that no source
gives "Daniel's sister's" number. Two "not in your notes" misses in runs 5–7 are arguable: "Dr Okafor's first name is A."
(the letter says "Dr A Okafor") and "Priya talked about her breakup with Sam… but the source does not state why".
Skipping LFM3's reading of questions without a time word took the median from 6.7 s to about 4 s.

**Runs 8–11.** After learning again with the d1 check, Priya, Daniel, Rosa and Sam are all people. "What happened with
the Kemp Town flat in October?" had been "not found" because LFM3 read "in October" as a range around today; a rule
now reads a named month (1–31 October 2026, the latest October begun), and both month questions are answered. A "Who
is" card ranks its facts (family, work and home first; "plans to visit Bond Street" only to fill in) and opens with
one sentence LFM3 writes from the notes that name the person, oldest first: "Daniel is a sound engineer who is
"really funny"", "Aunt Carol is Mum's younger sister". With Ask's general prompt it wrote "You are Daniel…", so the card
has a prompt of its own and keeps only a first sentence that starts with the name. The graph's link in the prompt led
LFM3 to "Priya's surname is Rosa" once Priya was a person linked to Rosa; it is now added only for a question that
names someone through another person. The cards' sentence costs about 3 s, which raised the median. Run 9 to run 11
differ by about one question, as runs do. In run 11 the two "not in your notes" misses are "Dr Okafor's first name is
A." (the letter says "Dr A Okafor") and an answer about keeping Priya and Sam's breakup quiet that gives no reason.

**Still wrong in run 4:** "Who is Daniel?" (the graph stored him as "Rang Daniel": see `bench/extraction/summary.md`,
GLiNER2.5), "What happened with the Kemp Town flat in October?" (not found), and a past appointment: "When is my next
appointment with Dr Okafor" gives 12 March 2027 from Maya's clinic letter, where the questions, written before her
documents, expect the note's 26 November. Key points are matched as written, so "five hundred seventy-five" misses
"£575". After run 4, a quoted source and a trailing run of bare citations are trimmed from answers (`AskEngine.tidy`).

**Speed.** In run 4 about 12 s a question: LFM3 read the question (5–7 s), the search takes under 0.1 s, LFM3 answers
(3–8 s). Since run 6 only a question with a time word ("in September", "last week") is read by LFM3 first.
After a burst of questions, memory learns from each chat turn, which keeps LFM3 busy and warms the phone.

Run 12: "Why did Priya and Sam break up?" had been answered with what the notes say around it ("She asked you not to
tell anyone"); now a "why" answer without a reason word is "not found", and the four right "why" answers all kept theirs.
The one "not in your notes" miss left is "Dr Okafor's first name is A." (the letter says "Dr A Okafor"). A card prompt
asking how people are connected ("Priya's friend") was tried on the Mac and dropped: it made Priya "the user's partner
or close companion", a guess.

**Runs 13–14.** In run 13 the cards read "Priya. Priya is a person who bought concert tickets for you and themselves,
…": the name twice, then a run-on. Replayed on the Mac over Maya's notes for 8 people, a prompt asking for one sentence
of at most 20 words, the relationship only if the sources show it, and never "a person", "the user" or "the sources" gave
6 sentences the notes bear out, the first prompt 4. Asking it always to say who someone is to the user made it guess
("Aunt Carol is your friend's sister"), and any quoted example was copied into every answer ("Tom is my best friend's
colleague?"). On the phone: "Gemma is Halcyon's contact who organized your freelance contract and rebrand requests.",
"Aunt Carol is Mum's younger sister, who is organizing a surprise 60th birthday lunch.", "Sam is Priya's breakup
partner."; still a guess: "Daniel is your friend, …" (he is Priya's friend). The four card questions scored as in run
13; the two that changed (q14, q17) are answers from the notes, as runs differ. In Live, "Who is Priya?" now says "Priya
is your friend. The rest is on the Ask screen." in 13.8 s, where reading the facts out took 32–37 s.

**q17's key points** were "26 november", "2:40pm" and "8pm", from Maya's note. Once her documents are on the phone,
her clinic letter gives a later review, 12 March 2027, and 26 November has passed: Nodel's "12 March 2027" is right
there. From run 15 the point reads "26 november|12 march" (either will do) with "8pm"; "2:40pm" belonged only to the
November date.

**Runs 15–16.** "Daniel is your friend, a sound engineer…" came from "Her friend Daniel joined us" (Priya's friend);
a prompt rule against it made other cards worse ("Rosa is your sister"). Now code keeps a card's tie to the user only if
a note says "my friend" (or "my best friend"…) in a sentence that names the person, searching every note that names
them: Daniel's reads "Daniel is a sound engineer who has a sister named Rosa with a Kemp Town flat.", Priya's "Priya is
your friend." stays ("…living with my best friend…"). In run 15, q17's answer ("12 March 2027… move to 8 pm") still
scored 0/2: LFM3 wrote narrow no-break spaces, so key points are now compared without spaces of any kind. Left: q01
(Daniel's card no longer mentions Priya), q14 (half), q10 ("Dr Okafor's first name is A.").

Raw output: `maya-questions-run1.txt` … `run16.txt`.
