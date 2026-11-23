# Relate by Neo4j on Android: Brain2's context graph

Device: realme GT 7 Pro (RMX5011, Snapdragon 8 Elite, Android 17). Data: Maya's 40 synthetic notes (`testdata/maya`),
extracted on the phone into Room (the record), then mirrored into the Relate graph. Harness: `--es spike graph-real`.

## Relate on the phone

| | Result |
|---|---|
| Rebuild the graph from Room (40 notes, version-gated backfill) | **1,221 ms** |
| Store on disk | **one 212 KB `.rl` file** (`files/brain2.rl`) |
| Entities / facts / notes / INVOLVES / typed relations / decision-trace links | 34 / 93 / 40 / 106 / 15 / 11 (links match Room's 11) |
| Two-hop facts from Daniel | 22 (6 direct), **19.5 ms** |
| Shortest path Tom → Rosa | Tom –colleague_of– You –friend_of– Priya –friend_of– Daniel –family_of– Rosa, **3.0 ms** |
| "You" relationships | colleague_of Tom; Mum family_of(mother); carol family_of(aunt); friend_of Priya |
| Class counts / edge counts | Person 11, Organization 4, Place 4, HealthItem 1, Thing 14 · FAMILY_OF 12, FRIEND_OF 2, COLLEAGUE_OF 1 |
| Organization –[FRIEND_OF]→ Person | refused by `Ontology.guard` (domain Person, range Person) |
| Stored edges outside domain × range | **0** (audit) |

Timings are single runs of one query on a warm process; treat them as indicative, not a benchmark suite.

## Relate's engine on the phone (C ABI test, 100k nodes / 500k relationships)

| | Result |
|---|---|
| Load 100k nodes / 500k relationships (10 × 50k batches) | 1.1 s / 13.3 s |
| Checkpoint / reopen from disk | 1.2 s / 2.0 s |
| Count 500k relationships / 2-hop / 4-hop / shortest path (7 hops) | 1.1 ms / 1.0 ms / 6.9 ms / 1.7 ms |
| Peak memory / store on disk | 293 MB / 10 MB |

## Export → laptop

`You → Export my brain` (with note text) produced `brain2-2026-11-23.rl`, 252 KB: a `Brain2` export stamp, 34
entities, 93 facts, 40 notes with text. On a Mac:

- `relate -d brain2-2026-11-23.rl` answers the same path query (Tom → You → Priya → Daniel → Rosa) and lists
  decisions with the writer's own words.
- `relate serve --mcp stdio --read-only -d brain2-2026-11-23.rl` exposes only `read_cypher` and `get_schema`;
  "why did I turn down Leeds?" returns the exact quote, and a `DETACH DELETE` is refused.
