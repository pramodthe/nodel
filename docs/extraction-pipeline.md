# How a note becomes memory

How a note becomes entities and facts in Brain2's memory graph. Memory is [relate-memory](https://github.com/pramodthe/relate-memory) on one embedded Relate graph file (`memory.rl`); Brain2 supplies the models and the privacy steps around it.

```mermaid
flowchart TD
  N[Note saved<br/>text · voice · share · photo OCR] --> J[(Durable job queue<br/>Room)]
  J --> C[Chunker + EmbeddingGemma<br/>pieces of the note, for Ask]
  J --> M[MemoryIngest<br/>saves each piece as a message, queues extraction]
  M --> H{Cloud organising on<br/>and not about health?}
  H -->|no: the default| XN[Qwen3.5-4B on the NPU<br/>one call, typed answer by grammar]
  H -->|yes| NS[Qwen lists the names<br/>+ a rule for capitalised words]
  NS --> S[CloudPayload.seal<br/>names become tokens · leak assertions]
  S --> XC[Cloud model: Fireworks, your key<br/>sees tokens only]
  XC --> NB[Names put back on the phone<br/>in the note's own spelling]
  XN --> EV[relate-memory<br/>ontology check · evidence quote must be in the message]
  NB --> EV
  EV --> G[(Memory graph<br/>Entity · Fact · Message · Preference)]
```

| Step | Where | What it does |
|---|---|---|
| Save | `memory/MemoryIngest.kt` | Each piece of a note is saved to memory as a message, so it is searchable at once. Extraction is queued and survives the app being closed. |
| Keep on the phone? | `memory/HealthWords.kt`, `memory/MemoryAdapters.kt` (`OnDeviceOnly`) | A note that mentions health (a wide word list), or a medical or prescription document, is extracted on the phone only. So is every note unless a Fireworks key is saved and **You → Organise notes with the cloud model** is on (it is off by default). |
| Find the names | `memory/MemoryModel.kt` (`spotNames`), `core/privacy/NameSpotter.kt` | Only before a cloud call: Qwen lists the names in the note; a rule adds capitalised words it missed and drops ordinary words. If the phone can't check a note, it is not sent. |
| Hide them | `core/privacy/CloudScope.kt`, `core/privacy/Privacy.kt` (`CloudPayload.seal`) | Every name memory knows, and every name ever found in a note, becomes a token (`[NAME_3]`). A person is one token however they are written. Leak assertions block the request if a name is still there. The request is listed in the privacy ledger. |
| Extract | `memory/Brain2ChatModel.kt` | Qwen on the phone (one call per part, about 35 s on the reference phone) or the cloud model proposes entities, facts and preferences, each fact with a quote as evidence. The answer's shape is fixed by a grammar built from `MemExtraction`. |
| Put names back | `Brain2ChatModel.namesBack` | Tokens become names again on the phone. Where the reply quotes the note, each name is spelt as the note spells it at that place ("Tom", not "Tom Reed"), so the quote can be found. |
| Check | relate-memory | A fact is kept only if its type is allowed by the library's ontology and its quote is found in the message. A new value of a single-valued fact ends the old one, which stays as history. |
| Read | `memory/NoteMemory.kt`, `memory/MemoryAgent.kt`, `memory/MemoryQuery.kt` | What a note taught Brain2 (the note page), Ask's answers by the memory library's agent, and Cypher for the graph browser. |

**Design principle: the model proposes, code verifies.** Nothing a model says is stored without its quote being found in the user's own words.

**Measuring it.** On a 28-message gold set, facts F1 was 0.90 with cloud Gemini and names hidden, and 0.37 with Gemini Nano on the phone, both measured before the switch to Qwen. **Qwen on the phone scores 0.52** (precision 0.52, recall 0.53; entities F1 0.92; 4/4 preferences; 1 of 7 false facts kept), measured on 5 Dec. Its usual mistakes: whose fact it is ("Anna recommended…" stored as the user's), the relation type ("my doctor" as a partner), and a negated fact kept ("I never worked at…"). Run it on the phone with `adb shell am start -n app.brain2/.MainActivity --es memory_gold nano` (the phone's model, now Qwen; about 16 minutes with Brain2 open), or `cloud` with a Fireworks key; debug builds only.

**Known gaps.**
- Moving a note to the trash removes its messages and the facts only it stated; a fact between entities that other notes still mention can stay.
- A note whose extraction fails twice is skipped until the app restarts or the note changes (it stays searchable as text).
- A small model on the phone misses some facts and proposes some the ontology or the quote check rejects (on the reference phone, 0–5 per note were dropped). Pronouns it gives as names ("she", "her") are dropped in code before memory stores them (`memory/ExtractionCleanup.kt`).

See also: [ontology.md](ontology.md).
