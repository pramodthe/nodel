package app.nodel.spike

import android.content.Context
import app.nodel.AppGraph
import app.nodel.agent.loop.FollowUpRules
import app.nodel.agent.loop.FollowUpRules.Decision
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only: the follow-up rules ([FollowUpRules]) on what is in Nodel. Rebuilds Plans' graph, reads what the
 * check-in loop reads ([app.nodel.agent.loop.FollowUpSource]: Plans' Promise and Deadline records, every note's
 * sentences, the texts and emails in the Activity log), decides, and writes
 * each item with its decision to `followups-probe.jsonl` in the external files folder (scored on a laptop against
 * `testdata/maya/followups*.jsonl`, matched by sentence). Started with `--es spike followups-probe`; nothing is asked
 * or saved.
 */
class FollowUpProbe(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        val g = AppGraph.get(context)
        log("[followups] ${g.plansGraph.sync() ?: "Plans' graph couldn't be built"}")
        val read = app.nodel.agent.loop.FollowUpSource.read(g)
        val all = read.items
        val said = read.said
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
