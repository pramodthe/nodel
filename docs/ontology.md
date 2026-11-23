# Brain2 Life Ontology v1

The context graph is only as good as its ontology: the agreed list of **what kinds of things exist** in a person's life, **how they can be related**, and **what each relationship means**. Brain2's ontology is one Kotlin file, [`app/src/main/java/app/brain2/graph/Ontology.kt`](../app/src/main/java/app/brain2/graph/Ontology.kt), and everything that touches the graph reads from it.

```mermaid
flowchart LR
  O[Ontology.kt<br/>classes · relationships · domain/range ·<br/>symmetry · inverses · cardinality ·<br/>qualifiers · evidence wording]
  O --> DDL[Relate schema<br/>constraints · indexes · Ontology.guard]
  O --> VAL[Validator<br/>vocabulary · synonyms · inverse swaps ·<br/>range inference]
  O --> RULES[RelationRules<br/>evidence + domain/range checks]
  O --> Q[Graph queries<br/>labels · edge types]
  O --> B[B10 benchmark<br/>symmetric matching]
  O -. unit test keeps in step .-> P[extract.v4 prompt]
```

## Why a curated ontology, not a generated one

Brain2's domain is fixed and small: one person's life. Tools that *generate* ontologies, like [Neo4j Labs' create-context-graph](https://github.com/neo4j-labs/create-context-graph) or [NVIDIA's auto-ontology](https://github.com/NVIDIA/auto-ontology), solve a different problem: unknown or enterprise domains, cloud LLMs and server databases. Brain2 borrows two ideas from them and keeps the ontology hand-curated and on-device:

- **POLE+O class layer.** create-context-graph's base is Person, Object, Location, Event, Organization. Brain2's classes specialise it: Event becomes the `Fact` classes, and Object splits into Project, HealthItem, Topic and Thing.
- **Validate the ontology against real questions, and fold corrections back in** (auto-ontology). The B10 benchmark questions test it, and user corrections become `source = user` edges.

## Classes (node labels)

| Class | Room type | Superclass | Standard | Meaning |
|---|---|---|---|---|
| `Person` | person | Agent | schema:Person, foaf:Person | A human being. The writer is the `Person` with `self = true` ("You"). |
| `Organization` | org | Agent | schema:Organization | A company, shop, clinic, school or team. |
| `Place` | place | — | schema:Place | A city, area, venue or address. |
| `Project` | project | — | schema:Project | A piece of work or personal endeavour. |
| `HealthItem` | health | — | schema:MedicalEntity | A condition, medication or treatment. |
| `Topic` | topic | — | schema:DefinedTerm | A recurring subject. |
| `Thing` | thing | — | schema:Thing | A named object, document or item. |
| `Fact` | — | — | see below | A reified, dated statement with a quote, a confidence and a source. |
| `Note` | — | — | prov:Entity | The source text. |

**Fact classes:** Event (schema:Event), Decision (schema:ChooseAction), Commitment (schema:PlanAction), Instruction (schema:HowTo), Feeling, Observation, Purchase (schema:BuyAction).

## Relationships (one relationship type each)

| Predicate | Domain → Range | Properties | Standard |
|---|---|---|---|
| `family_of` | Person → Person | qualified (mother, sister, aunt…) | schema:relatedTo / parent / sibling / spouse |
| `partner_of` | Person → Person | symmetric, functional | schema:spouse |
| `ex_partner_of` | Person → Person | symmetric | — |
| `friend_of` | Person → Person | symmetric | foaf:knows |
| `colleague_of` | Person → Person | symmetric | schema:colleague |
| `manages` | Person → Person | inverse: reports_to, managed_by | schema:employee (inverse) |
| `works_at` | Person → Organization, Project, Thing, Place | functional | schema:worksFor |
| `client_of` | Organization, Person → Person | — | schema:customer (inverse) |
| `lives_in` | Person → Place, Thing | functional | schema:homeLocation |
| `owns` | Agent → Thing, Place, Organization, Project | — | schema:owns |
| `located_in` | Organization, Place, Thing → Place | — | schema:containedInPlace |
| `part_of` | Organization, Project, Thing, Place → Organization, Project, Thing | — | schema:isPartOf |

- **Functional** means one *current* value per subject. A new `lives_in` supersedes the old one: the old edge's `valid_to` is set (OWL-Time interval semantics, task 40).
- **Symmetric** predicates are stored once and matched in both directions.
- **Inverse synonyms** (e.g. "reports_to") are stored as the canonical predicate with subject and object swapped.
- **Qualifier values** for `family_of` are a closed table. Informal forms map onto them: mum → mother, gran → grandmother.

Every edge carries `qualifier, valid_from, valid_to, quote, note_id, confidence, source` (provenance, PROV-O style). `source` is one of `model` (proposed by the on-device model and verified by code), `rule` (deterministic pattern) or `user`.

**Fact participation:** `INVOLVES(Fact → any class, role)`. The role comes from the entity's class: `at` for a Place, `for` for a Project, otherwise `about`.

**Decision traces:** `LINK(Fact → Fact, kind)` with kind ∈ `because`, `led_to`, `fulfils`, `supersedes`, `contradicts`.

## How Relate enforces it

The graph lives in an embedded **Relate by Neo4j** database. Relate is schema-optional, so the ontology is enforced in
two places, both generated from `Ontology.kt`:

- **Identity, in the database.** `Ontology.ddl()` creates uniqueness constraints and indexes (run on every open):

  ```cypher
  CREATE CONSTRAINT entity_id IF NOT EXISTS FOR (n:Entity) REQUIRE n.id IS UNIQUE;
  CREATE CONSTRAINT fact_id   IF NOT EXISTS FOR (n:Fact)   REQUIRE n.id IS UNIQUE;
  CREATE CONSTRAINT note_id   IF NOT EXISTS FOR (n:Note)   REQUIRE n.id IS UNIQUE;
  CREATE INDEX person_id IF NOT EXISTS FOR (n:Person) ON (n.id);   // one per class
  ```

  Every entity carries its class label and `Entity` (`(:Entity:Person {…})`), so "any entity" queries match `(e:Entity)`.

- **Domain × range, at write time.** Every typed edge passes `Ontology.guard(predicate, subject, object)` before it is
  written; anything outside the ontology is logged and skipped, never stored. A unit test checks that the guard allows
  exactly the domain × range pairs, and the on-device graph check audits stored edges (0 outside the ontology).

On the reference phone, trying to store "Halcyon (an Organization) is a friend of a Person" is refused:

```
Organization -[FRIEND_OF]-> Person is outside the ontology (domain Person, range Person)
```

## Checks applied to what the model proposes

1. **Vocabulary:** the predicate, or one of its synonyms or inverses, must be in the ontology.
2. **Grounding:** the quote must be found in the note (the same check facts get).
3. **Evidence wording:** the quote must contain the predicate's cue words. "friend_of" needs friend, mate…
4. **Domain and range:** endpoint classes must fit. An unknown endpoint gets its class from the range (rdfs:range entailment): the object of `works_at` becomes an Organization.
5. **First person:** an edge to "You" needs first-person wording ("my friend", not "her friend").
6. **Stop-list:** "all my friends" or "the team" is not an entity.

Measure them with `adb shell am start -n app.brain2/.MainActivity --es spike b10` against the 23 gold relationships in
`testdata/maya/relations_expected.jsonl` (precision and recall of the stored edges).

## Example queries

```cypher
// Who is Daniel's sister?
MATCH (s:Person)-[r:FAMILY_OF]->(:Person {name:'Daniel'}) WHERE r.qualifier = 'sister' RETURN s.name;
// Who do I know at Halcyon?
MATCH (p:Person)-[:WORKS_AT]->(:Organization {name:'Halcyon'}) WHERE p.self = false RETURN p.name;
// Where does Aunt Carol live now?
MATCH (:Person {name:'Aunt Carol'})-[r:LIVES_IN]->(pl) WHERE r.valid_to IS NULL RETURN pl.name;
// How is Tom connected to Rosa? (typed edges + shared facts)
MATCH (a:Person {name:'Tom'}), (b:Person {name:'Rosa'})
MATCH p = shortestPath((a)-[:FAMILY_OF|FRIEND_OF|COLLEAGUE_OF|MANAGES|INVOLVES*1..10]-(b)) RETURN p;
```

On the phone this returns: `Tom -[colleague_of]- You -[friend_of]- Priya -[friend_of]- Daniel -[family_of]- Rosa` in about 3 ms (Relate, on the phone).

## Changing the ontology

1. Edit `Ontology.kt`, and bump `Ontology.VERSION`.
2. Run the unit tests. `OntologyTest` fails if the extraction prompt and the ontology disagree.
3. Start the app. The graph is a projection of Room, so a new ontology version rebuilds it (46 notes take about 2 s, and nothing is lost).
4. If the prompt changed, bump `Prompts.EXTRACT_VERSION`. The pipeline re-extracts notes in the foreground.
5. Re-run B10.1 (`--es spike b10`) and record the result.
