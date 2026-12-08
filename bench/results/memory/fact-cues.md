# Facts need words for them near their other end

Folding "Ms Maya Hart" into the user ([person-names.md](person-names.md)) put her documents' facts on the user, and the
memory graph viewer showed them: 75 facts with the user as subject, about a third of them false. realme GT 7 Pro,
Maya's synthetic notes and documents.

## What was wrong, labelled against Maya's notes

| Kind of error | Examples | About |
|---|---|---|
| A letterhead made the user's employer | EMPLOYED_BY Sussex Pathology, Royal Sussex County Hospital, Octopus Energy, Seafront Dental Practice, Fernhill Neurology Clinic, NHS Trust | 10 |
| Family that isn't | the user PARENT_OF Tom and of Aunt Carol, RELATIVE_OF Tom and Daniel, Rosa RELATIVE_OF the user (she is Daniel's sister) | 5 |
| Lab results owned or given | OWNS Sodium, OWNS Vitamin B12, GAVE Albumin, WANTS_TO_BE levetiracetam | 6 |
| A quote that says nothing of it | EMPLOYED_BY pedal works ("Cancelled the gym."), RECOMMENDED Tom ("Tom was really kind about Wednesday.") | 5 |
| Mentioned, so "interested in" or "booked" | INTERESTED_IN Sodium, Sunday night, Maya demo; BOOKED kettle, Argos, router | ~30 |

## Cause

d1 answers yes or no to each fact the ontology allows between two things a message names. It said yes when the message
named both and nothing more. Nodel already set a family or manager fact to 0 without a word for it, but looked for the
word anywhere in the message: note 9 says "Mum" at its start, so "Messaged Tom that I'd be offline" made the user Tom's
parent.

## The rule (`memory/FactCues`)

For 17 fact types, a cue word must be near the fact's other end: within its sentence (a line of a document), eight
words each side, the name itself not counting ("pedal works" is no job). Jobs need "work", "job", "joined",
"freelance"…, or for someone else a job title ("Dr. Patel at Northgate Surgery is my GP"; a letter's "Consultant
Neurologist" is never the user's job). A family word owned by someone else ("his sister Rosa") isn't the user's
family. A fact whose other end the message doesn't write isn't supported by it. Every other type is as d1 said.

| Set (phone, `--es memory_gold phone`) | Facts F1 | Precision / recall | Ended | Traps |
|---|---|---|---|---|
| Gold, before | 0.86 | 0.82 / 0.90 | 4/6 | 1/7 |
| **Gold, with the rule** | **0.89** | 0.87 / 0.90 | 5/6 | **0/7** |
| Held-out, before | 0.80 | 0.81 / 0.79 | 4/5 | 1/6 |
| **Held-out, with the rule** | **0.87** | 0.89 / 0.86 | 4/5 | 1/6 |

The held-out set isn't untouched: its "Dr. Patel … is my GP" (lost in the first try) showed that a job title counts for
someone else. Raw: `bench/extraction/results/cues/`.

## Maya's memory

New messages get the rule; what memory learned before it was checked the same way (`--ez memory_cue_check true`, which
lists, and `--ez apply true`, which removes; memory backed up first to `backups/nodel-phone-2026-12-08-before-cue-check`
and `…-cue-check-2`). The dry runs were read fact by fact: one true fact was lost ("Dr Mensah EMPLOYED_BY Seafront
Dental Practice": the line "Dentist: Dr L. Mensah" was cut at the initial's dot), fixed before removing anything.
142 facts were removed. The user now has 13: allergic to penicillin, works at Northlight, gave blood, likes Daniel,
Gemma and Priya, a member of Preston Park Surgery, owns Keppra and the blue folder, lives in Brighton; still wrong:
"lives at Brighton Churchill Square" (an address line) and "wants to work at Halcyon" (she freelances for them).

Lost with the noise, weak but arguably true: INTERESTED_IN The Overstory (she's reading it), Priya INTERESTED_IN the
concert, PLANS_TO_VISIT Royal Sussex County Hospital (an appointment; Plans has it).

| Set, after the 142 were removed | Before | After |
|---|---|---|
| Maya's 25 | 95% | 95% |
| Notes, newest notes set | 91%, 87% | 94%, 87% (the gain is "Why do I walk to work now?", now naming the cancelled gym: not traced, may be run to run) |
| Personal, three sets | 100% | 100% |
| Two-agent | 93% | 93% |
| Routing, 229 one-agent messages | 214 | 214 |

## The demo documents' banner (9 December 2026)

Seven of Maya's synthetic documents carry a line saying so ("SAMPLE REPORT - fictional data made for the Maya demo. Not
a real patient.", "Sample for demonstration only."). Memory learned it as an event, "Maya demo", that "involved" every
lab result (13 facts), and a thing called "Sample". Such a line now stays on the document but isn't learned
(`NotesConnector.learnable`; a note that mentions "a urine sample" is left alone). The seven documents were learned
again on the phone (memory backed up first to `backups/nodel-phone-2026-12-09-before-banner-relearn`): 27 facts of the
old text forgotten, 29 learned; "Maya demo" and "Sample" are gone. Their new facts showed two more types to check,
MEMBER_OF ("Brighton Health Diagnostics", where she is a patient) and WORKS_IN ("UREA & ELECTROLYTES", a panel
heading): with cue words ("registered", "joined", "school", "club"…; the job words), gold and held-out are unchanged
(0.89, 0.87), and the check removed exactly those two (backup `…-before-cue-check-3`).

| Set, after | Before | After |
|---|---|---|
| Maya's 25 | 95%, "not in the notes" 3 of 5 | 95%, 4 of 5 ("What is Dr. Okafor's first name?" now "I couldn't find that", before "A.") |
| Personal, newest notes set | 100%, 87% | 100%, 87% |

Memory now holds 90 people, places and things and 101 facts (130 and 258 before the clean-up).

## The empty things that headed the graph's clusters (9 December 2026)

"repeat", "train", "visit" and "six months for driving" still labelled clusters of the graph. Two causes: the check
looked only at current facts, and "user INTERESTED_IN visit" had ended (the viewer draws ended facts as history); and
six more types were said yes to on a mention: INVOLVED ("Halloween involved soup", "repeat involved Ferrous
fumarate"), PARTNER_WITH and SUBSIDIARY_OF between a letter's organisations, LIKES ("Jonah likes Tom" from "Tom took
the Leeds answer better than I expected"), DISLIKES and RESIDES_AT ("Priya lives on the Downs" from a walk there). They
have cue words now, and the check reads ended facts too. Liking is looked for further from the name (20 words: "Priya
and I are going to take it together… living with my best friend"), punctuation isn't a word ("Daniel joined us — he's
a sound engineer, really funny"), and a street word marks an address ("Flat 3, 41 Ditchling Rise"): each found in the
dry run, where they would have removed a true fact. LOCATED_IN and LOCATED_AT are as before: an address line ("North
Street, Brighton") is real evidence of where a place is.

| Set (phone) | Before any cues | 17 types | 23 types |
|---|---|---|---|
| Gold, facts F1 | 0.86 | 0.89 | **0.90** (0.90 / 0.90) |
| Held-out, facts F1 | 0.80 | 0.87 | **0.89** (0.92 / 0.86) |

The check then removed 29 facts (backup `…-before-cue-check-4`), all empty or weak: the weak ones are "the day trip
involved the train", "the concert involved tickets", "Blood Sciences is part of the hospital", "you plan to visit Hove"
(the lunch; Plans has it). Memory now holds 70 people, places and things and 75 facts; the graph's labels are people
and places (Tom, Rosa, Priya, Aunt Carol, Gemma, Mrs Okoye, Preston Park Surgery, Brighton).

| Set, after | Before | After |
|---|---|---|
| Maya's 25 | 95% | 95% |
| Notes | 94%, "not in the notes" 3 of 5 | 94%, 4 of 5 ("What is Dr. Okafor's first name?" now "I couldn't find that") |
| Personal, held out | 100%, 100% | 100%, 100% |
| Two-agent, routing | 93%, 214 | 93%, 214 |

## Limits

- A cue word near the name is enough, whatever it says ("Tom's colleague" is a job word near Tom).
- A fact the message only implies is lost when its type is checked and no cue is near it.
- Facts of the other types (KNOWS, LOCATED_IN, LOCATED_AT, HEADQUARTERS_AT, ALLERGIC_TO…) are as d1 said: a receipt's
  shop address still makes "kettle LOCATED_AT Brighton Churchill Square".
