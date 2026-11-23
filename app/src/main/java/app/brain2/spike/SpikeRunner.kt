package app.brain2.spike

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.brain2.AppGraph
import app.brain2.ai.AiException
import app.brain2.ai.Extraction
import app.brain2.ai.Needle
import app.brain2.ai.Prompts
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Model lab (tasks.md §5): engine status, warm-up, hello calls, and the extraction benchmark (B1: valid output,
 * exact-quote evidence, facts per note, latency) on the bundled notes, through the same AiClient the app uses.
 */
class SpikeRunner(private val context: Context, private val log: (String) -> Unit) {

    private val json = Json { prettyPrint = true; encodeDefaults = true }
    private val ai get() = AppGraph.get(context).ai

    fun status() {
        log("Qwen3.5-4B (GenieX): ${if (ai.local.isInstalled()) "installed" else "NOT installed"} · loaded on: ${ai.local.unit.ifEmpty { "-" }}")
        log("Cactus Needle 3: ${if (ai.needle.isInstalled()) "installed" else "NOT installed"}")
        log("Fireworks (cloud, optional): ${if (ai.isCloudConfigured) "key saved · ${ai.cloudModel}" else "no key"}")
    }

    suspend fun warmUp() = runCatching { log("warm-up: ${ai.warmUp()} ms on ${ai.local.unit.uppercase()}") }.onFailure { log("warm-up FAILED: ${it.message}") }

    suspend fun hello() {
        runCatching { ai.general("Reply with exactly one word: ready") }
            .onSuccess { log("[${it.engine}] ${it.latencyMs} ms: ${it.value}") }.onFailure { log("LLM FAILED: ${it.message}") }
        runCatching { ai.needle.call(Needle.Toolset.ROUTER, "turn on the flashlight") }
            .onSuccess { log("[Needle] ${it.ms} ms: ${it.name} conf=${it.confidence}") }.onFailure { log("Needle FAILED: ${it.message}") }
    }

    /** Runs extraction on the bundled spike notes (optionally the first [limit]) and writes results to the external files dir. */
    suspend fun extractionBenchmark(limit: Int = Int.MAX_VALUE): File {
        val notes = SpikeNotes.load(context).take(limit)
        val results = mutableListOf<NoteResult>()
        log("extraction benchmark: ${notes.size} notes, ${ai.onDeviceModelName()}")
        for (n in notes) {
            val t0 = SystemClock.elapsedRealtime()
            val res = try {
                val r = ai.extract(n.date, n.text)
                val ex = r.value
                val quotes = ex.facts.map { it.quote }
                NoteResult(
                    id = n.id, ok = true, ms = r.latencyMs, source = r.engine,
                    entities = ex.entities.size, facts = ex.facts.size,
                    ungroundedEntities = ex.entities.count { !tolerant(n.text, it.name) } + ex.facts.sumOf { f -> f.entities.count { !tolerant(n.text, it) } },
                    exactQuotes = quotes.count { exact(n.text, it) },
                    tolerantQuotes = quotes.count { !exact(n.text, it) && tolerant(n.text, it) },
                    extraction = ex,
                )
            } catch (e: Exception) {
                NoteResult(n.id, ok = false, ms = SystemClock.elapsedRealtime() - t0, error = "${(e as? AiException)?.failure ?: e.javaClass.simpleName}: ${e.message?.take(200)}")
            }
            results += res
            log("${n.id}: ${if (res.ok) "ok" else "FAIL"} ${res.ms} ms facts=${res.facts} exact=${res.exactQuotes}/${res.facts}" + (res.error?.let { " err=$it" } ?: ""))
        }
        val ok = results.filter { it.ok }
        val totalFacts = ok.sumOf { it.facts }
        val sorted = results.map { it.ms }.sorted()
        val summary = Summary(
            engine = ai.onDeviceModelName(), prompt = Prompts.EXTRACT_VERSION, notes = results.size,
            validityPct = pct(ok.size, results.size),
            exactQuotePct = pct(ok.sumOf { it.exactQuotes }, totalFacts),
            tolerantQuotePct = pct(ok.sumOf { it.tolerantQuotes }, totalFacts),
            factsPerNote = if (ok.isEmpty()) 0.0 else totalFacts.toDouble() / ok.size,
            p50Ms = sorted.getOrElse(sorted.size / 2) { 0 }, maxMs = sorted.lastOrNull() ?: 0,
            ungroundedEntities = ok.sumOf { it.ungroundedEntities },
        )
        log("SUMMARY $summary")
        Log.i(BENCH_TAG, json.encodeToString(Summary.serializer(), summary).replace("\n", " "))
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val dir = File(context.getExternalFilesDir(null), "bench").apply { mkdirs() }
        val file = File(dir, "extraction-$stamp.json")
        file.writeText(json.encodeToString(BenchReport.serializer(), BenchReport(summary, results)))
        log("wrote ${file.absolutePath}")
        return file
    }

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim()
    private fun exact(src: String, q: String) = q.isNotBlank() && norm(src).contains(norm(q))
    private fun loose(s: String) = s.lowercase().replace(Regex("[^a-z0-9£ ]"), "").replace(Regex("\\s+"), " ").trim()
    private fun tolerant(src: String, q: String) = q.isNotBlank() && loose(src).contains(loose(q))
    private fun pct(a: Int, b: Int) = if (b == 0) 0.0 else Math.round(1000.0 * a / b) / 10.0

    @Serializable data class NoteResult(
        val id: String, val ok: Boolean, val ms: Long, val source: String? = null,
        val entities: Int = 0, val facts: Int = 0, val exactQuotes: Int = 0, val tolerantQuotes: Int = 0,
        val ungroundedEntities: Int = 0, val error: String? = null, val extraction: Extraction? = null,
    )

    @Serializable data class Summary(
        val engine: String, val prompt: String, val notes: Int, val validityPct: Double,
        val exactQuotePct: Double, val tolerantQuotePct: Double, val factsPerNote: Double,
        val p50Ms: Long, val maxMs: Long, val ungroundedEntities: Int,
    )

    @Serializable data class BenchReport(val summary: Summary, val results: List<NoteResult>)

    companion object { const val BENCH_TAG = "Brain2Bench" }
}
