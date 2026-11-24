package app.brain2.graph

import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import android.util.Log
import app.brain2.data.FactDepth
import app.brain2.data.Brain2Database
import app.brain2.data.Note
import java.time.LocalDate

/** One step of a path between two entities: an entity, or the fact that connects two entities. */
data class PathStep(val kind: String, val label: String, val via: String?)

data class Relation(val otherId: Long, val other: String, val predicate: String, val qualifier: String?, val outgoing: Boolean,
                    val validFrom: LocalDate?, val validTo: LocalDate?, val quote: String?, val noteId: Long? = null)

/**
 * The context graph (requirements R25/R26, design.md §4.4). Callers depend on this interface; the implementation
 * runs Cypher on the embedded Relate by Neo4j graph database.
 */
interface ContextGraph {
    /** Mirrors one note's accepted model facts, their entities and the note into the graph (idempotent). */
    suspend fun syncNote(noteId: Long)
    /** Rebuilds the graph from Room when its schema/prompt version is stale. Returns notes synced. */
    suspend fun backfillIfNeeded(): Int
    /** Facts reachable from seed entities: depth 0 = involve a seed; depth 1 = via a shared fact or a typed relationship. */
    suspend fun twoHopFacts(seeds: List<Long>): List<FactDepth>
    suspend fun relations(entityId: Long): List<Relation>
    /** Shortest connection between two entities over relationships and shared facts (≤ 6 hops). */
    suspend fun pathBetween(a: Long, b: Long): List<PathStep>
    suspend fun stats(): Map<String, Long>
    suspend fun clear()
}

class RelateContextGraph(private val g: GraphDb, private val db: Brain2Database, private val version: String) : ContextGraph {

    override suspend fun syncNote(noteId: Long) =
        Tracing.span("graph.sync_note", SpanType.TOOL, mapOf("note" to noteId), onlyInTrace = true) { syncImpl(noteId) }

    private suspend fun syncImpl(noteId: Long) {
        val note = db.notes().get(noteId)
        val facts = if (note == null || note.trashedAt != null) emptyList()
            else db.graph().factsForNoteOnce(noteId).filter { it.state == "accepted" || it.state == "review" }
        val links = if (facts.isEmpty()) emptyList() else db.retrieval().entitiesForFacts(facts.map { it.id })
        val relations = if (note == null || note.trashedAt != null) emptyList() else db.graph().relationsForNote(noteId).filter { it.state == "accepted" }
        val entities = (links.map { it.entityId } + relations.flatMap { listOf(it.subjectId, it.objectId) })
            .distinct().mapNotNull { db.memory().entity(it) }
        val aliases = entities.associate { it.id to db.memory().aliases(it.id).joinToString("|") }

        g.batch {
            // Replace this note's model facts (user-sourced facts are never touched by the pipeline, R16.2).
            exec("MATCH (f:Fact) WHERE f.note_id = \$nid AND f.source = 'model' DETACH DELETE f", mapOf("nid" to noteId))
            exec("MATCH ()-[r:${Ontology.REL_TYPES}]->() WHERE r.note_id = \$nid AND r.source <> 'user' DELETE r", mapOf("nid" to noteId))
            if (note == null || note.trashedAt != null) {
                exec("MATCH (n:Note {id: \$nid}) DETACH DELETE n", mapOf("nid" to noteId)); return@batch
            }
            exec("MERGE (n:Note {id: \$id}) SET n.date = \$date, n.kind = \$kind",
                mapOf("id" to note.id, "date" to date(note.noteDate), "kind" to note.kind))
            // Each entity carries its ontology class label plus `Entity` (an entity whose type changed is re-created).
            entities.forEach { e ->
                val cls = classOf(e.type)
                Ontology.Cls.entries.filter { it != cls }.forEach { other ->
                    exec("MATCH (x:${other.table} {id: \$id}) DETACH DELETE x", mapOf("id" to e.id))
                }
                exec("MERGE (e:${Ontology.ENTITY_LABEL}:${cls.table} {id: \$id}) SET e.name = \$name, e.aliases = \$aliases, " +
                    "e.relationship = \$rel, e.first_seen = \$fs, e.last_seen = \$ls, e.self = \$self",
                    mapOf("id" to e.id, "name" to e.canonicalName, "aliases" to aliases[e.id].orEmpty(),
                        "rel" to (relationshipOf(e.attributesJson) ?: ""), "fs" to date(e.firstSeen), "ls" to date(e.lastSeen),
                        "self" to e.attributesJson.contains("\"self\":true")))
            }
            val clsById = entities.associate { it.id to classOf(it.type) }
            facts.forEach { f ->
                exec("MERGE (f:Fact {id: \$id}) SET f.type = \$type, f.summary = \$summary, f.note_id = \$nid, " +
                    "f.valid_from = \$vf, f.state = \$state, f.confidence = \$conf, f.source = \$src, f.inference_source = \$inf, " +
                    "f.due = \$due, f.reason = \$reason",
                    mapOf("id" to f.id, "type" to f.type, "summary" to f.summary, "nid" to noteId, "vf" to date(f.factDate ?: note.noteDate),
                        "state" to f.state, "conf" to f.confidence, "src" to f.source, "inf" to f.inferenceSource,
                        "due" to (f.due ?: ""), "reason" to (f.reason ?: "")))
                exec("MATCH (f:Fact {id: \$fid}), (n:Note {id: \$nid}) MERGE (f)-[:IN_NOTE]->(n)", mapOf("fid" to f.id, "nid" to noteId))
            }
            links.forEach { l ->
                val cls = clsById[l.entityId] ?: return@forEach
                exec("MATCH (f:Fact {id: \$fid}), (e:${cls.table} {id: \$eid}) MERGE (f)-[:INVOLVES {role: \$role}]->(e)",
                    mapOf("fid" to l.factId, "eid" to l.entityId, "role" to Ontology.roleOf(cls)))
            }
            // Typed edges: Ontology.guard checks domain × range before anything is written, so an edge the ontology
            // does not allow is logged and skipped, never silently stored.
            relations.forEach { r ->
                val rel = Ontology.rel(r.predicate) ?: run { GraphDb.warn("unknown predicate ${r.predicate} (relation ${r.id})"); return@forEach }
                val a = clsById[r.subjectId] ?: return@forEach; val b = clsById[r.objectId] ?: return@forEach
                Ontology.guard(rel.id, a, b)?.let { why -> GraphDb.warn("ontology rejected relation ${r.id}: $why"); return@forEach }
                // Only non-null properties are written (null parameters cannot be bound); absent valid_to = still true.
                val props = mapOf("qualifier" to r.qualifier, "valid_from" to date(r.validFrom), "valid_to" to date(r.validTo),
                    "quote" to r.quote, "note_id" to noteId, "confidence" to r.confidence, "source" to r.source).filterValues { it != null }
                runCatching {
                    exec("MATCH (a:${a.table} {id: \$s}), (b:${b.table} {id: \$o}) CREATE (a)-[:${rel.table} {" +
                        props.keys.joinToString(", ") { "$it: \$$it" } + "}]->(b)",
                        props + mapOf("s" to r.subjectId, "o" to r.objectId))
                }.onFailure { GraphDb.warn("could not write ${a.table}-[${rel.table}]->${b.table} (relation ${r.id}): ${it.message?.take(160)}") }
            }
            // Supersession (R25.3): LINK edges touching this note's facts; the replaced fact gets valid_to = the newer fact's date.
            val factDate = HashMap<Long, String>()
            if (facts.isNotEmpty()) db.graph().linksTouching(facts.map { it.id }).forEach { l ->
                val newer = factDate.getOrPut(l.fromFactId) {
                    db.retrieval().facts(listOf(l.fromFactId)).firstOrNull()?.let { (it.factDate ?: it.noteDate).take(10) } ?: ""
                }
                exec("MATCH (a:Fact {id: \$a}), (b:Fact {id: \$b}) MERGE (a)-[r:LINK {kind: \$k}]->(b) SET r.source = 'rule'",
                    mapOf("a" to l.fromFactId, "b" to l.toFactId, "k" to l.relation))
                if (l.relation == "supersedes" && newer.isNotEmpty())
                    exec("MATCH (b:Fact {id: \$b}) SET b.valid_to = \$vt", mapOf("b" to l.toFactId, "vt" to date(newer)))
            }
            // Quotes are stored on facts for the context packet (read from Evidence).
            db.graph().factsForNoteOnce(noteId).forEach { f ->
                db.retrieval().facts(listOf(f.id)).firstOrNull()?.let { src ->
                    exec("MATCH (f:Fact {id: \$id}) SET f.quote = \$q", mapOf("id" to f.id, "q" to src.quote))
                }
            }
        }
    }

    override suspend fun backfillIfNeeded(): Int {
        val current = g.rows("MATCH (m:Meta {key: 'synced_version'}) RETURN m.value").firstOrNull()?.firstOrNull() as? String
        if (current == version) return 0
        g.deleteAll()   // schema may have changed: rebuild from Room (the record) — lossless, ~2 s
        val notes = db.retrieval().liveNotes()
        val t0 = System.currentTimeMillis()
        notes.forEach { syncNote(it.id) }
        g.exec("MERGE (m:Meta {key: 'synced_version'}) SET m.value = \$v", mapOf("v" to version))
        Log.i(GraphDb.TAG, "backfilled ${notes.size} notes into the context graph in ${System.currentTimeMillis() - t0} ms")
        return notes.size
    }

    override suspend fun twoHopFacts(seeds: List<Long>): List<FactDepth> =
        Tracing.span("graph.two_hop", SpanType.TOOL, mapOf("seeds" to seeds), onlyInTrace = true) { s ->
            twoHopImpl(seeds).also { r -> s.output("facts" to r.size, "by_depth" to r.groupingBy { it.depth }.eachCount().mapKeys { "hop_${it.key}" }) }
        }

    private suspend fun twoHopImpl(seeds: List<Long>): List<FactDepth> {
        if (seeds.isEmpty()) return emptyList()
        val rows = g.rows(
            """
            MATCH (s:$E)<-[:INVOLVES]-(f:Fact) WHERE s.id IN ${'$'}ids AND f.state = 'accepted' RETURN f.id AS id, 0 AS depth
            UNION ALL
            MATCH (s:$E)<-[:INVOLVES]-(f1:Fact)-[:INVOLVES]->(e)<-[:INVOLVES]-(f2:Fact)
            WHERE s.id IN ${'$'}ids AND f1.state = 'accepted' AND f2.state = 'accepted' RETURN f2.id AS id, 1 AS depth
            UNION ALL
            MATCH (s:$E)-[:$R]-(e)<-[:INVOLVES]-(f:Fact) WHERE s.id IN ${'$'}ids AND f.state = 'accepted'
            RETURN f.id AS id, 1 AS depth
            """.trimIndent(), mapOf("ids" to seeds))
        return rows.mapNotNull { r -> (r[0] as? Number)?.toLong()?.let { it to (r[1] as Number).toInt() } }
            .groupBy({ it.first }, { it.second }).map { (id, d) -> FactDepth(id, d.min()) }
    }

    override suspend fun relations(entityId: Long): List<Relation> =
        Tracing.span("graph.relations", SpanType.TOOL, mapOf("entity" to entityId), onlyInTrace = true) { s ->
            relationsImpl(entityId).also { r -> s.output("relations" to r.map { "${if (it.outgoing) "→" else "←"} ${it.predicate}${it.qualifier?.let { q -> "($q)" } ?: ""} ${it.other}" }) }
        }

    private suspend fun relationsImpl(entityId: Long): List<Relation> =
        g.rows(
            "MATCH (a:$E)-[r:$R]->(b) WHERE a.id = \$id RETURN $REL_COLS, true AS outgoing, $REL_TAIL " +
                "UNION ALL MATCH (a:$E)<-[r:$R]-(b) WHERE a.id = \$id RETURN $REL_COLS, false AS outgoing, $REL_TAIL",
            mapOf("id" to entityId),
        ).map { r ->
            Relation((r[0] as Number).toLong(), r[1] as String, (r[2] as String).lowercase(), (r[3] as? String)?.ifBlank { null }, r[4] as Boolean,
                r[5] as? LocalDate, r[6] as? LocalDate, r[7] as? String, (r[8] as? Number)?.toLong())
        }.sortedBy { it.validFrom }   // one edge per supporting note (provenance); show each relationship once, earliest first
            .distinctBy { listOf(it.otherId, it.predicate, it.qualifier, it.outgoing) }

    override suspend fun pathBetween(a: Long, b: Long): List<PathStep> =
        Tracing.span("graph.path", SpanType.TOOL, mapOf("from" to a, "to" to b), onlyInTrace = true) { s ->
            pathImpl(a, b).also { p -> s.output("hops" to (p.count { it.kind == "entity" } - 1).coerceAtLeast(0), "path" to p.map { "${it.kind}: ${it.label}" + (it.via?.let { v -> " via $v" } ?: "") }) }
        }

    private suspend fun pathImpl(a: Long, b: Long): List<PathStep> {
        val q = "MATCH (x:$E {id: \$a}), (y:$E {id: \$b}) MATCH p = shortestPath((x)-[:$R|INVOLVES*1..10]-(y)) " +
            "RETURN [n IN nodes(p) | n.name], [n IN nodes(p) | n.summary], [r IN relationships(p) | type(r)] LIMIT 1"
        val rows = g.rows(q, mapOf("a" to a, "b" to b))
        val r = rows.firstOrNull() ?: return emptyList()
        val names = r[0] as? List<*> ?: return emptyList()
        val summaries = r[1] as? List<*> ?: emptyList<Any?>()
        val preds = r[2] as? List<*> ?: emptyList<Any?>()
        return names.indices.map { i ->
            val name = names[i] as? String
            val via = (preds.getOrNull(i - 1) as? String)?.lowercase()?.takeIf { it != "involves" }
            if (name != null) PathStep("entity", name, via) else PathStep("fact", summaries.getOrNull(i) as? String ?: "?", via)
        }
    }

    override suspend fun stats(): Map<String, Long> = mapOf(
        "entities" to count("MATCH (e:$E) RETURN count(e)"),
        "facts" to count("MATCH (f:Fact) RETURN count(f)"),
        "notes" to count("MATCH (n:Note) RETURN count(n)"),
        "involves" to count("MATCH ()-[r:INVOLVES]->() RETURN count(r)"),
        "related" to count("MATCH ()-[r:$R]->() RETURN count(r)"),
        "links" to count("MATCH ()-[r:LINK]->() RETURN count(r)"),
    )

    override suspend fun clear() { g.deleteAll() }

    private suspend fun count(q: String) = (g.rows(q).firstOrNull()?.firstOrNull() as? Number)?.toLong() ?: 0L

    companion object {
        private const val E = Ontology.ENTITY_LABEL
        /** Columns of a relationship row; UNION ALL branches must name their columns identically in Cypher. */
        private const val REL_COLS = "b.id AS other_id, b.name AS other, type(r) AS predicate, r.qualifier AS qualifier"
        private const val REL_TAIL = "r.valid_from AS valid_from, r.valid_to AS valid_to, r.quote AS quote, r.note_id AS note_id"
        private val R = Ontology.REL_TYPES
        fun classOf(type: String) = Ontology.Cls.of(type) ?: Ontology.Cls.THING
        fun date(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        fun relationshipOf(json: String) = Regex("\"relationship\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
    }
}
