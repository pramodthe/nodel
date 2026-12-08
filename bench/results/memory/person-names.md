# Who memory thinks people are: two wrong people, traced and fixed

Held-out questions found two person cards that were wrong: "Who is Tom?" opened Jonah's ("Jonah is moving to Leeds…"),
and "Who is Dr Okafor?" found nobody, so the notes search answered "You are Maya Hart, who sees Dr A. Okafor…". A copy
of the phone's memory file, read with Relate, showed why: Tom had been merged into Jonah on 7 December (Jonah kept
"tom" as another name), and the doctors were people called "Dr A" and "Dr L", with no Okafor or Mensah at all.
realme GT 7 Pro, Maya's synthetic notes and documents.

## "Dr A": the name finder stops at the dot

GLiNER2.5, run on the phone on the exact lines (`--es spike gliner-names`):

| Line | GLiNER's person | Learned as |
|---|---|---|
| "Requested by: Dr A. Okafor" (three lab reports) | "Dr A." | "Dr A" |
| "Thank you for attending your annual review with Dr A. Okafor." | "Dr A." | "Dr A" |
| "Dentist: Dr L. Mensah" | "Dr L." | "Dr L" |
| "Neurologist appointment with Dr. Okafor." (Maya's notes) | "Dr." | nothing (a title alone is dropped) |
| "Mrs Okoye at number 39 has the spare key." | "Mrs Okoye" | "Mrs Okoye" |

**Fix** (`LfmExtraction.fromSpans`): a person span that stops at a title's or an initial's dot takes the capitalised
word after it, without the initial or a possessive: "Dr A. Okafor", "Dr. Okafor" and "Dr. Okafor's clinic" are all "Dr
Okafor". A name that ends a sentence isn't joined to the next one ("I met Tom. Then…").

## Tom into Jonah: a lower-case name is a role word to the memory library

relate-memory (0.2.0) merges two people on its own only when their names share a word, or one is a *role word*
("sister", "boss") and the other a named person with the same link to the user; it decides a name is a role word by its
being all lower case. Maya's voice notes write names in lower case ("anyway I told tom I'd give him an answer"), so
"tom" was taken for a role word and joined to Jonah, a named person with the same kind of link to Maya. The merge
happened three minutes after Maya's 25 questions had been asked in Ask, at a time when every chat turn was still learned
from; whether it was merged silently or through a "maybe the same" card answered yes can't be told now, but either way
the lower-case name is what made it possible.

**Fix** (`LfmExtraction.capitalised`): a person's name written in lower case gets capitals as a name has ("tom" → "Tom",
"aunt carol" → "Aunt Carol"); a role word itself ("sister", "best friend", "mum") stays as it is, so the library's rule
still merges "my sister" into Anna.

## The repair

The phone's app data was backed up (`backups/nodel-phone-2026-12-08-before-name-repair/`), memory was emptied
(`--ez memory_forget true`) and every note and document learned again (`--ez memory_backfill true`, 65 parts, about 4
minutes). A merge can't be undone in place: relearning only the notes about Tom would still have found "tom" as Jonah's
other name.

| | Before | After |
|---|---|---|
| People | "Dr A", "Dr L", "tom" merged into Jonah, "sam", "aunt carol" | "Dr Okafor", "Dr Mensah", Tom, Jonah, Sam, Aunt Carol; no wrong merge |
| "Maybe the same" pairs flagged for the user | — | "Carol" / "Aunt Carol" in the first relearn (a shared word: asked, not merged) |
| "Who is Tom?" | Jonah's card | Tom's card |

Every benchmark on the relearned memory: Health, Finance and Personal 100% on all nine sets with every "not recorded"
right; two-agent questions 90%; Maya's 25 98%; the router's second held-out set 90% (94% before: the only change is
below).

## The card's sentence

After the repair the right cards opened, but two said only the name ("Tom.", "Dr Okafor."). The sentence at the top
is written by LFM3 from the notes that name the person (`memory/WhoIsModel`), and the phone's log showed two causes:

- **Dr Okafor:** only notes containing "Dr Okafor" exactly were given, and Maya writes "Dr. Okafor", the letter "Dr A.
  Okafor": no note was found, so LFM3 was never asked. Now a note names someone when it has every word of the name but
  a title, whatever its dots and initials, and the reply's sentence isn't cut after "Dr.".
- **Tom:** LFM3 wrote "Tom is your friend [4]. He kept you on the Leeds launch work…". No note calls Tom a friend (he's
  Maya's boss), so the guessed tie was removed, as designed, and nothing was left. Only the first sentence is ever used,
  because the later ones join facts the notes keep apart ("he's thrilled about it" is Jonah). Now, when the sentence is
  dropped, LFM3 is asked once more for what the person did, without a tie. On the Mac with the phone's LFM3 file, over
  Maya's notes for 10 people, that prompt's first sentence was true for all 8 it wrote one for ([`../agent/router/whois.txt`](../agent/router/whois.txt)).

| On the phone | Before | After |
|---|---|---|
| "Who is Dr Okafor?" | "Dr Okafor." | "Dr Okafor is a neurologist who increased your evening dose to 750mg and instructed you to take it by 9pm." |
| "Who is Tom?" | "Tom." (before the repair: Jonah) | "Tom took the Leeds answer better than expected and kept you on the launch work." |
| The router's second held-out set | 90% | 94% |
| Maya's 25 | 98% | 98% |

## Still wrong

- "Who is Sam?" → "Sam is Priya's breakup partner, but you told her not to tell anyone yet": Priya asked Maya not to
  tell, not the other way round (the first prompt's sentence, as before this change).
- Facts learned from the lab reports' tables are attached to Dr Okafor now that the reports name her ("Dr Okafor
  INTERESTED_IN Sodium"); before, they were attached to "Dr A".
- The library's rule is unchanged: a lower-case person from anything other than Nodel's extraction would still be taken
  for a role word.

## The user's own name (8 December 2026)

The memory graph viewer showed "Ms Maya Hart" as a person apart from the user, a hub of 36 facts (her policy, her
address, her lab reports): memory learned her from the letters and documents addressed to her, and nothing told it that
name is the user. Nodel's extraction never writes `ALIAS_OF` (it is skipped), so "my name is Maya Hart" wouldn't have
linked it either, and relate-memory's "same person" answer (`settleDuplicate`) keeps a real name over a lower-case
one: the user's entity is named "user", so it would have folded the user into "Ms Maya Hart".

Now You → Your name (Maya's demo fills in "Maya Hart") folds every person memory knows by that whole name, with or
without a title, into the user, with relate-memory's own merge query keeping the user (`memory/YourName`); it runs when
the name is saved and after each learned part. On the phone (memory backed up first to
`backups/nodel-phone-2026-12-08-before-your-name`): "Ms Maya Hart" and "Maya Hart" now point at the user, who has 79
facts (44 + 36, one combined) and both names as aliases.

| Set, after the fold | Before | After |
|---|---|---|
| Maya's 25 | 95% | 95% |
| Personal, held out | 100%, 100% | 100%, 100% |
| Notes | 91% | 91% |
| Routing, 229 one-agent messages | 214 | 214 |

Limits: the facts that came with her are as good as their extraction: "You EMPLOYED_BY Seafront Dental Practice" (she
is a patient there) was wrong before, and is now the user's. The demo documents' banner ("fictional data made for the
Maya demo") was learned as an event, "Maya demo", that involved the vitamin results.
