package app.brain2.extract

import androidx.room.withTransaction
import app.brain2.ai.AiClient
import app.brain2.ai.Extraction
import app.brain2.ai.Prompts
import app.brain2.ai.Source
import app.brain2.data.Evidence
import app.brain2.data.Fact
import app.brain2.data.FactEntity
import app.brain2.data.GraphEntity
import app.brain2.data.EntityAlias
import app.brain2.data.Brain2Database
import app.brain2.data.MergeDecision

/** Paragraph chunking within the on-device token budget (design.md §6.3: chunk ≤ 2,500 tokens ≈ chars/4). */
object Chunker {
    data class Piece(val idx: Int, val text: String, val start: Int, val end: Int)

    fun chunk(text: String, maxChars: Int = 6_000): List<Piece> {
        // Paragraph ranges, split on blank lines.
        val paras = mutableListOf<IntRange>(); var from = 0
        Regex("\\n\\s*\\n").findAll(text).forEach { m -> if (m.range.first > from) paras += from until m.range.first; from = m.range.last + 1 }
        if (from < text.length) paras += from until text.length
        paras.removeAll { text.substring(it.first, it.last + 1).isBlank() }
        if (paras.isEmpty()) return emptyList()
        val out = mutableListOf<Piece>()
        var s = paras.first().first; var e = paras.first().last + 1
        for (r in paras.drop(1)) {
            if (r.last + 1 - s > maxChars) { out += Piece(out.size, text.substring(s, e), s, e); s = r.first }
            e = r.last + 1
        }
        out += Piece(out.size, text.substring(s, e), s, e)
        // A single giant paragraph is hard-split on sentence-ish boundaries.
        return out.flatMap { p -> if (p.text.length <= maxChars) listOf(p) else hardSplit(p, maxChars) }
            .mapIndexed { i, p -> p.copy(idx = i) }
    }

    private fun hardSplit(p: Piece, maxChars: Int): List<Piece> {
        val out = mutableListOf<Piece>(); var s = 0
        while (s < p.text.length) {
            var e = minOf(p.text.length, s + maxChars)
            if (e < p.text.length) p.text.lastIndexOf(". ", e).takeIf { it > s + maxChars / 2 }?.let { e = it + 1 }
            out += Piece(0, p.text.substring(s, e), p.start + s, p.start + e); s = e
        }
        return out
    }
}

/** Runs on-device extraction over a note and returns validated, grounded results (R4, R5). */
class Extractor(private val ai: AiClient) {
    data class Output(val result: Validator.Result, val source: Source, val producer: String, val latencyMs: Long)

    suspend fun run(noteDate: String, text: String): Output =
        app.brain2.trace.Tracing.span("extract_note", input = mapOf("note_date" to noteDate, "text" to text)) { s ->
            runImpl(noteDate, text).also { o ->
                val r = o.result
                s.output("entities" to r.entities.map { "${it.name} (${it.type})" },
                    "relations" to r.relations.map { "${it.subject} -${it.predicate}${it.qualifier?.let { q -> "($q)" } ?: ""}-> ${it.obj} « ${it.quote} »" },
                    "facts" to r.facts.size, "dropped" to r.dropped)
            }
        }

    private suspend fun runImpl(noteDate: String, text: String): Output {
        val pieces = Chunker.chunk(text)
        var latency = 0L
        var source = Source.ON_DEVICE
        val merged = pieces.map { p ->
            val r = ai.extract(noteDate, p.text)
            latency += r.latencyMs
            if (r.source == Source.IN_CLOUD) source = Source.IN_CLOUD
            r.value
        }.let { parts -> Extraction(parts.flatMap { it.entities }, parts.flatMap { it.facts }, parts.flatMap { it.relations }) }
        return Output(Validator.validate(text, noteDate, merged), source, ai.onDeviceModelName(), latency)
    }
}

/**
 * Transactional per-note write (task 9.4): previous model facts for the note are replaced, entities are
 * resolved against the alias table, evidence is stored, and the cleanup pass removes orphans (§4.2).
 */
class ExtractionWriter(private val db: Brain2Database) {
    data class Summary(val facts: Int, val review: Int, val newEntities: Int, val linkedEntities: Int)

    suspend fun write(noteId: Long, noteDate: String, out: Extractor.Output, noteText: String = "", afterWrite: suspend () -> Unit = {}): Summary =
        db.withTransaction {
            val g = db.graph()
            g.deleteModelFactsForNote(noteId)

            val different = g.mergeDecisions().filter { it.decision == MergeDecision.Decision.DIFFERENT }
                .map { it.aliasA to it.aliasB }.toSet()
            val resolver = EntityResolver(
                g.allAliases().map { a -> EntityResolver.Alias(a.entityId, g.entity(a.entityId)?.type ?: "thing", a.normalizedAlias) },
                different,
            )
            val now = System.currentTimeMillis()
            var created = 0; var linked = 0
            val ids = HashMap<String, Pair<Long, Boolean>>()   // Validator.norm(name) → (entityId, fuzzy)

            suspend fun resolve(name: String, type: String, relationship: String?): Pair<Long, Boolean> {
                ids[Validator.norm(name)]?.let { return it }
                val r = when (val res = resolver.resolve(name, type)) {
                    is EntityResolver.Resolution.Existing -> {
                        g.entity(res.entityId)?.let { e -> if (noteDate > e.lastSeen) g.updateEntity(e.copy(lastSeen = noteDate)) }
                        linked++; res.entityId to false
                    }
                    is EntityResolver.Resolution.Fuzzy -> { linked++; res.entityId to true }
                    is EntityResolver.Resolution.New -> {
                        val attrs = (res.relationship ?: relationship)?.let { """{"relationship":${quoteJson(it)}}""" } ?: "{}"
                        val id = g.insertEntity(GraphEntity(type = res.type, canonicalName = asWritten(res.canonical, noteText), attributesJson = attrs,
                            firstSeen = noteDate, lastSeen = noteDate))
                        g.insertAlias(EntityAlias(entityId = id, alias = name.trim(), normalizedAlias = res.normalized))
                        resolver.add(EntityResolver.Alias(id, res.type, res.normalized))
                        created++; id to false
                    }
                }
                ids[Validator.norm(name)] = r
                return r
            }

            val v = out.result
            v.entities.forEach { resolve(it.name, it.type, it.relationship) }
            var review = 0
            for (f in v.facts) {
                val links = f.entities.map { name ->
                    val type = v.entities.firstOrNull { Validator.norm(it.name) == Validator.norm(name) }?.type ?: "thing"
                    resolve(name, type, null)
                }
                val needsReview = f.needsReview || links.any { it.second }
                if (needsReview) review++
                val factId = g.insertFact(Fact(
                    type = f.type, summary = f.summary, factDate = f.date ?: noteDate, due = f.due, reason = f.reason,
                    confidence = f.confidence, state = if (needsReview) Fact.State.REVIEW else Fact.State.ACCEPTED,
                    source = Fact.Source.MODEL, producer = out.producer, promptVersion = Prompts.EXTRACT_VERSION,
                    inferenceSource = out.source.name, createdAt = now,
                ))
                links.distinctBy { it.first }.forEach { (eid, _) -> g.insertFactEntity(FactEntity(factId, eid)) }
                g.insertEvidence(Evidence(factId = factId, noteId = noteId, start = f.span.start, end = f.span.end,
                    quote = f.quote, match = if (f.span.exact) Evidence.Match.EXACT else Evidence.Match.TOLERANT))
            }
            // Typed relationships (R25.1–25.2). "me" is the user's own protected entity ("You").
            g.deleteModelRelationsForNote(noteId)
            var selfId: Long? = null
            suspend fun self(): Long = selfId ?: (g.selfEntity()?.id ?: g.insertEntity(GraphEntity(type = "person", canonicalName = "You",
                attributesJson = """{"self":true}""", firstSeen = noteDate, lastSeen = noteDate, userConfirmed = true))
                .also { g.insertAlias(EntityAlias(entityId = it, alias = "me", normalizedAlias = "me")) }).also { selfId = it }
            // Relationships the user removed are never re-added by the pipeline (R25.7).
            val rejected = g.rejectedRelations().map { Triple(it.subjectId, it.predicate, it.objectId) }.toSet()
            for (r in v.relations) {
                fun typeOf(n: String, asSubject: Boolean) = v.entities.firstOrNull { Validator.norm(it.name) == Validator.norm(n) }?.type
                    ?: app.brain2.graph.Ontology.inferClass(r.predicate, asSubject).code
                val sid = if (r.subject == Validator.ME) self() else resolve(r.subject, typeOf(r.subject, true), null).first
                val oid = if (r.obj == Validator.ME) self() else resolve(r.obj, typeOf(r.obj, false), null).first
                if (sid == oid || Triple(sid, r.predicate, oid) in rejected) continue
                g.insertRelation(app.brain2.data.Relation(subjectId = sid, predicate = r.predicate, qualifier = r.qualifier, objectId = oid,
                    noteId = noteId, quote = r.quote, start = r.span.start, end = r.span.end, validFrom = noteDate,
                    confidence = if (r.span.exact) "high" else "medium", createdAt = now))
            }
            g.deleteOrphanModelFacts(); g.deleteOrphanEntities(); g.deleteOrphanEmbeddings()
            afterWrite()
            Summary(v.facts.size, review, created, linked)
        }

    /** Use the note's own spelling/case for a new name (the model sometimes lowercases: "gemma" → "Gemma"). */
    private fun asWritten(name: String, noteText: String): String {
        if (noteText.isEmpty()) return name
        val i = noteText.indexOf(name, ignoreCase = true)
        return if (i >= 0) noteText.substring(i, i + name.length) else name
    }

    private fun quoteJson(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
