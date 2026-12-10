package app.nodel.goals

import app.nodel.AppGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads what goals are counted from ([GoalRules.Records]): steps, notes, check-ins' outcomes, ticked to-dos, the calls,
 * texts and emails Nodel opened (the Activity log), and savings (Finance's part of the graph, under its lock). A part
 * that can't be read is left empty, so its goals show no progress rather than a guess.
 */
class GoalRecords(private val g: AppGraph) {
    /**
     * Reads the records from [from] to [to] (steps and notes; the others whole, they are few).
     */
    suspend fun read(from: LocalDate, to: LocalDate): GoalRules.Records {
        val zone = ZoneId.systemDefault()
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val steps = runCatching { g.db.health().activityBetween(from.toString(), to.toString()).associate { LocalDate.parse(it.day) to it.steps } }.getOrDefault(emptyMap())
        // Notes the user wrote or said, not documents and photos they kept.
        val notes = runCatching {
            g.db.notes().between(from.toString(), to.toString()).filter { it.kind !in setOf(app.nodel.core.data.Note.Kind.DOCUMENT, app.nodel.core.data.Note.Kind.PHOTO) }
                .map { GoalRules.Dated(LocalDate.parse(it.noteDate), it.text) }
        }.getOrDefault(emptyList())
        val outcomes = runCatching {
            g.db.outcomes().all().filter { it.question.isNotEmpty() }.mapNotNull { o ->
                runCatching { GoalRules.Asked(LocalDate.parse(o.askOn), o.answer, o.asks) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val ticked = runCatching { g.db.actions().ticked().mapNotNull { it.doneAt?.let(::day) } }.getOrDefault(emptyList())
        val contacts = runCatching {
            g.db.audit().observe().first().filter { it.state != "undone" }.mapNotNull { a ->
                val how = when (a.tool) { "device.call" -> "call"; "device.send_message" -> "text"; "device.send_email" -> "email"; else -> return@mapNotNull null }
                val args = runCatching { Json.parseToJsonElement(a.argsJson).jsonObject }.getOrNull() ?: return@mapNotNull null
                val person = (args["person"] ?: args["to"])?.jsonPrimitive?.content ?: return@mapNotNull null
                GoalRules.Contact(day(a.at), how, person)
            }
        }.getOrDefault(emptyList())
        val saved = runCatching {
            g.financeGraph.lock.withLock {
                g.memory.use { m ->
                    m.client.db.runRaw("MATCH (s:Saving) RETURN s.amount AS amount, toString(s.on) AS on", emptyMap()).mapNotNull { r ->
                        GoalRules.Saved((r["on"] as? String)?.let { LocalDate.parse(it.take(10)) } ?: return@mapNotNull null,
                            (r["amount"] as? Number)?.toDouble() ?: return@mapNotNull null)
                    }
                }
            }
        }.getOrDefault(emptyList())
        return GoalRules.Records(steps, notes, outcomes, ticked, contacts, saved)
    }
}
