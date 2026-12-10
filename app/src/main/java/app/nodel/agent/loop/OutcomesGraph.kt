package app.nodel.agent.loop

import android.content.Context
import android.util.Log
import app.nodel.core.data.NodelDatabase
import app.nodel.core.data.Outcome
import app.nodel.memory.NodelMemory
import app.nodel.memory.OntologyRules
import app.nodel.memory.SourceLinks
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/**
 * Follow-ups' part of the memory graph: one `Outcome` node per promise or deadline of the user's that check-ins follow
 * up (`assets/memory/outcomes-ontology.yaml`, enforced by Relate): what Nodel asks, what the user answered or the note
 * that showed it done, linked to the person it concerns (CONCERNS) and to its note's source (FROM_SOURCE). So "Did I
 * keep my promises?" is a Cypher query ([KeptAsk]), and outcomes show in the Cypher browser and a memory export.
 *
 * Copied from Nodel's database ([app.nodel.core.data.Outcome]), where the answers are kept: the graph's agents' parts
 * are rebuilt from scratch, and an answer kept only here would be lost. No model reads anything. Rebuilt on each [sync].
 * Limits: a person memory doesn't know keeps no CONCERNS link; a text's outcome has no note to link to.
 */
class OutcomesGraph(
    private val context: Context,
    private val memory: NodelMemory,
    private val db: NodelDatabase,
    private val llm: ChatModel,
    private val embedder: Embedder,
) {
    /** What one [sync] wrote. */
    data class Synced(val outcomes: Int, val linked: Int, val sourced: Int, val refused: Int)

    internal val lock = Mutex()
    private var last: Pair<Int, Synced>? = null

    /**
     * Rebuilds the Outcome nodes from Nodel's database.
     *
     * @return The counts written (the last sync's when nothing changed); null if the rules couldn't be set up or memory
     *     couldn't be written.
     */
    suspend fun sync(): Synced? = lock.withLock {
        try {
            if (!OntologyRules.ensure(context, memory, ONTOLOGY, "Outcome", llm, embedder)) return@withLock null
            val rows = db.outcomes().all()
            val inputs = rows.hashCode()
            last?.takeIf { it.first == inputs }?.let { return@withLock it.second }
            write(rows).also { last = inputs to it; Log.i(TAG, "Outcomes' graph: $it") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sync Outcomes' graph", e)
            null
        }
    }

    private suspend fun write(rows: List<Outcome>): Synced = memory.use { m ->
        val g = m.client.db
        g.runRaw("MATCH (o:Outcome) DETACH DELETE o", emptyMap())
        val people = g.runRaw("MATCH (e:Entity {user_id: \$u, type: 'PERSON'}) WHERE NOT (e)-[:MERGED_INTO]->() AND e.name <> 'user' " +
            "RETURN e.id AS id, e.name AS name, coalesce(e.aliases, []) AS aliases", mapOf("u" to NodelMemory.USER))
        val zone = ZoneId.systemDefault()
        var linked = 0; var refused = 0
        for (o in rows) {
            val answeredOn = (o.evidenceDate ?: o.answerAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() })
            val ok = runCatching {
                g.runRaw("CREATE (o:Outcome {key: \$key, kind: \$kind, task: \$task, sentence: \$sentence, written: date(\$written), " +
                    "ask_on: date(\$askOn), asks: \$asks}) " +
                    "SET o.due = CASE WHEN \$due IS NULL THEN null ELSE date(\$due) END, o.answer = \$answer, " +
                    "o.answered_on = CASE WHEN \$answeredOn IS NULL THEN null ELSE date(\$answeredOn) END, o.how = \$how, o.evidence = \$evidence, o.note = \$note, o.person = \$person",
                    mapOf("key" to o.key, "kind" to o.kind, "task" to task(o), "sentence" to o.sentence, "written" to o.written, "askOn" to o.askOn,
                        "asks" to o.asks, "due" to o.due, "answer" to o.answer, "answeredOn" to answeredOn, "how" to o.how, "evidence" to o.evidence,
                        "note" to o.source.substringAfterLast("note-", "").toLongOrNull(), "person" to o.person.ifBlank { null }))
            }.onFailure { Log.w(TAG, "an outcome was refused: ${o.question}: ${it.message}") }.isSuccess
            if (!ok) { refused++; continue }
            val who = o.person.takeIf { it.isNotBlank() }?.let { p -> people.firstOrNull { e -> names(e).any { it.equals(p, ignoreCase = true) || it.startsWith(p, ignoreCase = true) } } }
            if (who != null) {
                g.runRaw("MATCH (o:Outcome {key: \$key}) MATCH (e:Entity {id: \$id}) MERGE (o)-[:CONCERNS]->(e)", mapOf("key" to o.key, "id" to who["id"]))
                linked++
            }
        }
        val sourced = SourceLinks.link(g, listOf("Outcome"), "note")
        Synced(rows.size - refused, linked, sourced, refused)
    }

    private fun names(e: Map<String, Any?>): List<String> =
        listOfNotNull(e["name"] as? String) + (e["aliases"] as? List<*>).orEmpty().mapNotNull { it as? String }

    companion object {
        const val TAG = "NodelOutcomes"
        const val ONTOLOGY = "memory/outcomes-ontology.yaml"

        /** What was to be done, from Nodel's question ("send the Leeds deck to Tom"), or its sentence when never asked. */
        fun task(o: Outcome): String = o.question.removePrefix("Did you ").removeSuffix("?").takeIf { o.question.isNotBlank() }
            ?: o.sentence.trim().trimEnd('.').take(120)
    }
}
