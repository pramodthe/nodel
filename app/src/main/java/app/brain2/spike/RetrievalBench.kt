package app.brain2.spike

import android.content.Context
import android.util.Log
import app.brain2.AppGraph
import app.brain2.retrieval.AskOutcome
import app.brain2.retrieval.HybridRanker
import app.brain2.trace.Experiment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * B2 (retrieval) and B3 (answers) over the golden set (design.md §12.2). Uses the app's real database:
 * golden note ids are mapped to database ids by exact text, so other notes the user has stay as noise.
 * With Opik running: B2 is one experiment per ranker configuration on `b2-retrieval` (per question `hit@5`,
 * `reciprocal_rank`; the run's Recall@5 and MRR as experiment scores), B3 one experiment on `b3-answers` where each
 * question is a full memory-agent trace (`key_points`, `citation_valid`, `answered` / `refused`, `on_device`).
 */
class RetrievalBench(private val context: Context, private val log: (String) -> Unit) {

    @Serializable data class Question(
        val id: String, val question: String, val answerable: Boolean,
        val expected_notes: List<String> = emptyList(), val key_points: List<String> = emptyList(), val type: String = "",
    )

    @Serializable data class B2Row(val config: String, val recallAt5: Double, val mrr: Double, val perQuestion: Map<String, Int?>)
    @Serializable data class B3Item(val id: String, val answerable: Boolean, val outcome: String, val source: String?, val text: String,
                                    val keyPointHits: Int, val keyPoints: Int, val citedNotes: List<String>, val citationsValid: Boolean, val ms: Long)
    @Serializable data class B3Summary(val keyPointCoverage: Double, val citationValidity: Double, val refusals: String,
                                       val onDevice: Int, val answered: Int, val p50Ms: Long, val items: List<B3Item>)

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val g get() = AppGraph.get(context)
    private val today = LocalDate.of(2026, 11, 22)   // fixed "today" so recency is reproducible

    private fun meta(bench: String, extra: Map<String, Any?> = emptyMap()) = mapOf("bench" to bench, "today" to today.toString(),
        "llm" to g.ai.onDeviceModelName(), "extract_prompt" to app.brain2.ai.Prompts.EXTRACT_VERSION,
        "device" to android.os.Build.MODEL, "app_version" to app.brain2.BuildConfig.VERSION_NAME) + extra
    private fun item(q: Question) = q.id to mapOf("question" to q.question, "answerable" to q.answerable,
        "expected_notes" to q.expected_notes, "key_points" to q.key_points, "type" to q.type)

    private fun questions(): List<Question> = context.assets.open("spike/questions.jsonl").bufferedReader().readLines()
        .filter { it.isNotBlank() }.map { json.decodeFromString(Question.serializer(), it) }

    /** golden id (n01) → database note id, and the reverse. */
    private suspend fun idMap(): Map<String, Long> =
        SpikeNotes.load(context).mapNotNull { n -> g.db.notes().idWithText(n.text.trim())?.let { n.id to it } }.toMap()

    suspend fun status(): String {
        val m = idMap()
        val outstanding = g.db.jobs().outstanding(listOf("extract", "embed"))
        return "golden notes in DB: ${m.size}/40, jobs outstanding: $outstanding, vectors: ${g.vectorIndex.size}"
    }

    suspend fun b2(): List<B2Row> {
        val ids = idMap(); val back = ids.entries.associate { it.value to it.key }
        val qs = questions().filter { it.answerable }
        val configs = linkedMapOf(
            "keyword-only" to HybridRanker.Signals(vector = false, lexical = true, graph = false),
            "vector-only" to HybridRanker.Signals(vector = true, lexical = false, graph = false),
            "graph-only" to HybridRanker.Signals(vector = false, lexical = false, graph = true),
            "keyword+graph" to HybridRanker.Signals(vector = false, lexical = true, graph = true),
            "hybrid" to HybridRanker.Signals(),
        )
        log("B2 over ${qs.size} answerable questions (${ids.size}/40 golden notes present)")
        val parsedById = qs.associate { it.id to g.ask.parse(it.question, today) }   // one on-device parse per question
        val rows = configs.map { (name, sig) ->
            var hit5 = 0; var rr = 0.0
            val per = LinkedHashMap<String, Int?>()
            val exp = Experiment.start("b2-retrieval", name, meta("B2", mapOf("vector" to sig.vector, "lexical" to sig.lexical, "graph" to sig.graph)), qs.map(::item))
            for (q in qs) exp.case(q.id, mapOf("question" to q.question, "expected_notes" to q.expected_notes, "config" to name)) { s ->
                val parsed = parsedById.getValue(q.id)
                val ranked = g.ranker.rank(parsed, k = 20, signals = sig, today = today)
                val notesInOrder = ranked.map { back[it.noteId] }.distinct()
                val firstRank = notesInOrder.indexOfFirst { it in q.expected_notes }.takeIf { it >= 0 }?.plus(1)
                per[q.id] = firstRank
                if (firstRank != null && firstRank <= 5) hit5++
                if (firstRank != null) rr += 1.0 / firstRank
                s.output("top_notes" to notesInOrder.take(10).map { it ?: "(not golden)" }, "first_expected_rank" to firstRank,
                    "parsed" to mapOf("entities" to parsed.entities, "keywords" to parsed.keywords, "intent" to parsed.intent))
                s.score("hit@5", if (firstRank != null && firstRank <= 5) 1.0 else 0.0, firstRank?.let { "first expected note at rank $it" } ?: "no expected note in the top 20")
                s.score("reciprocal_rank", firstRank?.let { 1.0 / it } ?: 0.0)
            }
            exp.summary(mapOf("recall_at_5" to hit5.toDouble() / qs.size, "mrr" to rr / qs.size))
            B2Row(name, pct(hit5, qs.size), Math.round(1000 * rr / qs.size) / 1000.0, per).also {
                log("B2 %-14s Recall@5 %5.1f%%  MRR %.3f".format(name, it.recallAt5, it.mrr))
                Log.i(BENCH, "b2 $name recall5=${it.recallAt5} mrr=${it.mrr} per=${it.perQuestion}")
            }
        }
        write("b2", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(B2Row.serializer()), rows))
        return rows
    }

    suspend fun b3(): B3Summary {
        val ids = idMap(); val back = ids.entries.associate { it.value to it.key }
        val all = questions()
        val exp = Experiment.start("b3-answers", "answers", meta("B3"), all.map(::item))
        val items = all.map { q -> exp.case(q.id, mapOf("question" to q.question, "answerable" to q.answerable, "key_points" to q.key_points)) { s ->
            val t0 = System.currentTimeMillis()
            val o = g.ask.ask(q.question, today)
            val ms = System.currentTimeMillis() - t0
            val item = when (o) {
                is AskOutcome.Answer -> {
                    val lower = normalize(o.text)
                    val cited = o.citations.filter { it.n in o.cited }
                    val citedNotes = cited.mapNotNull { back[it.result.noteId] }.distinct()
                    B3Item(q.id, q.answerable, "answer", o.source.name, o.text,
                        q.key_points.count { normalize(it) in lower }, q.key_points.size, citedNotes,
                        citationsValid = q.answerable && citedNotes.any { it in q.expected_notes }, ms = ms)
                }
                is AskOutcome.NotFound -> B3Item(q.id, q.answerable, "not_found", null, "", 0, q.key_points.size, emptyList(), true, ms)
                is AskOutcome.Blocked -> B3Item(q.id, q.answerable, "blocked", null, o.reasons.joinToString(), 0, q.key_points.size, emptyList(), false, ms)
                is AskOutcome.Failed -> B3Item(q.id, q.answerable, "failed", null, o.message, 0, q.key_points.size, emptyList(), false, ms)
                is AskOutcome.Found -> B3Item(q.id, q.answerable, "found", null, "", 0, q.key_points.size, o.citations.mapNotNull { back[it.result.noteId] }, false, ms)
                is AskOutcome.Documents -> B3Item(q.id, q.answerable, "documents", null, "", 0, q.key_points.size, o.docs.mapNotNull { back[it.noteId] }, false, ms)
            }
            log("${q.id} ${item.outcome} kp=${item.keyPointHits}/${item.keyPoints} cites=${item.citedNotes} ${ms}ms — ${item.text.take(90)}")
            s.output("outcome" to item.outcome, "answer" to item.text, "cited_notes" to item.citedNotes, "source" to item.source)
            if (q.answerable) {
                s.score("answered", if (item.outcome == "answer") 1.0 else 0.0, item.outcome.takeIf { it != "answer" })
                if (item.keyPoints > 0) s.score("key_points", item.keyPointHits.toDouble() / item.keyPoints,
                    q.key_points.filter { normalize(it) !in normalize(item.text) }.takeIf { it.isNotEmpty() }?.let { "missing: $it" })
                if (item.outcome == "answer") s.score("citation_valid", if (item.citedNotes.any { it in q.expected_notes }) 1.0 else 0.0,
                    "cited ${item.citedNotes}, expected ${q.expected_notes}")
            } else {
                s.score("refused", if (item.outcome == "not_found") 1.0 else 0.0, if (item.outcome != "not_found") "answered: ${item.text.take(120)}" else null)
            }
            if (item.outcome == "answer") s.score("on_device", if (item.source == "ON_DEVICE") 1.0 else 0.0)
            item
        } }
        val answerable = items.filter { it.answerable }
        val answered = answerable.filter { it.outcome == "answer" }
        val coverage = pct(answerable.sumOf { it.keyPointHits }, answerable.sumOf { it.keyPoints })
        // Citation validity: answered questions whose citations include at least one expected note.
        val qById = questions().associateBy { it.id }
        val validCites = answered.count { a -> a.citedNotes.any { it in qById.getValue(a.id).expected_notes } }
        val refusals = items.filter { !it.answerable }.count { it.outcome == "not_found" }
        val sorted = items.map { it.ms }.sorted()
        val s = B3Summary(coverage, pct(validCites, answered.size), "$refusals/${items.count { !it.answerable }}",
            items.count { it.source == "ON_DEVICE" }, answered.size, sorted[sorted.size / 2], items)
        exp.summary(mapOf("key_point_coverage" to s.keyPointCoverage / 100, "citation_validity" to s.citationValidity / 100,
            "refusal_rate" to refusals.toDouble() / items.count { !it.answerable }.coerceAtLeast(1), "answered" to s.answered.toDouble()))
        log("B3 key-point coverage ${s.keyPointCoverage}% · citation validity ${s.citationValidity}% · refusals ${s.refusals} · on-device ${s.onDevice} · p50 ${s.p50Ms} ms")
        Log.i(BENCH, "b3 coverage=${s.keyPointCoverage} citations=${s.citationValidity} refusals=${s.refusals} onDevice=${s.onDevice} answered=${s.answered} p50=${s.p50Ms}")
        write("b3", json.encodeToString(B3Summary.serializer(), s))
        return s
    }

    /** Lowercase, unify quotes/dashes, "£1,800" → "£1800", strip ordinal suffixes ("28th" → "28"). */
    private fun normalize(s: String) = s.lowercase().replace('’', '\'').replace(Regex("(\\d),(\\d{3})"), "$1$2")
        .replace(Regex("(\\d+)(st|nd|rd|th)\\b"), "$1")

    private fun pct(a: Int, b: Int) = if (b == 0) 0.0 else Math.round(1000.0 * a / b) / 10.0

    private fun write(name: String, body: String) {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val f = File(File(context.getExternalFilesDir(null), "bench").apply { mkdirs() }, "$name-$stamp.json")
        f.writeText(body); log("wrote ${f.absolutePath}")
    }

    companion object { const val BENCH = "Brain2Bench" }
}
