package app.nodel.retrieval

import android.util.Log
import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiException
import app.nodel.core.ai.Source
import app.nodel.core.data.NodelDatabase
import java.time.LocalDate

/**
 * Answers a question in Ask from what the user wrote: parse it on the phone, find the pieces of notes that bear on it
 * (by meaning and by words, plus the people memory's graph links to the people it names) and what they told Nodel in
 * the chat about it, and keep only an answer that cites those sources. A request to find a stored note or document
 * returns the notes themselves.
 *
 * Before December 2026 the memory library's agent answered first. On the phone it runs without tools, so it saw
 * neither the notes nor the graph's facts, and answered from the chat alone; now the chat's statements are sources here.
 */
class AskEngine(private val db: NodelDatabase, private val ai: AiClient, val ranker: HybridRanker, private val contextChars: () -> Int = { 5_000 },
                /** The people memory links to the people a question names (e.g. Rosa for "Daniel's sister"); searched too. */
                private val linkedPeople: (suspend (String) -> List<String>)? = null,
                /** What the user told Nodel in the chat that bears on a question ("My sister Anna lives in Melbourne"). */
                private val toldInChat: (suspend (String) -> List<ToldInChat>)? = null) {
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
     * before. [focus]: a note the user pinned; its text comes first in the sources. [quoteOnly]: answer only with the
     * user's own sentence when d1 is sure one answers, never with LFM3's wording; otherwise not found. [avoid] and
     * [avoidText]: the note pieces and the words of an answer the user said was wrong, left out when Ask looks again.
     */
    suspend fun ask(question: String, today: LocalDate = LocalDate.now(), onParsed: (Query) -> Unit = {},
                    history: List<Pair<String, String>> = emptyList(), focus: Focus? = null, quoteOnly: Boolean = false,
                    avoid: Set<Long> = emptySet(), avoidText: String? = null): AskOutcome =
        askInternal(question, today, onParsed, history, focus, quoteOnly, avoid, avoidText).also { o ->
            val head = when (o) {
                is AskOutcome.Answer -> "ANSWER[${o.source}] cited=${o.cited} ${o.text}"
                is AskOutcome.NotFound -> "NOT_FOUND"; is AskOutcome.Found -> "FOUND"; is AskOutcome.Documents -> "DOCS ${o.query.types}${o.query.kinds} about=${o.query.about} ${o.query.from}..${o.query.to} → ${o.docs.map { it.noteId }}"; is AskOutcome.Failed -> "FAILED ${o.message}"
            }
            Log.i(TAG, "Q: $question | $head | sources=${o.citations.map { "${it.n}:n${it.result.noteId}${it.result.trace.ranks}" }} | ${o.timings}")
        }

    private suspend fun askInternal(question: String, today: LocalDate, onParsed: (Query) -> Unit = {},
                                    history: List<Pair<String, String>> = emptyList(), focus: Focus? = null, quoteOnly: Boolean = false,
                                    avoid: Set<Long> = emptySet(), avoidText: String? = null): AskOutcome {
        val t = LinkedHashMap<String, Long>()
        var t0 = System.currentTimeMillis()
        val pinned = if (focus == null) emptyList() else pinnedResults(focus)
        // Typed retrieval: a request to find a stored item of a known type ("the receipt for the kettle", "my blood
        // test letter") filters on type and date, then ranks within — no model call, nothing leaves the phone.
        DocQuery.parse(question, today)?.takeIf { !quoteOnly && (FIND.containsMatchIn(question) || FIND_MORE.containsMatchIn(question)) }?.let { dq ->
            val ranked = runCatching { ranker.rank(Query(question, keywords = dq.about), k = 20, today = today) }.getOrDefault(emptyList()).map { it.noteId }.distinct()
            val docs = DocFinder(db).find(dq, ranked)
            t["docs"] = System.currentTimeMillis() - t0
            // None stored: the notes may still say ("Where's my passport?" → "in the blue folder in the desk drawer").
            if (docs.isNotEmpty()) return AskOutcome.Documents(dq, docs, emptyList(), t)
        }
        // A follow-up leans on the last question: "what about her?" is searched as "Who is Priya? what about her?".
        val follow = history.lastOrNull()?.takeIf { focus == null && FollowUp.isFollowUp(question) }
        // LFM3 reading the question (5–7 s) matters for its dates ("in September", "last week"): the search already uses
        // every word of the question. A question without a time word skips it.
        // A month the question names ("in October") is read by a rule: LFM3 once took it for a range around today.
        val read = monthRange(question, today)?.let { (from, to) -> Query(question, start = from, end = to) }
            ?: if (TIME_WORDS.containsMatchIn(question.lowercase())) parse(question, today) else Query(question)
        val parsed = read.let { pq ->
            if (follow == null) pq else pq.copy(text = follow.first + " " + question, keywords = (pq.keywords + Lexical.keywords(follow.first)).distinct())
        }; t["parse"] = System.currentTimeMillis() - t0
        lastQuery = parsed
        if (parsed.start != null || parsed.end != null) Log.i(TAG, "dates for \"$question\": ${parsed.start}..${parsed.end} " +
            "(${if (monthRange(question, today) != null) "a month, by rule" else "read by LFM3"}); only notes in them are searched")
        onParsed(parsed)
        // The graph finds the way, the notes give the answer: "Daniel's sister" is searched with Rosa's name too.
        t0 = System.currentTimeMillis()
        val linked = if (focus != null || linkedPeople == null) emptyList() else try { linkedPeople.invoke(question) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "graph links failed", e); emptyList() }
        if (linked.isNotEmpty()) { t["graph"] = System.currentTimeMillis() - t0; Log.i(TAG, "linked in memory: $linked") }
        val q = if (linked.isEmpty()) parsed else parsed.copy(keywords = (parsed.keywords + linked).distinct())
        t0 = System.currentTimeMillis()
        val pinnedRefs = pinned.map { it.ref }.toSet()
        // [avoid]: the note pieces an answer the user said was wrong came from (ChatViewModel.revisit), left out.
        val results = (pinned + ranker.rank(q, k = 12, today = today).filterNot { it.ref in pinnedRefs }).filterNot { it.ref.id in avoid }
        t["retrieve"] = System.currentTimeMillis() - t0
        val fromNotes = assemble(results, budgetChars = contextChars())
        // Then what the user said in the chat, numbered after the notes: memory learned it, but no note holds it.
        val told = if (focus != null || FIND.containsMatchIn(question) || toldInChat == null) emptyList() else try { toldInChat.invoke(question) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "chat statements failed", e); emptyList() }
        val citations = fromNotes + told.mapIndexed { i, x -> chatCitation(fromNotes.size + i + 1, i, x) }
        if (citations.isEmpty()) return AskOutcome.NotFound(emptyList(), t)
        // "Where's my passport?" about something not stored as a document is a question the notes answer ("in the blue
        // folder"); "find" and "show" want the note itself.
        if (!quoteOnly && FIND.containsMatchIn(question) && !WHERE.containsMatchIn(question)) {
            // One result per note, best first: the user wants the note itself (e.g. the receipt photo).
            return AskOutcome.Found(citations.distinctBy { it.result.noteId }.take(5), t)
        }

        // The user's own sentence, when d1 is sure one answers: a quote can't turn round who did what, as LFM3's
        // rewording did in about half its answers on Maya's notes (bench/results/memory/notes-answers.md).
        t0 = System.currentTimeMillis()
        quote(question, citations)?.let { (n, text) ->
            t["quote"] = System.currentTimeMillis() - t0
            // The sentence the user said was the wrong answer isn't quoted again.
            if (givesReason(question, text) && (avoidText == null || !app.nodel.chat.AnswerVerdicts.same(text, avoidText))) {
                Log.i(TAG, "quoted [$n]: $text")
                return AskOutcome.Answer(text, app.nodel.core.ai.Source.ON_DEVICE, citations, setOf(n), t,
                    Verifier.check(text, citations.associate { c -> c.n to c.line }))
            }
        }
        if (quoteOnly) return AskOutcome.NotFound(citations, t)

        val sources = citations.joinToString("\n") { it.line }
        val context = buildString {
                focus?.let { f -> append("The user is asking about this note: ${f.label}. The first sources are from it.\n") }
                // The graph's link, as a pointer only, when the question names someone through another ("Daniel's
                // sister"): the 1.7B model found "Rosa's number" and still answered that no source gives "Daniel's
                // sister's" number. Without such a word it misled ("Priya's surname is Rosa").
                if (linked.isNotEmpty() && RELATION_ASKED.containsMatchIn(question.lowercase())) append("Memory links the people in the question to: ${linked.joinToString()}. " +
                    "(A link only says they are connected; the sources say how.)\n\n")
                // Only a follow-up gets the conversation before it: otherwise the last answers are noise to a small model.
                if (follow != null && history.isNotEmpty()) {
                    append("Earlier in this conversation:\n")
                    history.takeLast(2).forEach { (hq, ha) -> append("User: $hq\nNodel: ${CITE.replace(ha, "").take(300)}\n") }
                }
            }
        val prompt = AskPrompts.answer(today.toString(), question, sources, context = context)
        t0 = System.currentTimeMillis()
        // An engine hiccup (it stopped answering, or ran past its time while memory was learning) gets one more try.
        val r = try { ai.answer(prompt) } catch (e: AiException) {
            if (e.failure != app.nodel.core.ai.AiFailure.OTHER) return AskOutcome.Failed(e.failure.name.lowercase().replace('_', ' '), citations, t)
            Log.w(TAG, "answer failed once; trying again", e)
            try { ai.answer(prompt) } catch (e2: AiException) { return AskOutcome.Failed(e2.failure.name.lowercase().replace('_', ' '), citations, t) }
        }
        t["answer"] = System.currentTimeMillis() - t0
        recorder?.invoke(question, prompt, r.value)

        val raw = r.value.trim().let { withoutStrayNotFound(it) ?: it }
        // A reply that found nothing is shown as "not found" and is not saved, so it can't be repeated later as if it
        // were what Nodel knows.
        if (declined(raw)) { Log.i(TAG, "not found; the model wrote: ${raw.take(300)}"); return AskOutcome.NotFound(citations, t) }
        // Normalise "[1, 7]" / "[1,7]" → "[1][7]" so every citation is parsed and tappable.
        // Memory's own marker for a corrected message must never reach the user, whatever the model copied.
        val text = raw.replace(OUT_OF_DATE, "")
            .replace(Regex("\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})+)]")) { m -> m.groupValues[1].split(',').joinToString("") { "[${it.trim()}]" } }
        val valid = citations.map { it.n }.toSet()
        val cited = CITE.findAll(text).map { it.groupValues[1].toInt() }.filter { it in valid }.toSet()
        // An answer without a single valid citation is not grounded in the notes (R7.3): show the refusal instead.
        if (cited.isEmpty()) { Log.i(TAG, "no source cited; the model wrote: ${raw.take(300)}"); return AskOutcome.NotFound(citations, t) }
        // "Why did Priya and Sam break up?" answered with what the notes do say ("she asked you not to tell anyone") is
        // no answer: a "why" question needs a reason in the reply.
        if (!givesReason(question, text)) { Log.i(TAG, "no reason given; the model wrote: ${raw.take(300)}"); return AskOutcome.NotFound(citations, t) }
        val clean = BRACKET.replace(text) { m ->
            // Keep "[n]" for a real source; drop anything else in brackets, including stray prompt tags such as
            // "[known_facts]" that the model echoed, and citations to sources that were not given.
            val n = m.groupValues[1].trim().toIntOrNull()
            if (n != null && n in valid) "[$n]" else ""
        }.replace(Regex("\\s{2,}"), " ").trim().let(::tidy)
        if (clean.isBlank()) return AskOutcome.NotFound(citations, t)
        val evidence = citations.associate { c -> c.n to c.line }
        // A sentence that names someone or something its own cited notes don't is not grounded: it is left out, and
        // with nothing left the notes don't say ("Priya's surname is Maya [8]": note 8 is about the Kemp Town flat).
        val unnamed = Verifier.unnamed(clean, evidence, allowed = question + "\n" + context)
        if (unnamed.isNotEmpty()) Log.i(TAG, "left out, names not in their notes: ${unnamed.joinToString { "${it.second} in \"${it.first.take(80)}\"" }}")
        // LFM3 answers, then often adds on what another note says with "also", joined by a link the notes don't make ("This
        // also made you feel lighter"): such a sentence is left out, unless the question asks two things (it may answer the
        // second: "…and what do I want to ask?"). Which sentence came first is read before the name check leaves any out:
        // read after, "You also bought a thank-you book…" became the first and stayed.
        val addOns = if (app.nodel.agent.Parts.asksTwo(question)) emptyList() else Verifier.addOns(clean)
        if (addOns.isNotEmpty()) Log.i(TAG, "left out, added on: ${addOns.joinToString { "\"${it.take(80)}\"" }}")
        val answer = if (unnamed.isEmpty() && addOns.isEmpty()) clean
            else Verifier.sentences(clean).filter { s -> unnamed.none { it.first == s } && s !in addOns }.joinToString(" ").trim()
        if (answer.isBlank() || CITE.findAll(answer).none()) return AskOutcome.NotFound(citations, t)
        return AskOutcome.Answer(answer, r.source, citations, cited, t, Verifier.check(answer, evidence))
    }

    // A chat statement as source [n]: it has no note, so its note id is CHAT_SOURCE and tapping it shows its words only.
    private fun chatCitation(n: Int, i: Int, x: ToldInChat): Citation {
        val day = x.date?.toString().orEmpty()
        val r = RankedResult(SourceRef(SourceRef.Kind.CHUNK, -(i + 1L)), CHAT_SOURCE, x.date, app.nodel.core.data.ChunkSource(-(i + 1L), CHAT_SOURCE, x.text, day),
            RetrievalTrace(mapOf(CHAT to i + 1), 0.0))
        return Citation(n, r, "[$n] (${day.ifEmpty { "earlier" }}, told in the chat) \"${x.text.replace('\n', ' ').take(400)}\"")
    }

    /** A pinned note's pieces, first in the sources. */
    private suspend fun pinnedResults(f: Focus): List<RankedResult> {
        if (f.noteIds.isEmpty()) return emptyList()
        val trace = RetrievalTrace(mapOf("pinned" to 0), 1.0)
        return db.retrieval().chunksForNotes(f.noteIds)
            .map { RankedResult(SourceRef(SourceRef.Kind.CHUNK, it.id), it.noteId, runCatching { LocalDate.parse(it.noteDate.take(10)) }.getOrNull(), it, trace) }.take(16)
    }

    /** Numbers the sources for the prompt: best first, at most two pieces per note, as many as fit in [budgetChars]. */
    // The sentence of [citations] that answers [question], when d1 is sure: its source number and the sentence, quoted
    // and said to the user ("you"). Null without d1, when no sentence shares a word with the question, or when d1 isn't
    // sure (below [QUOTE_SURE]) or says none does.
    private suspend fun quote(question: String, citations: List<Citation>): Pair<Int, String>? {
        if (!ai.decider.isInstalled()) return null
        val offered = candidates(question, citations.map { it.n to it.result.chunk.text })
        if (offered.isEmpty()) return null
        val options = offered.withIndex().associate { (i, c) -> "s$i" to c.second.take(300) } + ("none" to "None of these sentences answers the question.")
        val p = try { ai.decider.choose("Question: $question", QUOTE_QUESTION, options) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "d1 couldn't choose a sentence", e); return null }
        val best = p.maxByOrNull { it.value } ?: return null
        Log.i(TAG, "quote: ${best.key} %.2f of ${offered.size}".format(best.value))
        if (best.key == "none" || best.value < QUOTE_SURE) return null
        val (n, sentence) = offered[best.key.drop(1).toInt()]
        return n to "“${app.nodel.agent.AgentReplyModel.toYou(sentence.trim()).replaceFirstChar(Char::uppercaseChar)}” [$n]"
    }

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
        /**
         * Called with each question, the prompt LFM3 was given (the numbered sources included) and its raw answer, for
         * benchmarks that study the answers (`--es spike notes`); null in the app.
         */
        @Volatile var recorder: ((question: String, prompt: String, answer: String) -> Unit)? = null

        // d1's probability above which its sentence is quoted. Chosen on 33 questions about Maya's notes: at 0.7 or
        // more, the sentence held the answer in 10 of 11.
        private const val QUOTE_SURE = 0.7
        private const val QUOTE_QUESTION = "Which sentence from the user's notes answers the question?"
        private val QUOTE_STOP = setOf("the", "and", "you", "your", "what", "when", "where", "who", "whom", "which", "how", "why", "did",
            "does", "for", "with", "about", "this", "that", "there", "have", "has", "had", "will", "would", "can", "could", "should", "been",
            "from", "was", "were", "are", "its", "into", "after", "before", "then", "than", "she", "her", "his", "him", "they", "them")

        /**
         * The sentences of [sources] that share a word with [question], most shared words first, at most [most]: each
         * with its source number. A sentence that leans on the one before ("He asked me to come up…") comes with it.
         *
         * @param sources Each source's number and text, e.g. (1, "Tom says the opening is confirmed. He asked me…").
         */
        internal fun candidates(question: String, sources: List<Pair<Int, String>>, most: Int = 12): List<Pair<Int, String>> {
            val asked = stems(question)
            val all = sources.flatMap { (n, text) ->
                val ss = sentences(text)
                ss.mapIndexed { i, s -> n to (if (i > 0 && LEANS.containsMatchIn(s)) ss[i - 1] + " " + s else s) }
            }
            return all.map { it to (stems(it.second) intersect asked).size }.filter { it.second > 0 }
                .sortedByDescending { it.second }.take(most).map { it.first }
        }

        // A note's sentences: not after a title or an initial ("Dr. Okafor"); a voice note without stops is one sentence.
        internal fun sentences(text: String): List<String> =
            text.trim().split(Regex("(?<!\\b(?:Dr|Mr|Mrs|Ms|Miss|Prof|[A-Z])\\.)(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }

        // A sentence that leans on the one before for who did it: "He asked me…", and one with no subject that did something
        // to the writer ("Told me to take the rest of the week", after "Tom was really kind about Wednesday."): its doer
        // can't be the writer, so it is in the sentence before.
        private val LEANS = Regex("^(?:he|she|they|it|his|her|their)\\b|^(?:[a-z]+ed|told|gave|sent|lent|took|made|got|brought|bought|left|kept|paid|rang|showed) me\\b",
            RegexOption.IGNORE_CASE)

        // The words that say what a sentence is about, each word's forms as one: the ending off, then a doubled last letter
        // and a last "e" ("messaged" and "message" are "messag", "called" and "call" "cal", "cancelled" and "cancel"
        // "cancel"). Without the last two, "Messaged Tom…" shared no word with "Who did I message…?" and wasn't offered.
        internal fun stems(text: String): Set<String> = Regex("[a-z0-9']+").findAll(text.lowercase().replace('’', '\'')).map { it.value.trim('\'') }
            .filter { it.length > 2 && it !in QUOTE_STOP }.map(::stem).toSet()

        private fun stem(word: String): String {
            val w = word.removeSuffix("'s")
            val cut = w.replace(Regex("(?:ing|ed|es|s)$"), "").takeIf { it.length >= 3 } ?: w
            return cut.replace(Regex("([b-df-hj-np-tv-z])\\1$"), "$1").let { if (it.length > 3) it.removeSuffix("e") else it }
        }

        /**
         * Removes what a small model adds after its answer: a sentence quoting a source ("[5] states \"Rosa's number
         * is…\"", "Source [2] says…") and a trailing run of bare citations ("… split with Priya [8]. [1] [4] [5]").
         * The answer itself, with its citations, is kept.
         */
        /**
         * A cited answer followed by a stray NOT_FOUND ("You paid Rosa £150 [2]. … NOT_FOUND"), as LFM3 on the phone writes
         * at times: the answer without the word. Null when the reply opens with NOT_FOUND, cites nothing before it, or
         * reasons its way to nothing ("Therefore, no source provides Daniel's sister's number. NOT_FOUND").
         */
        /**
         * The days a question's month covers: "What happened with the Kemp Town flat in October?" asked on 7 December 2026
         * is 1–31 October 2026 (the latest October that has begun), "in May 2025" is May 2025, "since September" is
         * 1 September to [today].
         *
         * @return The first and last day; null if the question names no month as a time.
         */
        /**
         * Whether [answer] gives a reason when [question] asks why. LFM3 answered "Why did Priya and Sam break up?" with
         * what the notes say around it ("She asked you not to tell anyone"), citing a source, though no note says why.
         * Every right answer to a "why" question on Maya's notes said "because" (or "so", "since"…).
         *
         * @return True for a question that doesn't ask why, or an answer with a reason word; false otherwise.
         */
        internal fun givesReason(question: String, answer: String): Boolean =
            !WHY.containsMatchIn(question.lowercase()) || REASON.containsMatchIn(answer.lowercase().replace('’', '\''))
        private val WHY = Regex("^\\s*(?:why|how come|what made me|for what reason)\\b")
        private val REASON = Regex("\\b(?:because|since|as|so|so that|due to|owing to|reasons?|in order to|to avoid|to save|to stay|that's why|after|caused)\\b")

        internal fun monthRange(question: String, today: LocalDate): Pair<LocalDate, LocalDate>? {
            val m = MONTH.find(question.lowercase().replace('’', '\'')) ?: return null
            val month = MONTHS.indexOf(m.groupValues[2]) + 1
            val year = m.groupValues[3].toIntOrNull() ?: if (month <= today.monthValue) today.year else today.year - 1
            val first = LocalDate.of(year, month, 1)
            return if (m.groupValues[1] == "since") first to today else first to first.withDayOfMonth(first.lengthOfMonth())
        }
        // A question that names someone through another person: "Daniel's sister", "my boss's partner".
        private val RELATION_ASKED = Regex("\\b(?:sisters?|brothers?|siblings?|mum|mom|mother|dad|father|parents?|wife|husband|partner|" +
            "girlfriend|boyfriend|sons?|daughters?|aunt|uncle|cousin|niece|nephew|friends?|boss|manager|colleague|flatmate|housemate|" +
            "landlord|landlady|neighbou?r)\\b")
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
            "november", "december")
        // "in October", "during May 2025", "since September": a month the user means as a time (not "May I…").
        private val MONTH = Regex("\\b(in|during|of|since|early|late|mid|back in)\\s+(${MONTHS.joinToString("|")})(?:\\s+(\\d{4}))?\\b")

        internal fun withoutStrayNotFound(reply: String): String? {
            val i = reply.indexOf(AskPrompts.NOT_FOUND).takeIf { it > 0 } ?: return null
            val before = reply.substring(0, i).trim()
            return before.takeIf { CITE.containsMatchIn(it) && !NEGATIVE.containsMatchIn(it.lowercase().replace('’', '\'')) && !declined(it) }
        }
        // A reply that reasons its way to "nothing": "…does not give a separate number. Therefore, no source provides…".
        private val NEGATIVE = Regex("\\bno source|\\bnone of the sources|\\bsources? (?:do|does) not\\b|\\b(?:does|do) not (?:give|say|state|mention|provide)|" +
            "\\bnot (?:given|stated|mentioned|provided)\\b|\\bthere is no\\b|\\bcannot be (?:found|answered)")

        /**
         * The answer without what LFM3 adds around it: a later sentence that quotes a source ("[5] states…"), a closing
         * "No other source gives…", citations standing alone at the end; an answer that opens by pointing at its source
         * ("[5] states Rosa's number is…") starts with what it says, the citation after it.
         *
         * @return E.g. "Rosa's number is 07700 900123 [5]." for "[5] states Rosa's number is 07700 900123. No other source
         *   gives it."
         */
        internal fun tidy(answer: String): String {
            val a = POINTING.find(answer)?.let { m ->
                val rest = answer.substring(m.range.last + 1).replaceFirstChar { it.uppercaseChar() }
                val end = Regex("[.!?](?=\\s|$)").find(rest)?.range?.first ?: rest.length
                if (CITE.containsMatchIn(rest.substring(0, end))) rest else rest.substring(0, end) + " " + m.groupValues[1] + rest.substring(end)
            } ?: answer
            val cut = listOfNotNull(QUOTING.find(a), NOTHING_MORE.find(a)).map { it.range.first }.filter { it > 0 }.minOrNull() ?: a.length
            return a.substring(0, cut).replace(TRAILING_CITES, "").trim()
        }
        // An answer that opens by pointing at its source: "[5] states that…", "Source [2] says…".
        private val POINTING = Regex("^(?:Source |source )?(\\[\\d{1,2}](?:\\s*\\[\\d{1,2}])*)\\s*(?:states|says|mentions|notes|shows|writes|reads)(?: that)?\\s+")
        // A closing sentence about the other sources: "No other source gives Daniel's sister's phone number."
        private val NOTHING_MORE = Regex("(?<=[.!?])\\s+(?:No other source|None of the other sources|The other sources)\\b")
        // A sentence that starts by pointing at a source: "[5] states", "[3] mentions", "Source [2] says", "[1] \"…".
        private val QUOTING = Regex("(?<=[.!?])\\s+(?:Source |source )?\\[\\d{1,2}](?:\\s*\\[\\d{1,2}])*\\s*(?:states|says|mentions|notes|shows|writes|reads|also|\"|“)")
        // Citations after the last full stop, standing alone: "… [8]. [1] [4] [5]".
        private val TRAILING_CITES = Regex("(?<=[.!?])(?:\\s*\\[\\d{1,2}])+\\s*$")

        const val TAG = "NodelAsk"
        /** The note id of a source that is something the user said in the chat, not a note. */
        const val CHAT_SOURCE = -1L
        /** The signal name of a chat statement in a source's trace. */
        const val CHAT = "chat"
        private val CITE = Regex("\\[(\\d{1,2})]")
        /** Any bracketed run on one line; the answer keeps only those that cite a source number that exists. */
        private val OUT_OF_DATE = Regex("\\s*\\[out of date:[^\\]\\n]*]")
        private val BRACKET = Regex("\\[([^\\]\\n]{1,40})]")
        private val FIND_MORE = Regex("^\\s*(?:i need|i'm looking for|looking for|do i (?:still )?have|have i got|can you find|get me|bring up|dig out|search for)\\b", RegexOption.IGNORE_CASE)
        private val WHERE = Regex("^\\s*(?:where'?s|where is|where are)\\b", RegexOption.IGNORE_CASE)
        private val FIND = Regex("^\\s*(find|show me|show|where'?s|where is|open|look up|pull up)\\b", RegexOption.IGNORE_CASE)
        /**
         * Returns true if a model's reply found nothing: empty, NOT_FOUND, or a refusal in prose such as "I don't have
         * that in my memory." (small models write these instead of NOT_FOUND; the memory agent's come from the
         * library's prompts). Ask then searches the notes, or says it couldn't find it.
         */
        internal fun declined(reply: String): Boolean {
            // The model can write a curly apostrophe ("don’t"); the patterns are written with a straight one.
            val r = reply.trim().lowercase().replace('’', '\'')
            val first = r.split(Regex("(?<=[.!?])\\s")).first()
            if (r.isEmpty() || AskPrompts.NOT_FOUND.lowercase() in r || SOFT_REFUSAL.containsMatchIn(r) || DONT_KNOW.containsMatchIn(first) ||
                NEEDS_TO_LOOK.containsMatchIn(first) || NOT_STATED.containsMatchIn(first)) return true
            // Opening with an offer to go and look, with "I don't have that" further on, is a non-answer too ("I can look up
            // who Priya is in your notes if you'd like. I don't have that information right now."). An answer that comes
            // first and offers more after it ("Priya is your sister. … I can look it up") is still an answer.
            return OFFER.containsMatchIn(first) && r.split(Regex("(?<=[.!?])\\s")).any { DONT_KNOW.containsMatchIn(it) || SOFT_REFUSAL.containsMatchIn(it) }
        }
        private val OFFER = Regex("\\b(?:i can|i could|i'll|i will|let me) (?:look|check|search)\\b")
        // A model without tools narrating a search it can't make: "I need to check my memory for why you turned down…".
        private val NEEDS_TO_LOOK = Regex("^(?:i need to|i'll need to|i have to|let me) (?:check|look|search|find|go through)\\b")
        // "Priya's surname is not explicitly stated in the provided memory.", "There is no mention of a Dr. Okafor".
        private val NOT_STATED = Regex("\\b(?:no mention of|is not (?:explicitly )?(?:stated|mentioned|given|recorded)|isn't (?:explicitly )?(?:stated|mentioned|given|recorded)|" +
            "not (?:explicitly )?(?:stated|mentioned) in)\\b")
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
