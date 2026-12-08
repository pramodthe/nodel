# How a note becomes memory

How a note becomes entities and facts in Nodel's memory graph. Memory is [relate-memory](https://github.com/pramodthe/relate-memory) on one embedded Relate graph file (`memory.rl`); Nodel supplies the models around it, all on the phone.

```mermaid
flowchart TD
  N[Note saved<br/>text · voice and photos read by LFM3-Omni · share] --> J[(Durable job queue<br/>Room)]
  J --> C[Chunker + LFM2.5-Embedding<br/>pieces of the note, for Ask]
  J --> S[SourceSync<br/>the note becomes a source, learned a part at a time]
  S --> T[GLiNER2.5 base marks the names<br/>spans of the message · LFM3-1.7B without it]
  T --> P[d1: does it state a preference?<br/>if so, LFM3 writes it with an exact quote]
  P --> K[Code lists the candidate facts<br/>every type the ontology allows between their kinds]
  K --> D[d1-2B answers yes or no to each<br/>and whether each current fact ended]
  D --> R[Keep rules<br/>one fact per pair · specific before vague · no dates or amounts as things]
  R --> X[ExtractionCleanup<br/>pronouns · negated quotes · someone else's action]
  X --> EV[relate-memory<br/>ontology check · evidence quote must be in the message]
  EV --> G[(Memory graph<br/>Entity · Fact · Message · Preference)]
```

| Step | Where | What it does |
|---|---|---|
| Save | `memory/sources/SourceSync.kt` | Each note and document is a source: its parts are searchable at once, then learned one part at a time, in the foreground while Nodel is open and in `SourceLearnWorker` in the background. A new capture is sorted first (type, title, dates); learning waits while that is due. |
| Name the things | `memory/LfmExtraction.kt` (`fromSpans`, `retype`), `core/ai/Gliner.kt` | GLiNER2.5 base (194M parameters, on four CPU cores through gliner-rs) marks the people, organisations, places and things the message names, as spans of its words, sentence by sentence. Code joins a title to its name ("Dr" + "Okafor"), drops pronouns, possessives, a role on its own ("His sister") and short codes ("MCV"), and asks d1 whether a one-word place or organisation is a person. Without GLiNER, LFM3-1.7B lists them (`thingsPrompt`, `thingsGrammar`): a GBNF grammar allows only spans of the message or names memory already knows. |
| Preferences | `LfmExtraction` | d1 is asked whether the message states one of the writer's own preferences, allergies, limits (such as a budget) or habits; only then does LFM3 write them, each with an exact quote. |
| List the candidates | `LfmExtraction.candidates` | For every pair of things, every fact type relate-memory's ontology allows between their kinds, as a plain sentence ("Rosa is Daniel's sister"). Facts memory already holds about them are added, to ask whether they ended. |
| Decide | `core/ai/Decider.kt` (`yesNo`) | d1-2B answers yes or no to each sentence with a probability, up to 16 in one pass, reading the message. |
| Keep | `LfmExtraction.keep` | One fact per pair: a specific type at d1 ≥ 0.6 wins over a vague one (`KNOWS`, `LIKES`…), which needs ≥ 0.8. A date, an amount, a feeling or a generic word is never a thing; a fragment of a longer name takes the longer one. A family role the message names ("my mother Rosa") sets that fact's direction (`byRole`), and a family tie or `MANAGES` needs a word for it in the message (`withCues`). |
| Clean | `memory/ExtractionCleanup.kt` | Pronouns given as names are dropped; so are facts whose quote is negated ("I never worked at…") and facts about the user whose quote shows someone else acting ("Anna recommended…"). |
| Check | relate-memory | A fact is kept only if its type is allowed by the ontology and its quote is found in the message. A new value of a single-valued fact ends the old one, which stays as history. |
| Read | `memory/NoteMemory.kt`, `retrieval/AskEngine.kt`, `memory/WhoIs.kt`, `memory/MemoryQuery.kt` | What a note taught Nodel (the note page); Ask's answers, written from the notes, with the graph's links widening the search ("Daniel's sister" also searches Rosa); "Who is" cards; and Cypher for the graph browser. |

Without d1 on the phone, one LFM3 call proposes everything (`NodelChatModel`, a grammar built from `MemExtraction`), and the same cleaning and checks follow.

**Design principle: the model proposes, code verifies.** Nothing a model says is stored without its quote being found in the user's own words.

**Measuring it.** On relate-memory's 28-message gold set, scored with its own `score()`, on the phone: **0.90 facts F1** with GLiNER2.5 naming the things and a cue word required near each fact of 23 types (`memory/FactCues`; precision 0.90, recall 0.90; names F1 0.97; 5 of 6 ended facts recorded; 0 of 7 false facts kept), 2.0 s a message; on a held-out set written for this, 0.89 at 1.5 s. Without the cue words: 0.86 and 0.80 (a letterhead became the user's employer). With LFM3 naming the things: 0.79 and 0.80, at 4.5 s and 3.9 s. LFM3 alone, in one call, scored 0.22; Qwen3.5-4B, the phone's model before December 2026, 0.52 at 12.7 s a message. Run it on the phone with `adb shell am start -n app.nodel/.MainActivity --es memory_gold phone` (debug builds only); the sets, every variant tried and how to replay them from a laptop are in [`bench/extraction`](../bench/extraction/summary.md).

**Known gaps.**
- d1 reads only the new message, so a word that points to an earlier one ("My friend Ingrid works there") loses its fact.
- Vague facts a message implies but doesn't state can get through at d1 ≥ 0.8 ("the user likes aisle seats" next to the preference).
- A role word for someone can become a thing of its own ("Dr Patel OWNS GP").
- Moving a note to the trash removes its messages and the facts only it stated; a fact between entities that other notes still mention can stay.
- A note whose learning fails twice is skipped until the app restarts or the note changes (it stays searchable as text).

See also: [ontology.md](ontology.md).
