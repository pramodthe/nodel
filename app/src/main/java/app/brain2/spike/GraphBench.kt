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
}
