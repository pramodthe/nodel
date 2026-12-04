# What memory may store

Brain2 no longer has an ontology of its own. Its memory is [relate-memory](https://github.com/pramodthe/relate-memory), and the library's **personal** ontology decides which kinds of things and facts may be stored. (The earlier "Brain2 Life Ontology" and the code that read it are on the `main` branch.)

## The ontology

It is one YAML file in the library (`ontology/personal.yaml`), read at start-up:

- **Entity types**, each with a base type (`PERSON`, `ORGANIZATION`, `LOCATION`, `EVENT`, `OBJECT`) and a description that is shown to the extraction model.
- **Relationships**: the allowed facts, as `(source) -[TYPE]-> (target)`, for example `EMPLOYED_BY`, `RESIDES_AT`, `SIBLING_OF`, `KNOWS`. The model may only use these, and code drops any fact that fits no rule.
- `single_valued: true` on a relationship means a source has one current target at a time, so a new one ends the old one. It is not used for places, which are nested (a hotel is in a station and in a city).
- `symmetric: true` means the direction doesn't matter ("Anna SIBLING_OF user" is the same fact as "user SIBLING_OF Anna").

## What is in the graph file

| Node | Holds |
|---|---|
| `Entity` | A person, place, organisation, event or thing: `name`, type, aliases |
| `Fact` | One fact between a subject and an object: its `type`, when it became true, and `valid_until` once it no longer is |
| `Message` | A piece of a note, or a chat turn, with its text and date |
| `Preference` | Something the user likes, dislikes or wants |
| `User`, `Conversation`, `Chunk` | The user, a note or chat session, and the searchable pieces of a message |
| `ReasoningTrace`, `ReasoningStep`, `ToolCall` | How an answer was reached, for thumbs up and down |

| Relationship | Means |
|---|---|
| `(Entity)-[:SUBJECT_OF]->(Fact)-[:OBJECT]->(Entity)` | The fact, its subject and its object |
| `(Message)-[:STATES {evidence}]->(Fact)` | The message that said it, with the exact quote |
| `(Message)-[:MENTIONS]->(Entity)` | The message names the entity |
| `(User)-[:HAS_PREFERENCE]->(Preference)` | A preference of the user |
| `(Fact)-[:SUPERSEDED_BY]->(Fact)` | The fact was replaced by a newer one |

Browse it in the app under **You → Memory graph**, which runs Cypher against this file. A query that changes memory asks first.

See also: [extraction-pipeline.md](extraction-pipeline.md).
