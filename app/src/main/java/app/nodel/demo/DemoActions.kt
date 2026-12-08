package app.nodel.demo

import android.content.Context
import app.nodel.core.data.AuditLog
import app.nodel.core.data.NodelDatabase
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Maya's synthetic phone actions (assets/spike/actions.jsonl), put into the Activity log as if she had asked Nodel for
 * them: calls and texts Nodel opened for her, alarms and calendar events it set, directions, a timer, music. Each fits
 * one of her notes ("Texted Daniel to say thanks, but no" on 19 October). The demo and the actions benchmark read them.
 */
object DemoActions {
    @Serializable private data class Row(val at: String, val said: String, val tool: String, val args: JsonObject, val preview: String, val state: String)

    /** The plan id of a demo action, so loading twice adds nothing. */
    private fun planId(i: Int) = "demo-action-$i"

    /**
     * Adds the demo actions not already in the Activity log.
     *
     * @return How many were added.
     */
    suspend fun load(context: Context, db: NodelDatabase): Int {
        val json = Json { ignoreUnknownKeys = true }
        val rows = context.assets.open("spike/actions.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { json.decodeFromString(Row.serializer(), it) }
        val have = db.audit().planIds().toSet()
        var added = 0
        rows.forEachIndexed { i, r ->
            if (planId(i) in have) return@forEachIndexed
            val at = LocalDateTime.parse(r.at).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            db.audit().insert(AuditLog(at = at, planId = planId(i), tool = "device.${r.tool}", argsJson = r.args.toString(),
                preview = r.preview, inferenceSource = "DEMO: " + r.said, undoJson = "{}", state = r.state))
            added++
        }
        return added
    }
}
