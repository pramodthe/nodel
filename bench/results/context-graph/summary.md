# Context graph on LadybugDB — first results (2026-11-22)

Reference device: realme GT 7 Pro (SM8750), Gemini Nano 4 Fast, everything on-device. Graph engine: LadybugDB v0.22.3 (embedded Cypher, built for Android arm64 — `scripts/build-ladybug-android.sh`).

## Engine on the phone

| Check | Result |
|---|---|
| Open database | 66 ms |
| Backfill 46 notes from Room | 2.1 s |
| Graph size (Maya memory) | 48 entities, 102 facts, 46 notes, 115 INVOLVES, 15 RELATED |
| Two-hop facts from Daniel (Cypher) | 21 facts, 64 ms |
| Shortest path Tom → Rosa | **Tom → You → Priya → Daniel → Rosa**, 59 ms |

## B10.1 — relationship extraction vs `testdata/maya/relations_expected.jsonl` (23 gold relationships)

| Stage | Predicted | Precision | Recall |
|---|---|---|---|
| Gemini Nano only (extract.v4) | 62 | 6.5% | 17.4% |
| + evidence check (wording + endpoint types must support the predicate) | 17 | 64.7% | 47.8% |
| + deterministic rules (Mum/Dad, "X's sister is called Y", "my friend X", "X, my manager", Aunt/Uncle) | 14 | 85.7% | 52.2% |
| + first-person requirement for edges to "You", stricter works_at, qualifier normalisation, case-insensitive Aunt | **15** | **93.3%** ✅ | **60.9%** ❌ (target 70%) |

**Finding:** a small on-device model proposes relationships freely ("me partner_of Mum", "Halcyon friend_of me"); the reliable architecture is *model proposes, code verifies* — the same principle as the agent. All improvements were applied to existing memories without re-running the model (`RelationMaintenance`).

**Still missed (recall):** `lives_in` (Carol in Hove — "her house"), `client_of` (Halcyon contract), `works_at` (Gemma, "my contact there" + company in a previous sentence), `owns` (Priya's book), `part_of` / `located_in`, `ex_partner_of` (Priya's breakup with Sam — needs "her" coreference). These need cross-sentence reasoning; candidates for the cloud-assisted path (redacted) or more rules.
