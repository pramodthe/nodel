package app.nodel.agent.loop

import app.nodel.agent.loop.FollowUpRules.Decision
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File

/**
 * The follow-up rules on the development labels (`testdata/maya/followups.jsonl`): the 27 Promise and Deadline records
 * of the last Plans probe and Maya's 13 opened phone actions, against her notes and texts. Writes the scores and every
 * decision to `build/followups-dev.txt`, next to a naive baseline (every record and every text with "I'll" asked the day
 * after it's due). A measurement, not a gate: [FollowUpRulesTest] holds the behaviour.
 */
class FollowUpDevTest {
    private fun lines(name: String) = FollowUpFixture.lines(name)
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content.orEmpty()

    @Test fun scoreTheDevelopmentSet() {
        val labels = lines("followups.jsonl")
        val items = FollowUpFixture.items(labels)
        val said = FollowUpFixture.said()
        val rules = FollowUpRules.decide(items, said)
        val naive = items.associate { it.id to (Decision.Ask(FollowUpRules.askOn(it), FollowUpRules.question(it)) as Decision) }
        val report = StringBuilder()
        for ((name, decided) in listOf("naive" to naive, "rules" to rules)) report.append(score(name, labels, decided))
        report.append("\n## every decision (rules)\n")
        for (l in labels) {
            val d = rules[l.s("id")]
            report.append("${l.s("id")} label ${l.s("verdict")}${l.s("ask_on").takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()} · " +
                "rules ${describe(d)} · ${l.s("what").ifEmpty { l.s("text") }.take(60)}\n")
        }
        File("build/followups-dev.txt").writeText(report.toString())
    }

    private fun describe(d: Decision?) = when (d) {
        null -> "no item"
        is Decision.Ask -> "ask ${d.on} \"${d.question}\""
        is Decision.Kept -> "kept (${d.source} ${d.date}: \"${d.text.take(50)}\")"
        is Decision.Same -> "same as ${d.primary}"
        is Decision.Skip -> "skip (${d.why})"
    }

    private fun score(name: String, labels: List<JsonObject>, decided: Map<String, Decision>): String {
        val asked = labels.filter { decided[it.s("id")] is Decision.Ask }
        val askRight = asked.count { it.s("verdict") == "ask" }
        val askOnDay = asked.count { it.s("verdict") == "ask" && (decided[it.s("id")] as Decision.Ask).on.toString() == it.s("ask_on") }
        val toAsk = labels.count { it.s("verdict") == "ask" }
        val kept = labels.filter { decided[it.s("id")] is Decision.Kept }
        val keptRight = kept.count { it.s("verdict") == "kept" }
        val toKeep = labels.count { it.s("verdict") == "kept" }
        fun pct(a: Int, b: Int) = if (b == 0) "—" else "$a/$b"
        return "## $name\nasks: precision ${pct(askRight, asked.size)}, recall ${pct(askRight, toAsk)}, on the labelled day ${pct(askOnDay, askRight)}\n" +
            "kept: precision ${pct(keptRight, kept.size)}, recall ${pct(keptRight, toKeep)}\n" +
            "wrong asks: ${asked.filter { it.s("verdict") != "ask" }.joinToString { "${it.s("id")} (${it.s("verdict")})" }}\n" +
            "missed asks: ${labels.filter { it.s("verdict") == "ask" && decided[it.s("id")] !is Decision.Ask }.joinToString { it.s("id") }}\n" +
            "wrong kept: ${kept.filter { it.s("verdict") != "kept" }.joinToString { "${it.s("id")} (${it.s("verdict")})" }}\n\n"
    }
}
