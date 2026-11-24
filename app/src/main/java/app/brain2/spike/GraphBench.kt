package app.brain2.spike

import android.content.Context
import android.util.Log
import app.brain2.AppGraph
import app.brain2.extract.EntityResolver
import app.brain2.trace.Experiment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * B10.1 — relationship extraction precision / recall against testdata/maya/relations_expected.jsonl.
 * A predicted edge matches a golden one when note, predicate, both endpoints (normalised; "me" = the user) and,
 * for family_of, the qualifier agree. Direction matters except for symmetric predicates.
 * With Opik running it is also an experiment on `b10-relations`: one case per golden note (its text, golden and
 * extracted edges, extras and misses), scored `edge_precision`, `edge_recall` and `exact`, plus the run's micro
 * `precision` / `recall` as experiment scores.
 */
class GraphBench(private val context: Context, private val log: (String) -> Unit) {
    @Serializable data class Gold(val note: String, val subject: String, val predicate: String, val qualifier: String? = null,
                                  val `object`: String, val quote: String = "")

    private val symmetric = app.brain2.graph.Ontology.SYMMETRIC
    private val familyRoleGroups = listOf(setOf("mother", "mum", "mom"), setOf("father", "dad"))

    suspend fun b10relations(): Pair<Double, Double> {
        val g = AppGraph.get(context)
        val gold = context.assets.open("spike/relations_expected.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { Json { ignoreUnknownKeys = true }.decodeFromString(Gold.serializer(), it) }
        val spikeNotes = SpikeNotes.load(context)
        val noteIds = spikeNotes.mapNotNull { n -> g.db.notes().idWithText(n.text.trim())?.let { n.id to it } }.toMap()
        val back = noteIds.entries.associate { it.value to it.key }

        fun norm(s: String) = EntityResolver.normalize(s).removePrefix("dr ").removePrefix("aunt ").removePrefix("uncle ")
            .let { if (it in setOf("me", "you", "i")) "me" else it }
        fun qual(q: String?) = app.brain2.extract.RelationRules.normalizeQualifier(q)?.let { r -> familyRoleGroups.firstOrNull { r in it }?.first() ?: r }

        data class Key(val note: String, val s: String, val p: String, val o: String, val q: String?)
        fun key(note: String, s: String, p: String, o: String, q: String?): Key {
            val (a, b) = if (p in symmetric && norm(s) > norm(o)) norm(o) to norm(s) else norm(s) to norm(o)
            return Key(note, a, p, b, if (p == "family_of") qual(q) else null)
        }

        // Gold names are as written in the note ("Pri", "Aunt Carol"); map them through the alias table to canonical names.
        val aliasRows = g.db.retrieval().aliases()
        fun canonical(n: String): String {
            if (norm(n) == "me") return "me"
            val nn = EntityResolver.normalize(n)
            return aliasRows.firstOrNull { it.normalizedAlias == nn || EntityResolver.normalize(it.canonicalName) == nn }?.canonicalName ?: n
        }
        val goldKeys = gold.filter { it.note in noteIds }
            .map { key(it.note, canonical(it.subject), it.predicate, canonical(it.`object`), it.qualifier) }.toSet()
        val names = HashMap<Long, String>()
        suspend fun name(id: Long) = names.getOrPut(id) {
            g.db.memory().entity(id)?.let { if (it.attributesJson.contains("\"self\":true")) "me" else it.canonicalName } ?: "?"
        }
        val predicted = g.db.graph().allRelations().mapNotNull { r ->
            val note = back[r.noteId] ?: return@mapNotNull null
            key(note, name(r.subjectId), r.predicate, name(r.objectId), r.qualifier)
        }.toSet()

        val tp = predicted.intersect(goldKeys).size
        val precision = if (predicted.isEmpty()) 0.0 else 100.0 * tp / predicted.size
        val recall = if (goldKeys.isEmpty()) 0.0 else 100.0 * tp / goldKeys.size
        log("B10.1 relations: predicted ${predicted.size}, gold ${goldKeys.size}, correct $tp → precision ${"%.1f".format(precision)}%, recall ${"%.1f".format(recall)}%")
        (predicted - goldKeys).take(12).forEach { log("  extra: ${it.note} ${it.s} -${it.p}${it.q?.let { q -> "($q)" } ?: ""}-> ${it.o}") }
        (goldKeys - predicted).take(12).forEach { log("  missed: ${it.note} ${it.s} -${it.p}${it.q?.let { q -> "($q)" } ?: ""}-> ${it.o}") }
        Log.i("Brain2Bench", "b10.1 precision=$precision recall=$recall tp=$tp predicted=${predicted.size} gold=${goldKeys.size}")

        // Per note, as an Opik experiment (no model calls: this reads what extraction already stored).
        fun fmt(k: Key) = "${k.s} -${k.p}${k.q?.let { q -> "($q)" } ?: ""}-> ${k.o}"
        val present = spikeNotes.filter { it.id in noteIds }
        val exp = Experiment.start("b10-relations", "relation extraction", mapOf("bench" to "B10.1",
            "extract_prompt" to app.brain2.ai.Prompts.EXTRACT_VERSION, "ontology" to app.brain2.graph.Ontology.VERSION,
            "llm" to g.ai.onDeviceModelName(), "device" to android.os.Build.MODEL, "app_version" to app.brain2.BuildConfig.VERSION_NAME),
            present.map { n -> n.id to mapOf("note" to n.id, "date" to n.date, "text" to n.text,
                "gold" to goldKeys.filter { it.note == n.id }.map(::fmt)) })
        for (n in present) exp.case(n.id, mapOf("note" to n.id, "date" to n.date, "text" to n.text)) { s ->
            val gk = goldKeys.filter { it.note == n.id }.toSet(); val pk = predicted.filter { it.note == n.id }.toSet()
            val hit = pk.intersect(gk).size
            s.output("gold" to gk.map(::fmt), "extracted" to pk.map(::fmt), "extra" to (pk - gk).map(::fmt), "missed" to (gk - pk).map(::fmt))
            if (pk.isNotEmpty()) s.score("edge_precision", hit.toDouble() / pk.size, (pk - gk).takeIf { it.isNotEmpty() }?.joinToString { "extra " + fmt(it) })
            if (gk.isNotEmpty()) s.score("edge_recall", hit.toDouble() / gk.size, (gk - pk).takeIf { it.isNotEmpty() }?.joinToString { "missed " + fmt(it) })
            s.score("exact", if (pk == gk) 1.0 else 0.0)
        }
        exp.summary(mapOf("precision" to precision / 100, "recall" to recall / 100))
        return precision to recall
    }

    /**
     * B10.2 — live relationship extraction: runs the extractor (Qwen + validator + rules) on golden notes **without
     * writing anything**, and scores its relationships against the golden ones. Unlike [b10relations] (what is stored),
     * this measures the current prompt and rules, so a change can be tried on a few notes before re-extracting the brain.
     * [only]: golden note ids (default: every note with a golden relationship), or `held` for the held-out notes
     * (testdata/maya/heldout: written before any prompt tuning, never used to tune it). ~25–45 s of NPU per note.
     * With Opik: experiment on `b10-live`, each note's trace holds Qwen's raw JSON, the validated relationships and
     * everything the validator dropped (with why).
     */
    suspend fun b10live(only: List<String> = emptyList()) {
        val g = AppGraph.get(context)
        val held = only == listOf("held")
        val lenient = Json { ignoreUnknownKeys = true }
        fun lines(name: String) = context.assets.open("spike/$name").bufferedReader().readLines().filter { it.isNotBlank() }
        val gold = lines(if (held) "heldout_relations.jsonl" else "relations_expected.jsonl").map { lenient.decodeFromString(Gold.serializer(), it) }
        val notes = if (held) lines("heldout_notes.jsonl").map { lenient.decodeFromString(SpikeNote.serializer(), it) }
            else SpikeNotes.load(context).filter { n -> if (only.isNotEmpty()) n.id in only else gold.any { it.note == n.id } }
        fun norm(s: String) = EntityResolver.normalize(s).removePrefix("dr ").removePrefix("aunt ").removePrefix("uncle ")
            .let { if (it in setOf("me", "you", "i")) "me" else it }
        fun qual(q: String?) = app.brain2.extract.RelationRules.normalizeQualifier(q)?.let { r -> familyRoleGroups.firstOrNull { r in it }?.first() ?: r }
        fun key(s: String, p: String, o: String, q: String?): String {
            val (a, b) = if (p in symmetric && norm(s) > norm(o)) norm(o) to norm(s) else norm(s) to norm(o)
            return "$a -$p${if (p == "family_of") qual(q)?.let { "($it)" } ?: "" else ""}-> $b"
        }
        log("B10.2 live extraction over ${notes.size} notes (${g.ai.onDeviceModelName()}, ${app.brain2.ai.Prompts.EXTRACT_VERSION}, ${app.brain2.extract.RelationRules.VERSION})")
        val exp = Experiment.start(if (held) "b10-live-heldout" else "b10-live", if (held) "held-out extraction" else "live extraction", mapOf("bench" to "B10.2", "extract_prompt" to app.brain2.ai.Prompts.EXTRACT_VERSION,
            "relation_rules" to app.brain2.extract.RelationRules.VERSION, "grammar" to app.brain2.ai.Schema.GRAMMAR_VERSION,
            "prompt_sha" to java.security.MessageDigest.getInstance("SHA-256").digest(app.brain2.ai.Prompts.extract("D", "T").toByteArray())
                .take(4).joinToString("") { "%02x".format(it) }, "ontology" to app.brain2.graph.Ontology.VERSION, "llm" to g.ai.onDeviceModelName(),
            "notes" to notes.map { it.id }, "device" to android.os.Build.MODEL, "app_version" to app.brain2.BuildConfig.VERSION_NAME),
            notes.map { n -> n.id to mapOf("note" to n.id, "date" to n.date, "text" to n.text,
                "gold" to gold.filter { it.note == n.id }.map { key(it.subject, it.predicate, it.`object`, it.qualifier) }.distinct()) })
        var tp = 0; var predicted = 0; var golden = 0
        val extractor = app.brain2.extract.Extractor(g.ai)
        for (n in notes) exp.case(n.id, mapOf("note" to n.id, "date" to n.date, "text" to n.text)) { s ->
            val gk = gold.filter { it.note == n.id }.map { key(it.subject, it.predicate, it.`object`, it.qualifier) }.toSet()
            val out = runCatching { extractor.run(n.date, n.text) }.getOrElse { e -> log("  ${n.id} FAILED ${e.message}"); s.meta("failed" to e.toString()); null }
                ?: return@case
            val pk = out.result.relations.map { key(it.subject, it.predicate, it.obj, it.qualifier) }.toSet()
            val hit = pk.intersect(gk).size
            tp += hit; predicted += pk.size; golden += gk.size
            val relDrops = out.result.dropped.filter { it.startsWith("relation") }
            s.output("gold" to gk, "extracted" to pk, "extra" to (pk - gk), "missed" to (gk - pk), "relations_dropped" to relDrops,
                "entities" to out.result.entities.map { "${it.name} (${it.type})" })
            if (pk.isNotEmpty()) s.score("edge_precision", hit.toDouble() / pk.size, (pk - gk).takeIf { it.isNotEmpty() }?.joinToString { "extra $it" })
            if (gk.isNotEmpty()) s.score("edge_recall", hit.toDouble() / gk.size, (gk - pk).takeIf { it.isNotEmpty() }?.joinToString { "missed $it" })
            s.score("exact", if (pk == gk) 1.0 else 0.0)
            log("  ${n.id} ${out.latencyMs} ms · gold ${gk.size} · extracted ${pk.size} · correct $hit" +
                (gk - pk).joinToString("") { "\n     missed $it" } + (pk - gk).joinToString("") { "\n     extra  $it" } +
                relDrops.joinToString("") { "\n     dropped $it" })
        }
        val p = if (predicted == 0) 0.0 else tp.toDouble() / predicted; val r = if (golden == 0) 0.0 else tp.toDouble() / golden
        exp.summary(mapOf("precision" to p, "recall" to r))
        log("B10.2 live: precision ${"%.1f".format(100 * p)}% ($tp/$predicted) · recall ${"%.1f".format(100 * r)}% ($tp/$golden)")
        Log.i("Brain2Bench", "b10.2 precision=$p recall=$r tp=$tp predicted=$predicted gold=$golden")
    }
}
