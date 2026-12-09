# Personal details on Maya's notes and documents

**68% → 100%** on 25 questions; held out, run once: **92%** and **83%**. Personal answers from its own typed part of the
memory graph, every value copied by code from a note or document, never written by a model.

`--es spike personal` (debug builds; the same check as Health's and Finance's, `spike/HealthBench`) asks the 25
questions of `testdata/maya/personal_questions.jsonl` through Ask, as typed. They ask for things a person looks up word
for word: an NHS number, a passport's expiry date, the Wi-Fi password, a bike lock combination and frame number, a
contents insurance policy number and renewal date, a dentist's patient number and phone number, Rosa's number, Maya's
email, her emergency contact, blood group, allergy, new address and blood donor number. Five ask for what isn't
recorded: her passport number, National Insurance number, driving licence number, an alarm code, a car registration.
realme GT 7 Pro, all on the phone.

**New data.** Maya had almost no personal details, so on 7 December she got 7 notes (n41–n47) and 3 documents
(`insurance-harbour-mutual.png`, `dentist-card-seafront.png`, `receipt-pedal-works-bike.png`), written before any of
this code, with fictional organizations and numbers from ranges kept for fiction and testing (07700 900xxx and 01632
960xxx phone numbers, an NHS number starting 999). One note is a voice transcript ("changed the lock combination to four
seven one nine"). The other benchmarks were run again on the larger data (below).

## Runs

| Run | Answers from | Key points | All points | Not recorded: said so | Median |
|---|---|---|---|---|---|
| 1 (baseline) | Ask as it was: the notes (search and LFM3), documents' fields | **68%** | 13/20 | 4/5 | 1.7 s |
| 2 | Personal's code in, but its graph not built (Relate couldn't parse its ontology file) | 73% | 14/20 | 4/5 | 1.6 s |
| 3 | **Personal's graph** | 90% | 18/20 | 5/5 | 0.31 s |
| 4 | "What email…" gets an email, not a phone number; "Where's my passport?" answered from the notes | **100%** | **20/20** | **5/5** | 0.30 s |
| 5 | after the fixes both held-out sets showed (below) | **100%** | **20/20** | **5/5** | 0.31 s |

**What the baseline got wrong** shows why the values have to be copied: the Wi-Fi's name came back as "Hart‑Home‑5G"
with non-breaking hyphens (LFM3's), so it no longer matched; the bike's frame number lost its last part ("WTU 2741"
for "WTU 2741 9K"); "What's my National Insurance number?" was answered with her NHS number. And the way in was wrong
for some: "When does my passport run out?" took a date from her repeat prescription, typed retrieval having widened to
any document because the slip says "before you run out"; "What's the Wi-Fi password?" went to the general agent, which
said it couldn't know; "What number do I call to change my dentist appointment?" listed her agenda.

## How it works

- **Finding the details: rules on the value's shape, not a model.** `personal/PersonalText` reads each note sentence and
  each document line for a value next to its label: "Label: value" lines ("Policy number: HM-55821-C"), "my/Rosa's X is
  value" ("My NHS number is 999 123 4567"), a password or code after its word ("password tidal-orchid-58", "the lock
  combination to four seven one nine"), phone numbers and emails with whose they are ("Mum, on 07700 900456", a
  document's number is its sender's), expiry dates with what runs out ("the new one runs until 9 January 2036", after
  "Passport renewal…"), a blood group and an allergy. The value is the exact piece of the text. 23 details on Maya's
  data; 14 unit tests (10 for the extractor, 4 for reading questions), many on sentences that aren't hers ("The door code is 2580", "My licence expires on 4 March
  2031", "Bob's mobile is 07700 900111").
- **GLiNER2.5 was tried first** ([`gliner-probe.txt`](gliner-probe.txt)): it marked every real value at confidence
  0.99–1.00, but also names as ID numbers ("Maya Hart", "Priya") and blood-test names as blood groups, missed the spoken
  combination, and took 290 s for 53 texts. The rules are exact, take milliseconds, and are unit-tested.
- **The graph.** `Identifier`, `Secret`, `ContactPoint`, `Address`, `Expiry` and `MedicalDetail` nodes under
  Personal's ontology (`assets/memory/personal-ontology.yaml`), each with its label, exact value, whose it is and the
  sentence it came from, linked to the organization that issued it (`ISSUED_BY`, `RENEWS_WITH`) or the person a phone
  number belongs to (`CONTACT_OF`) when memory knows them: 11 of 23 linked. Rebuilt from the notes and documents when
  they change. The graph browser shows each node by what it is ("Wi-Fi password"), never its value.
- **Answering.** `personal/PersonalAsk` reads the question for the kind of detail (a number, a code, a contact, an
  address, an expiry, a medical detail), whose ("my", "Rosa's", "my mum's", and "Daniel's sister" through memory's
  links, so q06 of Maya's 25 is now answered from here), and its topic words. Records whose own words (label, sentence
  and the sentences either side; a document as a whole) hold every topic word answer; when several do, or only some
  words match, d1 chooses among them, with "none of these" as an option. The answer gives the record's value and where
  it came from ("Your NHS number is 999 123 4567 (from your note of 7 April 2026)"). The user's own detail that isn't
  recorded is refused ("I don't have your passport number in your notes or documents"); someone else's is left to the
  phone's contacts.
- **Not read aloud.** In Live, an ID number or a password is shown, not spoken: "It's on your screen. I don't read
  numbers and passwords aloud."

## Held out, twice

**Held-out set 1** (`personal_questions_heldout.jsonl`, 16 questions written after run 4, before any change, run once):
**92%** (11 of 12), **3 of 4** refused. It found: "What's the password for the internet?" refused (nothing tied
"internet" to "Wi-Fi", and d1 chose none, 0.73); "What's my gym membership number?" taken by Finance, which read
"membership" as money; wording ("wi-Fi network", "Claims and questions is…", a licence's expiry refused as its
"number"). Fixed with a short table of words for the same thing (internet and Wi-Fi, mum and mother, licence and
license, mobile and phone), only "number"-like words asking for a number (not "licence" or "policy" alone), Finance
leaving account, membership and card numbers, PINs and passwords to Personal, and the wording.

**Held-out set 2** (`personal_questions_heldout2.jsonl`, 16 new questions written after those fixes, run once):
**83%** (10 of 12), **3 of 4**. All three misses came from d1's "none of these" on records that matched only some of
the question's words, which it got wrong both ways at close to even odds: "What's my address at the moment?" and "What
blood group did the donor centre say I am?" refused (0.53 and 0.52 for none), "What's my work email?" given her personal
email, because "she works nights", about Rosa two sentences earlier, made it a "work" email. Fixed by matching a note's
record on its own sentence and the sentences either side, and by ignoring filler ("at the moment", "say", "again").

| Set | Run once | After the fixes | Not recorded (once → after) |
|---|---|---|---|
| Personal's 25 (built against) | — | **100%** (20/20) | 5/5 |
| Held out 1 | **92%** (11/12) | 100% (12/12) | 3/4 → 4/4 |
| Held out 2 | **83%** (10/12) | 100% (12/12) | 3/4 → 4/4 |

Both held-out sets have been used for fixes, so the "after" numbers are no longer held-out numbers.

## The rest of Nodel, after the new data and Personal

| Check | Before | With the 7 new notes, before Personal | With Personal |
|---|---|---|---|
| Health's 25 | 100%, 5/5 | — | **100%, 5/5** |
| Finance's three sets | 100% each | — | **100% each** (her bike is new spending) |
| Maya's document questions | 8/8 | 8/8 | **8/8** |
| Maya's 25 questions | 95%, 18 all points | 93%: q06 lost | **98%, 19 all points** (best yet) |
| Live's 9 clips | 9/9 | — | 8/9 (below) |

- **q06** ("What's the phone number for Daniel's sister?"): with the new notes, LFM3 found "[5] states Rosa's (Daniel's
  sister) number is 07700 900123" and then answered NOT_FOUND. Personal now answers it from the graph, through memory's
  link from "Daniel's sister" to Rosa.
- **Live** found a regression: "Remind me to call the dentist tomorrow at 10" was taken as a question about the
  dentist's number. Personal now takes only questions ("remind me what…", "remind me of…"), not requests ("remind me
  to…"), and the reminder is made again. A second Live change isn't Personal's: the misheard clip "Tom a flight" was
  answered from an unrelated note about Tom in 2 of 3 runs, instead of "Sorry, I didn't catch that" (LFM3 answering a
  fragment; Live's rule for a misheard clip applies only when the notes give nothing).
- **Two general fixes on the way:** typed document retrieval no longer answers with a document of another type, and a
  "where" question about something not stored as a document ("Where's my passport?") is answered from the notes
  instead of listing them.

## An email that was sent is a message (9 December 2026)

"How did I feel when I sent the email turning down Leeds?" came to Personal, since any question with "email" counted as
asking for a contact detail, and got "I don't have the email turning down Leeds in your notes or documents". Now an
email after sent, received, wrote, read, forwarded, answered or replied to is a message and doesn't count
(`PersonalAsk.asked`); "What email did I give Rosa?" and "What's my work email?" still do. The question now gets "“Felt
relieved the moment you sent the email.” [6]" from the notes (its set 90% → 100%). Personal's three sets stay at 100%
with every "not recorded" right; which agent answers 214/229 and held out 36/40, two-agent 93%, unchanged. Raw:
[`runs/email-message/`](runs/email-message/).

## Limits

- One author wrote the data, the questions and the code; the held-out sets were written without running them first,
  but by someone who knew the rules.
- A detail is found only with its label nearby, in English, and phone numbers only in UK shapes. A bare "2580" in a note
  isn't a code.
- d1's "none of these" is close to even odds on partial matches; the fix narrowed when it is asked, not how well it
  answers.

Raw output: [`personal-run1-baseline.txt`](personal-run1-baseline.txt), [run 2](personal-run2-graph-not-built.txt),
[run 3](personal-run3-graph.txt), [run 4](personal-run4.txt), [final](personal-final.txt), held out
[1](personal-heldout-run1.txt) and [2](personal-heldout2-run1.txt) run once, and after the fixes
([1](personal-heldout-after-fixes.txt), [2](personal-heldout2-after-fixes.txt)); GLiNER's probe:
[`gliner-probe.txt`](gliner-probe.txt).
