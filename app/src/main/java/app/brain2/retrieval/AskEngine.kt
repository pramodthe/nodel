package app.brain2.retrieval

import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import android.util.Log
import app.brain2.ai.AiClient
import app.brain2.ai.AiException
import app.brain2.ai.Prompts
import app.brain2.ai.Source
import app.brain2.data.Brain2Database
import app.brain2.data.LedgerItem
import app.brain2.privacy.CloudPayload
import app.brain2.privacy.ConsentLevel
import app.brain2.privacy.Redactor
import app.brain2.privacy.Rehydrator
import java.time.LocalDate

/** A numbered source shown under the answer and passed (redacted) to the model. */
data class Citation(val n: Int, val result: RankedResult, val line: String)

sealed interface AskOutcome {
    val citations: List<Citation>
    val timings: Map<String, Long>
    data class Answer(val text: String, val source: Source, override val citations: List<Citation>, val cited: Set<Int>,
                      override val timings: Map<String, Long>, val redactedTokens: Int, val unverified: List<String> = emptyList()) : AskOutcome
    data class NotFound(override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    data class Blocked(val reasons: List<String>, override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    data class Failed(val message: String, override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    /** "Find / show me …": no generation, just the best matching notes (R6). */
    data class Found(override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    /** "Find the receipt for the kettle": typed retrieval of stored items (photos, documents, recordings). */
    data class Documents(val query: DocQuery, val docs: List<FoundDoc>, override val citations: List<Citation>,
                         override val timings: Map<String, Long>) : AskOutcome
}

/**
 * Ask pipeline (design.md §10.2): parse on-device → hybrid rank → numbered context → redact + leak-check →
 * answer on the NPU → rehydrate on-device → verify citations.
 */
class AskEngine(private val db: Brain2Database, private val ai: AiClient, val ranker: HybridRanker, private val contextChars: () -> Int = { 5_000 },
                private val graph: app.brain2.graph.ContextGraph? = null) {
    /** The on-device parse of the last question (intent + entities + time range) — reused as the A2UI surface plan. */
    @Volatile var lastQuery: Query? = null

    suspend fun parse(question: String, today: LocalDate): Query {
        val p = try { ai.parse(today.toString(), question).value } catch (e: AiException) {
            Log.w(TAG, "parse failed (${e.failure}); falling back to keywords"); null
        }
        fun d(s: String?) = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        var start = d(p?.timeStart); var end = d(p?.timeEnd)
        if (start != null && end != null && start.isAfter(end)) { val t = start; start = end; end = t }
        // Only trust a time range when the question actually talks about time.
        if (!TIME_WORDS.containsMatchIn(question.lowercase())) { start = null; end = null }
        return Query(question, grounded(p?.entities.orEmpty(), question), grounded(p?.keywords.orEmpty(), question), start, end, p?.intent)
    }

    suspend fun ask(question: String, today: LocalDate = LocalDate.now(), onParsed: (Query) -> Unit = {}): AskOutcome =
        Tracing.span("memory_agent", input = mapOf("question" to question, "today" to today.toString())) { s ->
            askInternal(question, today, onParsed).also { o ->
                s.output("kind" to o.javaClass.simpleName, "answer" to (o as? AskOutcome.Answer)?.text,
                    "cited" to (o as? AskOutcome.Answer)?.cited?.sorted(),
                    "sources" to o.citations.map { mapOf("n" to it.n, "note" to it.result.noteId, "line" to it.line.take(300)) })
                    .meta("timings_ms" to o.timings)
            }
        }.also { o ->
            val head = when (o) {
                is AskOutcome.Answer -> "ANSWER[${o.source}] cited=${o.cited} ${o.text}"
                is AskOutcome.NotFound -> "NOT_FOUND"; is AskOutcome.Found -> "FOUND"; is AskOutcome.Documents -> "DOCS ${o.query.types}${o.query.kinds} about=${o.query.about} ${o.query.from}..${o.query.to} → ${o.docs.map { it.noteId }}"; is AskOutcome.Blocked -> "BLOCKED ${o.reasons}"; is AskOutcome.Failed -> "FAILED ${o.message}"
            }
            Log.i(TAG, "Q: $question | $head | sources=${o.citations.map { "${it.n}:${it.result.ref}/n${it.result.noteId}${it.result.trace.ranks}" }} | ${o.timings}")
        }

    private suspend fun askInternal(question: String, today: LocalDate, onParsed: (Query) -> Unit = {}): AskOutcome {
        val t = LinkedHashMap<String, Long>()
        var t0 = System.currentTimeMillis()
        // Typed retrieval: a request to find a stored item of a known type ("the receipt for the kettle", "my blood
        // test letter") filters on type and date, then ranks within — no model call, nothing leaves the phone.
        DocQuery.parse(question, today)?.takeIf { FIND.containsMatchIn(question) || FIND_MORE.containsMatchIn(question) }?.let { dq ->
            val ranked = runCatching { ranker.rank(Query(question, keywords = dq.about), k = 20, today = today) }.getOrDefault(emptyList()).map { it.noteId }.distinct()
            val docs = DocFinder(db).find(dq, ranked)
            t["docs"] = System.currentTimeMillis() - t0
            return AskOutcome.Documents(dq, docs, emptyList(), t)
        }
        val q = parse(question, today); t["parse"] = System.currentTimeMillis() - t0
        lastQuery = q
        onParsed(q)
        t0 = System.currentTimeMillis()
        val results = Tracing.span("retrieve", SpanType.TOOL, mapOf("entities" to q.entities, "keywords" to q.keywords, "from" to q.start?.toString(), "to" to q.end?.toString(), "intent" to q.intent)) { s ->
            ranker.rank(q, k = 12, today = today).also { r ->
                s.output("results" to r.map { mapOf("note" to it.noteId, "ref" to it.ref.toString(), "ranks" to it.trace.ranks, "graph_depth" to it.trace.graphDepth, "entity_path" to it.trace.entityPath, "score" to it.trace.score) })
            }
        }; t["retrieve"] = System.currentTimeMillis() - t0
        // Context packet (§7.4): typed relationships (≤ 20% of the budget) as numbered sources, then the notes.
        t0 = System.currentTimeMillis()
        val packet = graph?.let { cg -> Tracing.span("graph_context", SpanType.TOOL, mapOf("entities" to q.entities, "budget_chars" to contextChars() / 5)) { s ->
            runCatching { ContextPacket(db, cg).build(q, contextChars() / 5) }.onFailure { e -> Log.w(TAG, "context packet failed", e); s.meta("failed" to e.toString()) }.getOrNull()
                ?.also { p -> s.output("lines" to p.citations.map { it.line }, "path_answer" to p.pathAnswer, "path_cites" to p.pathCites) }
        } }
        t["graph"] = System.currentTimeMillis() - t0
        val graphCites = packet?.citations.orEmpty()
        val superseded = runCatching { db.graph().supersededFacts().associate { it.factId to it.changedOn.take(10) } }.getOrDefault(emptyMap())
        val noteCites = assemble(results, budgetChars = contextChars() - graphCites.sumOf { it.line.length }, peopleFirst = q.isPeople,
            startAt = graphCites.size + 1, superseded = superseded)
        if (noteCites.isEmpty() && graphCites.isEmpty()) return AskOutcome.NotFound(emptyList(), t)
        val (changeCites, changeHeader) = changes(graphCites + noteCites, startAt = graphCites.size + noteCites.size + 1)
        val citations = graphCites + noteCites + changeCites
        if (FIND.containsMatchIn(question)) {
            // One result per note, best first: the user wants the note itself (e.g. the receipt photo).
            return AskOutcome.Found(noteCites.distinctBy { it.result.noteId }.take(5), t)
        }

        // A connection is a graph fact: answer it from the cited path directly — exact, instant, no model call.
        packet?.pathAnswer?.let { a ->
            return AskOutcome.Answer(a, Source.ON_DEVICE, citations, packet.pathCites.toSet(), t, 0)
        }
        val sources = packet?.header.orEmpty() + changeHeader + citations.joinToString("\n") { it.line }
        val scope = Redactor.scopeFrom(db.retrieval().aliases())
        val prompt = Prompts.answer(today.toString(), question, sources)
        val ledgerAt = System.currentTimeMillis()
        val sealed = when (val o = CloudPayload.seal(prompt, scope, ConsentLevel.ANSWER_FALLBACK)) {
            is CloudPayload.Outcome.Blocked -> {
                db.ledger().insert(LedgerItem(at = ledgerAt, feature = "ask", consentLevel = "answer_fallback", model = ai.cloudModel,
                    payloadText = "", payloadBytes = o.redactedPreview.length, responseBytes = 0,
                    assertionReportJson = o.report.toJson(), status = "blocked"))
                return AskOutcome.Blocked(o.report.failures, citations, t)
            }
            is CloudPayload.Outcome.Sealed -> o.payload
        }
        // Ledger first (§8.3): pending until we know where the answer was computed.
        val ledgerId = db.ledger().insert(LedgerItem(at = ledgerAt, feature = "ask", consentLevel = "answer_fallback", model = ai.cloudModel,
            payloadText = sealed.text, payloadBytes = sealed.text.length, responseBytes = 0,
            assertionReportJson = sealed.report.toJson(), status = "pending"))
        t0 = System.currentTimeMillis()
        val r = try { ai.answer(sealed) } catch (e: AiException) {
            db.ledger().finalize(ledgerId, "failed", "", 0, ai.cloudModel)
            return AskOutcome.Failed(e.failure.name.lowercase().replace('_', ' '), citations, t)
        }
        t["answer"] = System.currentTimeMillis() - t0
        if (r.source == Source.IN_CLOUD) db.ledger().finalize(ledgerId, "sent", sealed.text, r.value.length, ai.cloudModel)
        else db.ledger().finalize(ledgerId, "on_device", "", r.value.length, "on-device")   // nothing left the phone

        val raw = r.value.trim()
        if (raw.isEmpty() || raw.contains(Prompts.NOT_FOUND) || SOFT_REFUSAL.containsMatchIn(raw.lowercase())) return AskOutcome.NotFound(citations, t)
        // Normalise "[1, 7]" / "[1,7]" → "[1][7]" so every citation is parsed and tappable.
        val text = Rehydrator.apply(raw, sealed.map)
            // Small models sometimes cite the CONNECTION line itself; it is built from the step sources, so cite those.
            .replace(Regex("\\[CONNECTION]", RegexOption.IGNORE_CASE), packet?.pathCites.orEmpty().joinToString("") { "[$it]" })
            .replace(Regex("\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})+)]")) { m -> m.groupValues[1].split(',').joinToString("") { "[${it.trim()}]" } }
        val valid = citations.map { it.n }.toSet()
        val cited = CITE.findAll(text).map { it.groupValues[1].toInt() }.filter { it in valid }.toSet()
        // An answer without a single valid citation is not grounded in the notes (R7.3): show the refusal instead.
        if (cited.isEmpty()) return AskOutcome.NotFound(citations, t)
        var clean = CITE.replace(text) { m -> if (m.groupValues[1].toInt() in valid) m.value else "" }.replace(Regex("\\s{2,}"), " ").trim()
        // Brain2-promise check (R25.6): a sentence that presents something as still to do, citing only sources that show it
        // was done ("Paid Priya back £40"), is dropped — small models misread completions as open tasks.
        val doneCites = citations.filter { c -> c.result.fact?.let { f -> db.graph().linksFrom(app.brain2.extract.Traces.FULFILS, f.id).isNotEmpty() } == true }.map { it.n }.toSet()
        if (doneCites.isNotEmpty()) {
            val sentences = clean.split(Regex("(?<=[.!?])\\s+"))
            val retained = sentences.filterNot { sent ->
                val cs = CITE.findAll(sent).map { it.groupValues[1].toInt() }.toSet()
                cs.isNotEmpty() && cs.all { it in doneCites } && TODO.containsMatchIn(sent)
            }
            if (retained.size < sentences.size) { Log.i(TAG, "dropped ${sentences.size - retained.size} sentence(s) listing a fulfilled promise as open"); clean = retained.joinToString(" ").replaceFirst(Regex("^(You|you) also "), "You ") }
            if (clean.isBlank()) return AskOutcome.NotFound(citations, t)
        }
        val evidence = citations.associate { c -> c.n to (c.result.fact?.let { "${it.factDate ?: it.noteDate} ${it.summary} ${it.quote}" } ?: c.line) }
        return AskOutcome.Answer(clean, r.source, citations, cited, t, sealed.map.size, Verifier.check(clean, evidence))
    }

    /**
     * CHANGED section of the context packet (design.md §7.4, R26.2): for every replaced fact that a cited source touches
     * (the fact itself, or a chunk of its note), state what replaced it and when. A replacing fact that retrieval missed
     * is added as a numbered source, so the answer can cite what is true now.
     */
    private suspend fun changes(cites: List<Citation>, startAt: Int): Pair<List<Citation>, String> {
        val pairs = runCatching { db.graph().supersedePairs() }.getOrDefault(emptyList())
        val citedFacts = cites.mapNotNull { it.result.fact?.id }.toSet()
        val traceLines = traceLines(cites, citedFacts)
        if (pairs.isEmpty()) return emptyList<Citation>() to traceLines
        val citedNotes = cites.map { it.result.noteId }.toSet()
        val relevant = pairs.filter { it.olderId in citedFacts || it.newerId in citedFacts || it.olderNote in citedNotes || it.newerNote in citedNotes }
        if (relevant.isEmpty()) return emptyList<Citation>() to traceLines
        val extra = mutableListOf<Citation>()
        fun citeFor(f: app.brain2.data.FactSource): Int {
            cites.firstOrNull { it.result.fact?.id == f.id }?.let { return it.n }
            extra.firstOrNull { it.result.fact?.id == f.id }?.let { return it.n }
            val n = startAt + extra.size
            extra += Citation(n, RankedResult(SourceRef(SourceRef.Kind.FACT, f.id), f.noteId, runCatching { LocalDate.parse((f.factDate ?: f.noteDate).take(10)) }.getOrNull(),
                f, null, RetrievalTrace(mapOf("supersedes" to 0), 0, emptyList(), 1.0)),
                "[$n] (${f.factDate ?: f.noteDate}, ${f.type}) ${f.summary} — \"${f.quote}\"")
            return n
        }
        val lines = relevant.take(4).mapNotNull { p ->
            val older = db.retrieval().facts(listOf(p.olderId)).firstOrNull() ?: return@mapNotNull null
            val newer = db.retrieval().facts(listOf(p.newerId)).firstOrNull() ?: return@mapNotNull null
            val od = (older.factDate ?: older.noteDate).take(10); val nd = (newer.factDate ?: newer.noteDate).take(10)
            "- On $od: ${older.summary.trimEnd('.')} [${citeFor(older)}]. CHANGED on $nd to: ${newer.summary.trimEnd('.')} [${citeFor(newer)}] — this is what is true now."
        }
        if (lines.isEmpty()) return emptyList<Citation>() to traceLines
        return extra to "CHANGES (from the user's notes; the newer statement replaces the older one):\n" + lines.joinToString("\n") + "\n" + traceLines
    }

    /** WHY (decision → recorded reason, consequences) and DONE (promise → the later note that did it) for cited facts. */
    private suspend fun traceLines(cites: List<Citation>, citedFacts: Set<Long>): String {
        val g = db.graph()
        val n = cites.filter { it.result.fact != null }.associate { it.result.fact!!.id to it.n }
        val out = mutableListOf<String>()
        for (c in cites) {
            val f = c.result.fact ?: continue
            when (f.type) {
                "Decision" -> {
                    val reason = g.factReason(f.id)?.takeIf { it.isNotBlank() }
                    val led = g.linksFrom(app.brain2.extract.Traces.LED_TO, f.id).mapNotNull { l -> db.retrieval().facts(listOf(l.toFactId)).firstOrNull()?.let { it.summary.trimEnd('.') + (n[it.id]?.let { k -> " [$k]" } ?: "") } }
                    if (reason != null || led.isNotEmpty()) out += "- WHY [${c.n}] ${f.summary.trimEnd('.')}" + (reason?.let { " — reason the user gave: \"$it\"" } ?: "") +
                        (if (led.isNotEmpty()) "; led to: ${led.joinToString("; ")}" else "")
                }
                "Commitment" -> g.linksTo(app.brain2.extract.Traces.FULFILS, f.id).firstOrNull()?.let { l ->
                    db.retrieval().facts(listOf(l.fromFactId)).firstOrNull()?.let { done ->
                        out += "- DONE [${c.n}] ${f.summary.trimEnd('.')} — done on ${(done.factDate ?: done.noteDate).take(10)}: ${done.summary.trimEnd('.')}" + (n[done.id]?.let { " [$it]" } ?: "")
                    }
                }
            }
        }
        // A cited fact that *completed* a promise ("Paid Priya back £40") — small models read it as still to do.
        for (c in cites) {
            val f = c.result.fact ?: continue
            g.linksFrom(app.brain2.extract.Traces.FULFILS, f.id).firstOrNull()?.let { l -> db.retrieval().facts(listOf(l.toFactId)).firstOrNull() }?.let { promise ->
                out += "- DONE [${c.n}] the promise \"${promise.summary.trimEnd('.')}\" is already done (${(f.factDate ?: f.noteDate).take(10)}): do not list it as something to do"
            }
        }
        // A raw chunk of a note that holds a fulfilled promise gets the DONE line too (the chunk itself carries no mark).
        val fulfilledFacts = runCatching { g.linkTargets(app.brain2.extract.Traces.FULFILS).map { it.factId } }.getOrDefault(emptyList())
        if (fulfilledFacts.isNotEmpty()) {
            val citedNotes = cites.filter { it.result.fact == null }.associate { it.result.noteId to it.n }
            db.retrieval().facts(fulfilledFacts).filter { it.noteId in citedNotes && it.id !in citedFacts }.forEach { f ->
                g.linksTo(app.brain2.extract.Traces.FULFILS, f.id).firstOrNull()?.let { l -> db.retrieval().facts(listOf(l.fromFactId)).firstOrNull() }?.let { done ->
                    out += "- DONE [${citedNotes[f.noteId]}] ${f.summary.trimEnd('.')} — already done on ${(done.factDate ?: done.noteDate).take(10)}: ${done.summary.trimEnd('.')}" +
                        (n[done.id]?.let { " [$it]" } ?: "")
                }
            }
        }
        return if (out.isEmpty()) "" else "TRACES (from the user's notes):\n" + out.take(6).joinToString("\n") + "\n"
    }

    /** design.md §7.4: dedupe by note, facts before chunks, ≤ 2 chunks per note, greedy within budget. */
    fun assemble(results: List<RankedResult>, budgetChars: Int = 5_000, peopleFirst: Boolean = false, startAt: Int = 1,
                 superseded: Map<Long, String> = emptyMap()): List<Citation> {
        val chunksPerNote = HashMap<Long, Int>()
        val seenQuotes = HashSet<String>()
        // Facts outrank raw chunks; within each group keep the ranker's order. For "Who is X?" the ranker's
        // order is stored as-is: the introducing note (often a raw chunk, oldest mention) must come first.
        val ordered = if (peopleFirst) results else results.filter { it.fact != null } + results.filter { it.chunk != null }
        val out = mutableListOf<Citation>(); var used = 0
        for (r in ordered) {
            val line = when {
                r.fact != null -> {
                    if (!seenQuotes.add(r.fact.quote.lowercase())) continue
                    val changed = superseded[r.fact.id]?.let { ", changed on $it" } ?: ""
                    "(${r.date ?: r.fact.noteDate}, ${r.fact.type}$changed) ${r.fact.summary} — \"${r.fact.quote}\""
                }
                r.chunk != null -> {
                    val c = chunksPerNote.merge(r.noteId, 1, Int::plus)!!
                    if (c > 2) continue
                    "(${r.chunk.noteDate}, note) \"${r.chunk.text.replace('\n', ' ').take(600)}\""
                }
                else -> continue
            }
            if (used + line.length > budgetChars) break
            used += line.length
            val n = startAt + out.size
            out += Citation(n, r, "[$n] $line")
        }
        return out
    }

    companion object {
        const val TAG = "Brain2Ask"

        /**
         * Parser terms the question actually contains: every non-stop word of a term must be a word of the question.
         * Asked for "2 to 6" keywords, the model padded "Who is Sam?" with "diary" and "identity", which outranked Sam's note.
         */
        fun grounded(terms: List<String>, question: String): List<String> {
            val words = question.lowercase().split(Regex("[^\\p{L}\\p{N}£]+")).toSet()
            return terms.map { it.trim() }.filter { t -> Lexical.keywords(t).let { ws -> ws.isNotEmpty() && ws.all { it in words } } }.distinct()
        }
        private val CITE = Regex("\\[(\\d{1,2})]")
        private val TODO = Regex("(?i)\\b(need to|needs to|have to|has to|should|must|still (owe|need|have)|you owe|is due|to do)\\b")
        private val FIND_MORE = Regex("^\\s*(?:i need|i'm looking for|looking for|do i (?:still )?have|have i got|can you find|get me|bring up|dig out|search for)\\b", RegexOption.IGNORE_CASE)
        private val FIND = Regex("^\\s*(find|show me|show|where'?s|where is|open|look up|pull up)\\b", RegexOption.IGNORE_CASE)
        /** Small models sometimes refuse in prose ("You do not have information…") instead of NOT_FOUND — B3 q20. */
        private val SOFT_REFUSAL = Regex("^(you do not have|you don't have|there is no information|no information|the sources do not|the sources don't|i (do not|don't|cannot|can't) find|i couldn't find|not mentioned)")
        private val TIME_WORDS = Regex("\\b(today|yesterday|week|month|year|january|february|march|april|may|june|july|august|september|october|november|december|monday|tuesday|wednesday|thursday|friday|saturday|sunday|last|since|before|after|ago|recently|spring|summer|autumn|winter|\\d{4})\\b")
    }
}
