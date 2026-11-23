package app.brain2.spike

import android.content.Context
import android.util.Log
import app.brain2.AppGraph
import app.brain2.extract.EntityResolver
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * B10.1 — relationship extraction precision / recall against testdata/maya/relations_expected.jsonl.
 * A predicted edge matches a golden one when note, predicate, both endpoints (normalised; "me" = the user) and,
 * for family_of, the qualifier agree. Direction matters except for symmetric predicates.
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
        val noteIds = SpikeNotes.load(context).mapNotNull { n -> g.db.notes().idWithText(n.text.trim())?.let { n.id to it } }.toMap()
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
        return precision to recall
    }
}
