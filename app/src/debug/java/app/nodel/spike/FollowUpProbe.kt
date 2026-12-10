package app.nodel.spike

import android.content.Context
import app.nodel.AppGraph
import app.nodel.agent.loop.FollowUpRules
import app.nodel.agent.loop.FollowUpRules.Decision
import app.nodel.core.data.Note
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Debug builds only: the follow-up rules ([FollowUpRules]) on what is in Nodel. Rebuilds Plans' graph, reads its
 * Promise and Deadline records, every note's sentences and the texts and emails in the Activity log, decides, and writes
 * each item with its decision to `followups-probe.jsonl` in the external files folder (scored on a laptop against
 * `testdata/maya/followups*.jsonl`, matched by sentence). Started with `--es spike followups-probe`; nothing is asked
 * or saved.
 */
class FollowUpProbe(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        val g = AppGraph.get(context)
        log("[followups] ${g.plansGraph.sync() ?: "Plans' graph couldn't be built"}")
        val notes = g.db.retrieval().liveNotes().associateBy { it.id }
        val rows = g.memory.use { m ->
            m.client.db.runRaw("""
                MATCH (x) WHERE x:Promise OR x:Deadline
                OPTIONAL MATCH (x)-[:PROMISED_TO|FOR_PERSON|PROMISED_BY]->(e:Entity)
                OPTIONAL MATCH (x)-[:FROM_SOURCE]->(s:Source)
                RETURN labels(x)[0] AS kind, x.what AS what, toString(x.due) AS due, x.month AS month, x.by AS by, x.to AS to,
                       collect(DISTINCT e.name) AS people, s.source_id AS source, toString(x.written) AS written, x.sentence AS sentence
            """.trimIndent(), emptyMap())
        }
        val items = rows.mapIndexedNotNull { i, r ->
            val noteId = (r["source"] as? String)?.removePrefix("note-")?.toLongOrNull()
            val note = noteId?.let { notes[it] }
            val doc = note != null && note.kind in setOf(Note.Kind.DOCUMENT, Note.Kind.PHOTO)
            FollowUpRules.Item("r$i", if (r["kind"] == "Promise") FollowUpRules.Kind.PROMISE else FollowUpRules.Kind.DEADLINE,
                r["what"] as? String ?: return@mapIndexedNotNull null, (r["by"] as? String).orEmpty(),
                (r["to"] as? String) ?: (r["people"] as? List<*>).orEmpty().filterIsInstance<String>().firstOrNull().orEmpty(),
                (r["due"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }, r["month"] == true,
                (if (doc) "doc:" else "") + (r["source"] as? String).orEmpty(),
                (r["written"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapIndexedNotNull null,
                (r["sentence"] as? String).orEmpty())
        }
        val zone = ZoneId.systemDefault()
        val messages = g.db.audit().observe().first().filter { it.tool == "device.send_message" || it.tool == "device.send_email" }.mapNotNull { a ->
            val args = runCatching { Json.parseToJsonElement(a.argsJson).jsonObject }.getOrNull() ?: return@mapNotNull null
            val person = args["person"]?.jsonPrimitive?.content ?: args["to"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val text = args["message"]?.jsonPrimitive?.content ?: args["subject"]?.jsonPrimitive?.content ?: return@mapNotNull null
            Triple(a, person, text)
        }
        val said = notes.values.flatMap { n ->
            n.text.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }.map { FollowUpRules.Said("note-${n.id}", LocalDate.parse(n.noteDate), it.trim()) }
        } + messages.map { (a, person, text) -> FollowUpRules.Said("audit-${a.id}", Instant.ofEpochMilli(a.at).atZone(zone).toLocalDate(), "$person: $text") }
        val all = items + messages.mapNotNull { (a, person, text) ->
            FollowUpRules.message("audit-${a.id}", Instant.ofEpochMilli(a.at).atZone(zone).toLocalDate(), person, text)
        }
        val decided = FollowUpRules.decide(all, said)
        val out = File(context.getExternalFilesDir(null), "followups-probe.jsonl").also { it.writeText("") }
        for (item in all) {
            val d = decided.getValue(item.id)
            out.appendText(buildJsonObject {
                put("id", item.id); put("kind", item.kind.name); put("what", item.what); put("by", item.by); put("person", item.person)
                put("due", item.due?.toString().orEmpty()); put("month", item.month); put("source", item.source); put("written", item.written.toString())
                put("sentence", item.sentence)
                when (d) {
                    is Decision.Ask -> { put("decision", "ask"); put("ask_on", d.on.toString()); put("question", d.question) }
                    is Decision.Kept -> { put("decision", "kept"); put("evidence", d.text); put("evidence_date", d.date.toString()) }
                    is Decision.Same -> { put("decision", "same"); put("same_as", d.primary) }
                    is Decision.Skip -> { put("decision", "skip"); put("why", d.why) }
                }
            }.toString() + "\n")
            log("  [followups] ${item.kind} ${item.due ?: "-"} \"${item.what.take(50)}\" → $d")
        }
        log("[followups] ${all.size} items: ${decided.values.groupingBy { it::class.simpleName }.eachCount()}")
        log("[followups] done")
    }
}
