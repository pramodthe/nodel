package app.nodel.agent.loop

import app.nodel.AppGraph
import app.nodel.core.data.Note
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the follow-up rules ([FollowUpRules]) read, from Nodel's records as they are now: Plans' Promise and Deadline
 * records, the promises in texts and emails the user opened (the Activity log), and everything the user wrote (each
 * note's sentences, and those texts) for the rules to find "done" in. No model: Plans' records were made when the notes
 * were sorted, so this runs in the background check-in loop too.
 */
object FollowUpSource {
    /**
     * The items, what the user wrote, the to-dos they ticked off ("todo-<id>", the day, its text), and each live note's
     * text as it is now, by source ("note-37"), to tell an edited or removed sentence from one Plans hasn't read yet.
     */
    data class Read(val items: List<FollowUpRules.Item>, val said: List<FollowUpRules.Said>, val ticked: List<FollowUpRules.Said> = emptyList(),
                    val texts: Map<String, String> = emptyMap())

    /**
     * Reads the records now.
     *
     * @return Each item with a key that stays the same when Plans' graph is rebuilt ([key]); throws if memory or the
     *     database can't be read, so a failed read is never taken for "nothing to ask".
     */
    suspend fun read(graph: AppGraph): Read {
        val notes = graph.db.retrieval().liveNotes().associateBy { it.id }
        val rows = graph.plansGraph.lock.withLock {
            graph.memory.use { m ->
                m.client.db.runRaw("""
                    MATCH (x) WHERE x:Promise OR x:Deadline
                    OPTIONAL MATCH (x)-[:PROMISED_TO|FOR_PERSON|PROMISED_BY]->(e:Entity)
                    OPTIONAL MATCH (x)-[:FROM_SOURCE]->(s:Source)
                    RETURN labels(x)[0] AS kind, x.what AS what, toString(x.due) AS due, x.month AS month, x.by AS by, x.to AS to,
                           collect(DISTINCT e.name) AS people, s.source_id AS source, toString(x.written) AS written, x.sentence AS sentence
                """.trimIndent(), emptyMap())
            }
        }
        val records = rows.mapNotNull { r ->
            val source = (r["source"] as? String).orEmpty()
            val note = source.removePrefix("note-").toLongOrNull()?.let { notes[it] }
            val doc = note != null && note.kind in setOf(Note.Kind.DOCUMENT, Note.Kind.PHOTO)
            val kind = if (r["kind"] == "Promise") FollowUpRules.Kind.PROMISE else FollowUpRules.Kind.DEADLINE
            val sentence = (r["sentence"] as? String).orEmpty()
            val due = (r["due"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            FollowUpRules.Item(key(kind.name, source, sentence, due), kind, r["what"] as? String ?: return@mapNotNull null,
                (r["by"] as? String).orEmpty(),
                (r["to"] as? String) ?: (r["people"] as? List<*>).orEmpty().filterIsInstance<String>().firstOrNull().orEmpty(),
                due, r["month"] == true, (if (doc) "doc:" else "") + source,
                (r["written"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null,
                sentence)
        }.distinctBy { it.id }
        val zone = ZoneId.systemDefault()
        val messages = graph.db.audit().observe().first().filter { it.tool == "device.send_message" || it.tool == "device.send_email" }.mapNotNull { a ->
            val args = runCatching { Json.parseToJsonElement(a.argsJson).jsonObject }.getOrNull() ?: return@mapNotNull null
            val person = args["person"]?.jsonPrimitive?.content ?: args["to"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val text = args["message"]?.jsonPrimitive?.content ?: args["subject"]?.jsonPrimitive?.content ?: return@mapNotNull null
            Triple("audit-${a.id}", Instant.ofEpochMilli(a.at).atZone(zone).toLocalDate(), person to text)
        }
        val said = notes.values.flatMap { n ->
            n.text.split(SENTENCE).filter { it.isNotBlank() }.map { FollowUpRules.Said("note-${n.id}", LocalDate.parse(n.noteDate), it.trim()) }
        } + messages.map { (id, day, pt) -> FollowUpRules.Said(id, day, "${pt.first}: ${pt.second}") }
        val promised = messages.mapNotNull { (id, day, pt) -> FollowUpRules.message("message:$id", day, pt.first, pt.second)?.copy(source = id) }
        val ticked = graph.db.actions().ticked().map { a ->
            FollowUpRules.Said("todo-${a.id}", Instant.ofEpochMilli(a.doneAt!!).atZone(zone).toLocalDate(), a.text)
        }
        return Read(records + promised, said, ticked, notes.values.associate { "note-${it.id}" to it.text })
    }

    /**
     * An item's key: its kind, its note, its sentence (hashed) and its day, e.g. "PROMISE:note-37:1a2b3c4d:2026-11-22".
     * The same across Plans' rebuilds; an edited sentence is a new item (asked again if it is due again).
     */
    fun key(kind: String, source: String, sentence: String, due: LocalDate?): String {
        val norm = sentence.lowercase().replace('’', '\'').replace(Regex("\\s+"), " ").trim()
        val hash = MessageDigest.getInstance("SHA-1").digest(norm.toByteArray()).take(4).joinToString("") { "%02x".format(it) }
        return "$kind:$source:$hash:${due ?: "none"}"
    }

    private val SENTENCE = Regex("(?<=[.!?])\\s+")
}
