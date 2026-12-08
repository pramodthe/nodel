package app.nodel.actions

import android.content.Context
import android.util.Log
import app.nodel.agent.device.DeviceTool
import app.nodel.core.data.AuditLog
import app.nodel.core.data.NodelDatabase
import app.nodel.memory.NodelMemory
import app.nodel.memory.OntologyRules
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId

/**
 * Actions' part of the memory graph: what the user asked Nodel to do on the phone, as typed nodes
 * (`assets/memory/actions-ontology.yaml`, enforced by Relate), each linked to the tool it used (USED) and to the person it
 * involved (INVOLVES), as memory knows them; and the phone tools Nodel has, one `Tool` node each.
 *
 * Read from the Activity log, where every action is already recorded with its tool and fields, so no model reads
 * anything: who, what was written and when are copied. A call, a text or an email is one Nodel opened for the user to
 * finish (state "opened"): it never says the call happened. Rebuilt on each [sync]. Limits: the user's own words are
 * kept only for Maya's demo actions (the Activity log keeps what Nodel understood, not the request); an action whose
 * person memory doesn't know keeps the name, unlinked.
 */
class ActionsGraph(
    private val context: Context,
    private val memory: NodelMemory,
    private val db: NodelDatabase,
    private val llm: ChatModel,
    private val embedder: Embedder,
) {
    /** What one [sync] wrote. */
    data class Synced(val actions: Int, val tools: Int, val linked: Int, val refused: Int)

    /** One action as Actions keeps it. */
    data class Rec(val audit: Long, val tool: String, val summary: String, val at: java.time.LocalDateTime, val state: String,
                   val person: String?, val content: String?, val label: String?, val said: String?)

    internal val lock = Mutex()
    private var last: Pair<Int, Synced>? = null

    /**
     * Rebuilds Actions' nodes from the Activity log.
     *
     * @return The counts written (the last sync's when nothing changed); null if Actions' rules couldn't be set up.
     */
    suspend fun sync(): Synced? = lock.withLock {
        try {
            if (!OntologyRules.ensure(context, memory, ONTOLOGY, "Action", llm, embedder)) return@withLock null
            val log = db.audit().all()
            val inputs = log.map { listOf(it.id, it.state) }.hashCode()
            last?.takeIf { it.first == inputs }?.let { return@withLock it.second }
            write(log.mapNotNull(::record)).also { last = inputs to it; Log.i(TAG, "Actions' graph: $it") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sync Actions' graph", e)
            null
        }
    }

    private suspend fun write(records: List<Rec>): Synced = memory.use { m ->
        val g = m.client.db
        g.runRaw("MATCH (n) WHERE n:Action OR n:Tool DETACH DELETE n", emptyMap())
        for (t in DeviceTool.entries)
            g.runRaw("CREATE (:Tool {id: \$id, name: \$name, about: \$about, tier: \$tier})",
                mapOf("id" to t.id, "name" to t.label, "about" to t.description, "tier" to t.tier.name))
        // The people memory knows, with their other names, to link an action to ("Mum", "Aunt Carol", "Daniel").
        val people = g.runRaw("MATCH (e:Entity {user_id: \$u, type: 'PERSON'}) WHERE NOT (e)-[:MERGED_INTO]->() AND e.name <> 'user' " +
            "RETURN e.id AS id, e.name AS name, coalesce(e.aliases, []) AS aliases", mapOf("u" to NodelMemory.USER))
        var linked = 0; var refused = 0
        for (r in records) {
            val ok = runCatching {
                g.runRaw("MATCH (t:Tool {id: \$tool}) CREATE (a:Action {tool: \$tool, summary: \$summary, on: date(\$on), time: \$time, state: \$state, audit: \$audit}) " +
                    "SET a.person = \$person, a.content = \$content, a.label = \$label, a.said = \$said CREATE (a)-[:USED]->(t)",
                    mapOf("tool" to r.tool, "summary" to r.summary, "on" to r.at.toLocalDate().toString(), "time" to "%02d:%02d".format(r.at.hour, r.at.minute),
                        "state" to r.state, "audit" to r.audit, "person" to r.person, "content" to r.content, "label" to r.label, "said" to r.said))
            }.onFailure { Log.w(TAG, "an action was refused: ${r.summary}: ${it.message}") }.isSuccess
            if (!ok) { refused++; continue }
            val who = r.person?.let { p -> people.firstOrNull { e -> names(e).any { it.equals(p, ignoreCase = true) } } }
            if (who != null) {
                g.runRaw("MATCH (a:Action {audit: \$audit}) MATCH (e:Entity {id: \$id}) MERGE (a)-[:INVOLVES]->(e)",
                    mapOf("audit" to r.audit, "id" to who["id"]))
                linked++
            }
        }
        Synced(records.size - refused, DeviceTool.entries.size, linked, refused)
    }

    private fun names(e: Map<String, Any?>): List<String> =
        listOfNotNull(e["name"] as? String) + (e["aliases"] as? List<*>).orEmpty().mapNotNull { it as? String }

    companion object {
        const val TAG = "NodelActions"
        const val ONTOLOGY = "memory/actions-ontology.yaml"
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * An Activity log entry as an action: its tool, who it was with, what was written or set. Null for an entry that
         * isn't a phone action.
         */
        internal fun record(a: AuditLog, zone: ZoneId = ZoneId.systemDefault()): Rec? {
            if (!a.tool.startsWith("device.")) return null
            val tool = a.tool.removePrefix("device.")
            val args = runCatching { json.parseToJsonElement(a.argsJson).jsonObject.mapValues { it.value.jsonPrimitive.content } }.getOrDefault(emptyMap())
            val person = args["person"] ?: args["to"] ?: args["name"]
            val content = args["message"] ?: args["subject"] ?: args["time"] ?: args["duration"] ?: args["title"] ?: args["destination"] ?: args["query"]
                ?: args["phone"]
            // "completed": Nodel opened the app (a call, a text) for the user to finish; "done": it did it.
            val state = when (a.state) { "completed" -> "opened"; "done" -> "done"; else -> a.state }
            val said = a.inferenceSource.takeIf { it.startsWith("DEMO: ") }?.removePrefix("DEMO: ")
            return Rec(a.id, tool, a.preview, Instant.ofEpochMilli(a.at).atZone(zone).toLocalDateTime(), state, person, content, args["label"], said)
        }
    }
}
