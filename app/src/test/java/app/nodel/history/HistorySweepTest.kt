package app.nodel.history

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Which questions of Maya's other sets [HistoryRules] would take: a lab trend that [HistoryAsk] passes on to Health when
 * no note names it, and "Where will I be living from January?", asked of History only after Personal (which answers it).
 * A new pattern that takes another set's question fails here.
 */
class HistorySweepTest {
    @Test fun sweep() {
        val dir = listOf(File("../testdata/maya"), File("testdata/maya")).first { it.isDirectory }
        val taken = dir.listFiles { f -> f.name.endsWith(".jsonl") && "question" in f.name && !f.name.startsWith("time_") }!!.sortedBy { it.name }
            .flatMap { f ->
                f.readLines().filter { it.isNotBlank() }.mapNotNull { l ->
                    val o = runCatching { Json.parseToJsonElement(l).jsonObject }.getOrNull() ?: return@mapNotNull null
                    val q = (o["question"] ?: o["message"] ?: o["text"])?.jsonPrimitive?.content ?: return@mapNotNull null
                    HistoryRules.parse(q, LocalDate.of(2026, 12, 11))?.let { "${f.name}: \"$q\" → $it" }
                }
            }
        assertEquals(listOf("health_questions_heldout.jsonl: \"How has my ferritin changed?\" → Story(phrase=my ferritin)",
            "personal_questions_heldout.jsonl: \"Where will I be living from January?\" → Live(from=2027-01-01, to=2027-01-31, label=January 2027, move=null)"), taken)
    }
}
