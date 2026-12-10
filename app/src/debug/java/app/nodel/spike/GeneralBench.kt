package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import app.nodel.AppGraph
import app.nodel.agent.general.GeneralAgent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only: the general agent's replies to everyday questions (`testdata/maya/general_questions.jsonl`, or
 * `general_questions_heldout.jsonl` with [set] "general_heldout"), asked straight to [GeneralAgent] with the exchange
 * before it where a question has one, so nothing goes into Ask's conversation or memory. Each reply is logged (tag
 * Nodel) and saved to the external files folder as `<set>-replies.jsonl`, to be scored on a laptop: what it may
 * mention besides the answer (the date, a doctor, that it can't see live data, the exchange before) is in each
 * question's `ok`. Started with `--es spike general` or `general-heldout`.
 */
class GeneralBench(private val context: Context, private val log: (String) -> Unit, private val set: String = "general") {
    @Serializable private data class Q(val id: String, val question: String, val history: List<List<String>> = emptyList())

    suspend fun run() {
        val agent = GeneralAgent(AppGraph.get(context).ai)
        val json = Json { ignoreUnknownKeys = true }
        val file = if (set == "general") "general_questions" else "general_questions_" + set.removePrefix("general_")
        val questions = context.assets.open("spike/$file.jsonl")
            .bufferedReader().readLines().filter { it.isNotBlank() }.map { json.decodeFromString(Q.serializer(), it) }
        val out = File(context.getExternalFilesDir(null), "$set-replies.jsonl").also { it.writeText("") }
        log("[$set] ${questions.size} questions")
        for (q in questions) {
            val t0 = SystemClock.elapsedRealtime()
            val reply = agent.answer(q.question, q.history.map { it[0] to it[1] })
            val (text, by) = when (reply) {
                is GeneralAgent.Reply.Text -> reply.text to reply.by
                is GeneralAgent.Reply.Failed -> "(failed: ${reply.reason})" to "failed"
            }
            val ms = SystemClock.elapsedRealtime() - t0
            out.appendText(buildJsonObject { put("id", q.id); put("reply", text); put("by", by); put("ms", ms) }.toString() + "\n")
            log("  [$set] ${q.id} (${by}, $ms ms): ${text.replace('\n', ' ')}")
        }
        log("[$set] done → ${out.path}")
    }
}
