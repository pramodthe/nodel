package app.nodel.agent.loop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Maya's follow-up fixture, read from `testdata/maya`: the labelled items of `followups.jsonl` (the last Plans probe's
 * records and her opened phone actions) as [FollowUpRules.Item]s, and everything she wrote (each note's sentences, each
 * text or email) as [FollowUpRules.Said].
 */
object FollowUpFixture {
    private val maya = File("../testdata/maya")

    /** One line of a JSONL file in `testdata/maya` per object. */
    fun lines(name: String) = File(maya, name).readLines().filter { it.isNotBlank() }.map { Json.parseToJsonElement(it).jsonObject }

    /** A string field, "" if missing. */
    fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content.orEmpty()

    /** The labelled items, keyed by their label id (f01…, a01…); actions without a promise give none. */
    fun items(labels: List<JsonObject> = lines("followups.jsonl")): List<FollowUpRules.Item> = labels.mapNotNull { l ->
        when (l.s("source")) {
            "plans" -> FollowUpRules.Item(l.s("id"), if (l.s("kind") == "Promise") FollowUpRules.Kind.PROMISE else FollowUpRules.Kind.DEADLINE,
                l.s("what"), l.s("by"), l.s("to").ifEmpty { l.s("for") }, l.s("due").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                l["month"]?.jsonPrimitive?.booleanOrNull ?: false, l.s("note"), LocalDate.parse(l.s("written")), l.s("sentence"))
            else -> if (l.s("tool") in setOf("send_message", "send_email"))
                FollowUpRules.message(l.s("id"), LocalDateTime.parse(l.s("at")).toLocalDate(), l.s("person"), l.s("text")) else null
        }
    }

    /** Everything Maya wrote: each note's sentences, and each text or email she opened ("Aunt Carol: The money's sent"). */
    fun said(): List<FollowUpRules.Said> {
        val notes = lines("notes.jsonl").flatMap { n ->
            n.s("text").split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
                .map { FollowUpRules.Said(n.s("id"), LocalDate.parse(n.s("date")), it.trim()) }
        }
        val actions = lines("actions.jsonl").mapNotNull { a ->
            val args = a["args"]?.jsonObject ?: return@mapNotNull null
            val date = LocalDateTime.parse(a.s("at")).toLocalDate()
            when (a.s("tool")) {
                "send_message" -> FollowUpRules.Said("action:${a.s("at")}", date, "${args.s("person")}: ${args.s("message")}")
                "send_email" -> FollowUpRules.Said("action:${a.s("at")}", date, "${args.s("to")}: ${args.s("subject")}")
                else -> null
            }
        }
        return notes + actions
    }
}
