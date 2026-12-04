# How a note becomes memory

How a note becomes entities and facts in Brain2's memory graph. Memory is [relate-memory](https://github.com/pramodthe/relate-memory) on one embedded Relate graph file (`memory.rl`); Brain2 supplies the models and the privacy steps around it.

```mermaid
flowchart TD
  N[Note saved<br/>text · voice · share · photo OCR] --> J[(Durable job queue<br/>Room)]
  J --> C[Chunker + EmbeddingGemma<br/>pieces of the note, for Ask]
  J --> M[MemoryIngest<br/>saves each piece as a message, queues extraction]
  M --> H{Mentions health,<br/>or cloud organising is off?}
  H -->|yes| XN[Gemini Nano<br/>ONLY_ON_DEVICE, structured output]
  H -->|no| NS[Gemini Nano lists the names<br/>+ a rule for capitalised words]
  NS --> S[CloudPayload.seal<br/>names become tokens · leak assertions]
  S --> XC[Cloud Gemini<br/>sees tokens only]
  XC --> NB[Names put back on the phone<br/>in the note's own spelling]
  XN --> EV[relate-memory<br/>ontology check · evidence quote must be in the message]
  NB --> EV
  EV --> G[(Memory graph<br/>Entity · Fact · Message · Preference)]
```

| Step | Where | What it does |
|---|---|---|
| Save | `memory/MemoryIngest.kt` | Each piece of a note is saved to memory as a message, so it is searchable at once. Extraction is queued and survives the app being closed. |
| Keep on the phone? | `memory/HealthWords.kt`, `memory/MemoryAdapters.kt` (`OnDeviceOnly`) | A note that mentions health (a wide word list), or a medical or prescription document, is extracted by Gemini Nano only. So is every note when **You → Organise notes with cloud Gemini** is off. |
| Find the names | `memory/MemoryModel.kt` (`spotNames`), `core/privacy/NameSpotter.kt` | Gemini Nano lists the names in the note; a rule adds capitalised words it missed and drops ordinary words. If the phone can't check a note, it is not sent. |
| Hide them | `core/privacy/CloudScope.kt`, `core/privacy/Privacy.kt` (`CloudPayload.seal`) | Every name memory knows, and every name ever found in a note, becomes a token (`[NAME_3]`). A person is one token however they are written. Leak assertions block the request if a name is still there. The request is listed in the privacy ledger. |
| Extract | `memory/MemoryAdapters.kt` (`Brain2ChatModel`) | Cloud Gemini (`memory_cloud_model` in Remote Config, lowest thinking level) or Gemini Nano proposes entities, facts and preferences, each fact with a quote as evidence. |
| Put names back | `Brain2ChatModel.namesBack` | Tokens become names again on the phone. Where the reply quotes the note, each name is spelt as the note spells it at that place ("Tom", not "Tom Reed"), so the quote can be found. |
| Check | relate-memory | A fact is kept only if its type is allowed by the library's ontology and its quote is found in the message. A new value of a single-valued fact ends the old one, which stays as history. |
| Read | `memory/NoteMemory.kt`, `memory/MemoryAgent.kt`, `memory/MemoryQuery.kt` | What a note taught Brain2 (the note page), Ask's answers by the memory library's agent, and Cypher for the graph browser. |

**Design principle: the model proposes, code verifies.** Nothing a model says is stored without its quote being found in the user's own words.

**Measuring it.** On a 28-message gold set, facts F1 was 0.90 with cloud Gemini and names hidden, 0.37 with Gemini Nano's structured output through Firebase AI Logic, and 0.30 with the library's own Gemini Nano adapter (ML Kit). Run on the phone with `adb shell am start -n app.brain2/.MainActivity --es memory_gold cloud` (or `nano`), debug builds only.

**Known gaps.**
- Moving a note to the trash removes its messages and the facts only it stated; a fact between entities that other notes still mention can stay.
- A note Gemini Nano's safety filter refuses is not extracted (it stays searchable as text).
- On the phone only, accuracy is much lower: Nano misses facts and invents some that fail the quote check.

See also: [ontology.md](ontology.md).
