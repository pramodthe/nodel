package app.brain2.spike

import android.content.Context
import android.util.Log
import app.brain2.AppGraph
import app.brain2.genui.Gatherer
import app.brain2.genui.GenUiEngine
import app.brain2.retrieval.Query
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.LocalDate

/**
 * B13 — GenUI writer benchmark (design.md §14.1). 20 requests over the Maya memory. Each case lists components that
 * answer it; a screen is *relevant* when at least one appears (and, for action requests, the right form is present).
 * Queries are built directly (text + date range) so the run measures writer + gate, not the question parser.
 * Also checks that the writer's input never contains a value from the dataset (shape-only privacy).
 */
class GenUiBench(private val context: Context, private val log: (String) -> Unit) {
    private data class Case(val request: String, val expect: Set<String>, val start: LocalDate? = null, val end: LocalDate? = null)

    private val cases = listOf(
        Case("Who is Daniel?", setOf("PersonCard")),
        Case("Tell me about Priya", setOf("PersonCard")),
        Case("Who is Aunt Carol?", setOf("PersonCard")),
        Case("Prepare me for Priya", setOf("PromiseList")),
        Case("Catch me up on Tom", setOf("PersonCard", "PersonHeader", "FactList", "Timeline")),
        Case("How is Tom connected to Rosa?", setOf("PathView")),
        Case("How do I know Rosa?", setOf("PathView", "PersonCard")),
        Case("What did I spend money on recently?", setOf("MoneySummary", "PurchaseList")),
        Case("How much did I spend in November?", setOf("MoneySummary", "PurchaseList"), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
        Case("What do I need to do for Priya?", setOf("PromiseList")),
        Case("What promises am I still holding?", setOf("PromiseList")),
        Case("Who are the people in my life?", setOf("PeopleTable")),
        Case("What happened in October?", setOf("Timeline", "FactList"), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        Case("What did I say about Daniel?", setOf("QuoteCard", "FactList", "PersonCard")),
        Case("Remind me to call Daniel tomorrow at 6pm", setOf("ReminderForm")),
        Case("Plan dinner with Priya next Friday at Bond Street café", setOf("EventForm")),
        Case("Schedule coffee with Jonah on Monday", setOf("EventForm")),
        Case("I spent £12.50 on lunch", setOf("ExpenseForm")),
        Case("Note that Gemma prefers email", setOf("NoteForm")),
        Case("Remind me to pay Priya back £40 on Saturday", setOf("ReminderForm")),
    )

    private companion object { const val PACE_MS = 6_000L }

    suspend fun b13() {
        val g = AppGraph.get(context)
        val engine = GenUiEngine(g)
        val rows = mutableListOf<String>()
        var valid = 0; var relevant = 0; var fbRelevant = 0; var repaired = 0; var fallbacks = 0; var leaks = 0
        val lat = mutableListOf<Long>()
        log("B13 GenUI: ${cases.size} requests (cloud writer ${g.ai.cloudModel})")
        for ((i, c) in cases.withIndex()) {
            if (i > 0) kotlinx.coroutines.delay(PACE_MS)   // stay under the cloud API per-minute quota
            val q = Query(c.request, start = c.start, end = c.end)
            val cloud = runCatching { engine.screen(q) }.onFailure { Log.w("Brain2Bench", "b13 ${c.request}", it) }.getOrNull()
            val fb = runCatching { engine.screen(q, useCloud = false) }.getOrNull()
            val comps = cloud?.parts?.map { it.component }.orEmpty()
            val isValid = cloud != null && cloud.source == "cloud"
            val isRel = comps.any { it in c.expect }
            val fbRel = fb?.parts?.map { it.component }.orEmpty().any { it in c.expect }
            if (isValid) valid++; if (isRel) relevant++; if (fbRel) fbRelevant++
            if (cloud?.repaired == true) repaired++; if (cloud?.source != "cloud") fallbacks++
            cloud?.let { lat += it.latencyMs }
            // Privacy: no item value from the dataset may appear in the writer's input (the shape).
            val (d, _) = Gatherer(g).gather(q)
            val values = mutableListOf<String>()
            fun walk(e: JsonElement, key: String?) { when (e) {
                is JsonObject -> e.forEach { (k, v) -> walk(v, k) }
                is JsonArray -> e.forEach { walk(it, key) }
                is JsonPrimitive -> if (e.isString && key in setOf("text", "quote", "amount", "total", "value") && e.content.length >= 6) values += e.content
            } }
            walk(d.root, null)
            val shape = d.shape()
            val leaked = values.filter { it in shape }
            if (leaked.isNotEmpty()) leaks++
            val line = "${if (isRel) "✓" else "✗"} ${c.request} → ${comps.joinToString(" + ").ifEmpty { "—" }}" +
                " [${cloud?.source ?: "none"}${if (cloud?.repaired == true) ",repaired" else ""}, ${cloud?.latencyMs ?: 0} ms]" +
                " · fallback: ${fb?.parts?.joinToString(" + ") { it.component } ?: "—"}${if (leaked.isNotEmpty()) " · LEAK $leaked" else ""}"
            log(line); rows += line
        }
        lat.sort()
        val n = cases.size
        fun pct(x: Int) = "%.0f%%".format(100.0 * x / n)
        val p50 = lat.getOrNull(lat.size / 2) ?: 0; val p90 = lat.getOrNull((lat.size * 9 / 10).coerceAtMost(lat.size - 1)) ?: 0
        val summary = "B13: valid cloud screens ${pct(valid)} · relevant ${pct(relevant)} (fallback alone ${pct(fbRelevant)}) · " +
            "repaired ${pct(repaired)} · fell back ${pct(fallbacks)} · value leaks into writer input $leaks · latency p50 $p50 ms, p90 $p90 ms"
        log(summary)
        Log.i("Brain2Bench", summary)
        File(context.filesDir, "b13.txt").writeText((rows + "" + summary).joinToString("\n"))
    }
}
