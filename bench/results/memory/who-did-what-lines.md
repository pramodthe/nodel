# Who-did-what lines under the notes: tried, not kept

LFM3 turns round who did what when it rewords Maya's diary ("Rang Daniel told you he'd say yes after all", from "Rang
Daniel to say yes after all."). The agents' replies stopped doing that when LFM3 was given labelled facts saying who
did what ([agent replies](../agent/agent-replies.md)). This tried the same for the notes: under each source, a line
saying who did what in its sentences that leave the doer out. realme GT 7 Pro, Maya's synthetic notes, 9 December 2026.

## Where the lines could come from

Not memory's graph. Its 86 facts are mostly fixed relations (Tom works at Northlight, Rosa is Daniel's relative); the
events LFM3 gets wrong (Maya rang Daniel to say yes, Daniel laughed and said he'd tell Rosa, Tom asked her to come up)
aren't relation types of its ontology, so none was learned. Some event facts it holds are turned round the same way
("Gemma GAVE invoice #017": Maya sent it).

So rules built them from the note's sentences (`retrieval/WhoDidWhat`, in commit `EXPERIMENT`): a sentence with no
subject is the writer's ("Rang Daniel to say yes after all." → "You rang Daniel to say yes after all."), and one with
no subject that did something to the writer is done by whoever starts the sentence before ("Told me to take the rest
of the week" → "Tom told you to take the rest of the week"). "He" and "she" were left as they are: which person they
mean takes more than the sentence (picking the person named last would make "Talked about her breakup with Sam. She
asked me not to tell anyone" Sam's request). Each source got "Who did what: …" under it, and the prompt one rule saying
what that line is. A debug switch turned it on and off on the same build.

## Results

The same four sets, lines off then on, run back to back; the replies LFM3 wrote read against Maya's notes
([`who-did-what-lines/labels.json`](who-did-what-lines/labels.json)). The new held-out set
([`notes_questions_heldout5.jsonl`](../../../testdata/maya/notes_questions_heldout5.jsonl), 11 who-did-what questions
written before the runs) ran once in each arm.

| | Lines off | Lines on |
|---|---|---|
| Answerable (32 with an LFM3 reply in either arm): replies stating something false | **11** | **15** |
| Questions the notes don't answer, refused | **6 of 7** | **3 of 7** |
| Key points: notes / `notes-heldout` / `notes-heldout2` / held out | 94% / 73% / 87% / 89% | 90% / 73% / 93% / 89% |

The line worked on its own sentence ("What did Daniel say when I rang to say yes to the flat?" opened "You rang Daniel to
say yes after all, and he laughed saying he'd tell Rosa tonight") but no reply became true: that one added "When you
texted him to thank him, no reply was received" and "He asked you to call her Thursday". Four became false ("You walk to
work… because you are not allowed to drive"; "You asked Gemma to get the logo, packaging and website"; Tom "increased
the evening dose"), and three questions the notes don't answer were answered ("Dr. Okafor's first name is Okafor";
"…so Rosa is Priya's sister"; "Why did Sam move out?" answered with Priya's move). With the longer prompt LFM3 wrote
more: more sentences, several added with "Additionally", one with its reasoning left in ("Actually, no: The question
is…").

Not kept: the code was removed again (commit `REMOVED`). Raw: [`who-did-what-lines/runs/`](who-did-what-lines/runs/).

## Seen in both arms

- "What did Daniel tell Rosa about the deposit?" (not in the notes) got "Daniel told Rosa that you paid £150 on 4 November
  2026 for your half of the holding deposit", from Finance's records, which say only that Maya paid Rosa.
- Sentences added with "Additionally," are the same kind as those added with "also", which Ask leaves out
  ([notes-add-ons](notes-add-ons.md)): of the five seen here, one false ("she needs a £300 holding deposit", of Priya)
  and four true but not asked.
