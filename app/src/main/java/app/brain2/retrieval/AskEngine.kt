package app.brain2.retrieval

import android.util.Log
import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.ai.Source
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel
import app.brain2.core.privacy.Rehydrator
import java.time.LocalDate

/**
 * Answers a question in Ask. A question about the user's life goes to the memory library's agent ([agent]). A request
 * to find a stored note or document, a question about a pinned note, or any question when the agent can't run, is
 * answered from the notes: parse on the phone, find the pieces of notes that bear on it, redact and leak-check, answer
 * on the phone first, put names back, and keep only an answer that cites its sources.
 */
class AskEngine(private val db: Brain2Database, private val ai: AiClient, val ranker: HybridRanker, private val contextChars: () -> Int = { 5_000 },
                /** The memory agent, for questions about the user's life; null answers everything from the notes. */
                private val agent: AskAgent? = null) {
    /** The on-device parse of the last question (intent + entities + time range). */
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
        return Query(question, p?.entities.orEmpty(), p?.keywords.orEmpty(), start, end, p?.intent)
    }

    /**
     * [history]: the last exchanges (question, answer), so a follow-up ("and what about her?") is searched with what came
     * before. [focus]: a note the user pinned; its text comes first in the sources.
     */
    suspend fun ask(question: String, today: LocalDate = LocalDate.now(), onParsed: (Query) -> Unit = {},
                    history: List<Pair<String, String>> = emptyList(), focus: Focus? = null): AskOutcome =
        askInternal(question, today, onParsed, history, focus).also { o ->
            val head = when (o) {
                is AskOutcome.Answer -> "ANSWER[${o.source}] cited=${o.cited} ${o.text}"
                is AskOutcome.NotFound -> "NOT_FOUND"; is AskOutcome.Found -> "FOUND"; is AskOutcome.Documents -> "DOCS ${o.query.types}${o.query.kinds} about=${o.query.about} ${o.query.from}..${o.query.to} → ${o.docs.map { it.noteId }}"; is AskOutcome.Blocked -> "BLOCKED ${o.reasons}"; is AskOutcome.Failed -> "FAILED ${o.message}"
            }
            Log.i(TAG, "Q: $question | $head | sources=${o.citations.map { "${it.n}:n${it.result.noteId}${it.result.trace.ranks}" }} | ${o.timings}")
        }

    private suspend fun askInternal(question: String, today: LocalDate, onParsed: (Query) -> Unit = {},
                                    history: List<Pair<String, String>> = emptyList(), focus: Focus? = null): AskOutcome {
        val t = LinkedHashMap<String, Long>()
        var t0 = System.currentTimeMillis()
        val pinned = if (focus == null) emptyList() else pinnedResults(focus)
        // Typed retrieval: a request to find a stored item of a known type ("the receipt for the kettle", "my blood
        // test letter") filters on type and date, then ranks within — no model call, nothing leaves the phone.
        DocQuery.parse(question, today)?.takeIf { FIND.containsMatchIn(question) || FIND_MORE.containsMatchIn(question) }?.let { dq ->
            val ranked = runCatching { ranker.rank(Query(question, keywords = dq.about), k = 20, today = today) }.getOrDefault(emptyList()).map { it.noteId }.distinct()
            val docs = DocFinder(db).find(dq, ranked)
            t["docs"] = System.currentTimeMillis() - t0
            return AskOutcome.Documents(dq, docs, emptyList(), t)
        }
        // A follow-up leans on the last question: "what about her?" is searched as "Who is Priya? what about her?".
        val follow = history.lastOrNull()?.takeIf { focus == null && FollowUp.isFollowUp(question) }
        // Memory questions go to the memory library's agent (not for a pinned note or a request to find a note). If it
        // can't run, or finds nothing, the notes answer instead.
        if (focus == null && !FIND.containsMatchIn(question)) agent?.let { a ->
            val reply = try {
                a.ask(question)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "memory agent failed; answering from the notes instead", e)
                null
            }
            t["agent"] = System.currentTimeMillis() - t0
            // An answer that found nothing ("I don't have that") falls through to the notes: the cloud agent never sees
            // health notes, and the phone's small model can miss what memory gave it.
            if (reply != null && declined(reply.text)) Log.i(TAG, "memory agent found nothing; answering from the notes instead")
            else if (reply != null) return AskOutcome.Answer(reply.text, if (reply.onPhone) Source.ON_DEVICE else Source.IN_CLOUD, emptyList(), emptySet(),
                t, 0, traceId = reply.traceId, calls = reply.calls, seconds = reply.seconds)
            t0 = System.currentTimeMillis()
        }
        val q = parse(question, today).let { pq ->
            if (follow == null) pq else pq.copy(text = follow.first + " " + question, keywords = (pq.keywords + Lexical.keywords(follow.first)).distinct())
        }; t["parse"] = System.currentTimeMillis() - t0
        lastQuery = q
        onParsed(q)
        t0 = System.currentTimeMillis()
        val pinnedRefs = pinned.map { it.ref }.toSet()
        val results = pinned + ranker.rank(q, k = 12, today = today).filterNot { it.ref in pinnedRefs }; t["retrieve"] = System.currentTimeMillis() - t0
        val citations = assemble(results, budgetChars = contextChars())
        if (citations.isEmpty()) return AskOutcome.NotFound(emptyList(), t)
        if (FIND.containsMatchIn(question)) {
            // One result per note, best first: the user wants the note itself (e.g. the receipt photo).
            return AskOutcome.Found(citations.distinctBy { it.result.noteId }.take(5), t)
        }

        val sources = citations.joinToString("\n") { it.line }
        val scope = app.brain2.core.privacy.CloudScope.current()
        val prompt = AskPrompts.answer(today.toString(), question, sources,
            context = buildString {
                focus?.let { f -> append("The user is asking about this note: ${f.label}. The first sources are from it.\n") }
                if (history.isNotEmpty()) {
                    append("Earlier in this conversation:\n")
                    history.takeLast(2).forEach { (hq, ha) -> append("User: $hq\nBrain2: ${CITE.replace(ha, "").take(300)}\n") }
                }
            })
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
            db.ledger().fail(ledgerId, ai.cloudModel)
            return AskOutcome.Failed(e.failure.name.lowercase().replace('_', ' '), citations, t)
        }
        t["answer"] = System.currentTimeMillis() - t0
        if (r.source == Source.IN_CLOUD) db.ledger().finalize(ledgerId, "sent", sealed.text, r.value.length, ai.cloudModel)
        else db.ledger().finalize(ledgerId, "on_device", "", r.value.length, ai.onDeviceModelName())   // nothing left the phone

        val raw = r.value.trim()
        // A reply that found nothing is shown as "not found" and is not saved, so it can't be repeated later as if it
        // were what Brain2 knows.
        if (declined(raw)) return AskOutcome.NotFound(citations, t)
        // Normalise "[1, 7]" / "[1,7]" → "[1][7]" so every citation is parsed and tappable.
        // Memory's own marker for a corrected message must never reach the user, whatever the model copied.
        val text = Rehydrator.apply(raw, sealed.map).replace(OUT_OF_DATE, "")
            .replace(Regex("\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})+)]")) { m -> m.groupValues[1].split(',').joinToString("") { "[${it.trim()}]" } }
        val valid = citations.map { it.n }.toSet()
        val cited = CITE.findAll(text).map { it.groupValues[1].toInt() }.filter { it in valid }.toSet()
        // An answer without a single valid citation is not grounded in the notes (R7.3): show the refusal instead.
        if (cited.isEmpty()) return AskOutcome.NotFound(citations, t)
        val clean = BRACKET.replace(text) { m ->
            // Keep "[n]" for a real source; drop anything else in brackets, including stray prompt tags such as
            // "[known_facts]" that the model echoed, and citations to sources that were not given.
            val n = m.groupValues[1].trim().toIntOrNull()
            if (n != null && n in valid) "[$n]" else ""
        }.replace(Regex("\\s{2,}"), " ").trim()
        if (clean.isBlank()) return AskOutcome.NotFound(citations, t)
        val evidence = citations.associate { c -> c.n to c.line }
        return AskOutcome.Answer(clean, r.source, citations, cited, t, sealed.map.size, Verifier.check(clean, evidence))
    }

    /** A pinned note's pieces, first in the sources. */
    private suspend fun pinnedResults(f: Focus): List<RankedResult> {
        if (f.noteIds.isEmpty()) return emptyList()
        val trace = RetrievalTrace(mapOf("pinned" to 0), 1.0)
        return db.retrieval().chunksForNotes(f.noteIds)
            .map { RankedResult(SourceRef(SourceRef.Kind.CHUNK, it.id), it.noteId, runCatching { LocalDate.parse(it.noteDate.take(10)) }.getOrNull(), it, trace) }.take(16)
    }

    /** Numbers the sources for the prompt: best first, at most two pieces per note, as many as fit in [budgetChars]. */
    fun assemble(results: List<RankedResult>, budgetChars: Int = 5_000, startAt: Int = 1): List<Citation> {
        val perNote = HashMap<Long, Int>()
        val out = mutableListOf<Citation>(); var used = 0
        for (r in results) {
            if (perNote.merge(r.noteId, 1, Int::plus)!! > 2) continue
            val line = "(${r.chunk.noteDate}, note) \"${r.chunk.text.replace('\n', ' ').take(600)}\""
            if (used + line.length > budgetChars) break
            used += line.length
            val n = startAt + out.size
            out += Citation(n, r, "[$n] $line")
        }
        return out
    }

    companion object {
        const val TAG = "Brain2Ask"
        private val CITE = Regex("\\[(\\d{1,2})]")
        /** Any bracketed run on one line; the answer keeps only those that cite a source number that exists. */
        private val OUT_OF_DATE = Regex("\\s*\\[out of date:[^\\]\\n]*]")
        private val BRACKET = Regex("\\[([^\\]\\n]{1,40})]")
        private val FIND_MORE = Regex("^\\s*(?:i need|i'm looking for|looking for|do i (?:still )?have|have i got|can you find|get me|bring up|dig out|search for)\\b", RegexOption.IGNORE_CASE)
        private val FIND = Regex("^\\s*(find|show me|show|where'?s|where is|open|look up|pull up)\\b", RegexOption.IGNORE_CASE)
        /**
         * Returns true if a model's reply found nothing: empty, NOT_FOUND, or a refusal in prose such as "I don't have
         * that in my memory." (small models write these instead of NOT_FOUND; the memory agent's come from the
         * library's prompts). Ask then searches the notes, or says it couldn't find it.
         */
        internal fun declined(reply: String): Boolean {
            val r = reply.trim().lowercase()
            val first = r.split(Regex("(?<=[.!?])\\s")).first()
            return r.isEmpty() || AskPrompts.NOT_FOUND.lowercase() in r || SOFT_REFUSAL.containsMatchIn(r) || DONT_KNOW.containsMatchIn(first)
        }
        // A first sentence saying it doesn't have, know or remember it: "I don't have that in my memory."
        private val DONT_KNOW = Regex("^(?:(?:i'm |i am )?sorry,? )?(?:i (?:do not|don't|can't|cannot|couldn't|could not) (?:have|remember|recall|know|find|see)\\b" +
            "|there(?:'s| is) no (?:record|note|information))|\\bin my memory\\b")
        private val SOFT_REFUSAL = Regex("^(you do not have|you don't have|i (do not|don't) have (the |any |enough |that )?information|i have no information|i (do not|don't) know|there is no information|no information|the sources do not|the sources don't|i (do not|don't|cannot|can't) find|i couldn't find|not mentioned)")
        private val TIME_WORDS = Regex("\\b(today|yesterday|week|month|year|january|february|march|april|may|june|july|august|september|october|november|december|monday|tuesday|wednesday|thursday|friday|saturday|sunday|last|since|before|after|ago|recently|spring|summer|autumn|winter|\\d{4})\\b")
    }
}

/** "And what about her?", "why?", "when was that?": a question that only makes sense after the one before. */
object FollowUp {
    private val PRONOUN = Regex("\\b(?:he|she|they|him|her|them|his|hers|their|it|its|that|this|those|these|there|then)\\b", RegexOption.IGNORE_CASE)
    private val LEAD = Regex("^(?:and|but|so|also|what about|how about|why|when|where|who else|anything else|more)\\b", RegexOption.IGNORE_CASE)
    fun isFollowUp(q: String): Boolean {
        val w = q.trim().split(Regex("\\s+")).size
        return w <= 3 || LEAD.containsMatchIn(q.trim()) || (w <= 9 && PRONOUN.containsMatchIn(q))
    }
}
