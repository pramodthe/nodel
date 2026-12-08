package app.nodel.personal

import android.util.Log
import app.nodel.core.ai.Decider
import app.nodel.memory.NodelMemory
import app.nodel.personal.PersonalText.Kind
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.sync.withLock

/**
 * Questions about the user's personal details, answered from Personal's part of the memory graph ([PersonalGraph]):
 * "What's my NHS number?", "What's the Wi-Fi password?", "What's Rosa's phone number?", "When does my passport run out?".
 *
 * The question's words say what kind of detail it wants (a number, a code, a contact, an address, an expiry, a
 * medical detail), whose ("my", "Rosa's", "Daniel's sister" through memory's links) and about what ("NHS", "bike lock").
 * Records that fit on all three are the answer; when several do, or none fits fully, d1 chooses among them, with "none of
 * these" as an option. The value in the answer is the record's own, copied from the note: no model writes it. When the
 * user's own detail isn't recorded, it says so ("I don't have your passport number"); someone else's unknown detail is
 * left to the phone's contacts and the notes.
 *
 * @param linked The people memory links to someone the question names ("Daniel's sister" → Rosa).
 */
class PersonalAsk(
    private val memory: NodelMemory,
    private val decider: Decider,
    private val graph: PersonalGraph,
    private val linked: suspend (String) -> List<String> = { emptyList() },
) {
    /**
     * An answer.
     *
     * @property sensitive True for an ID number or a password: Live shows it rather than reading it aloud.
     */
    data class Answer(val text: String, val kind: Kind?, val sensitive: Boolean, val facts: String = text)

    internal data class Rec(val kind: Kind, val label: String, val value: String, val whose: String, val sentence: String, val context: String,
                            val on: LocalDate, val document: String?, val medium: String?, val trigger: String?, val issuer: String?) {
        /** Every word that can say what it is about: its label, sentence, note or document, and whose it is. */
        val words: List<String> by lazy { tokens("$label $sentence $context $whose ${issuer.orEmpty()} ${document.orEmpty()}") }

        /**
         * Its own words: a document's all (it is one thing), a note's label, sentence and the sentences either side,
         * so "she works nights" two sentences earlier, about Rosa, doesn't make the user's email a "work email".
         */
        val own: List<String> by lazy {
            if (document != null) words else {
                val sentences = context.split(Regex("(?<=[.!?])\\s+|\\n+"))
                val i = sentences.indexOfFirst { it.contains(sentence.take(40)) }
                val near = if (i < 0) sentence else sentences.subList(maxOf(0, i - 1), minOf(sentences.size, i + 2)).joinToString(" ")
                tokens("$label $near $whose")
            }
        }
    }

    /** What a question asks: the kinds of detail, whose (null for the user's own) and its topic words. */
    internal data class Asked(val kinds: Set<Kind>, val names: List<String>, val topic: List<String>, val relations: List<String> = emptyList())

    /**
     * The answer to [question] from Personal's graph.
     *
     * @return The answer; null when it doesn't ask for a personal detail, or asks for someone else's that isn't recorded.
     */
    suspend fun answer(question: String): Answer? {
        val q = question.trim().replace('’', '\'')
        if (!isQuestion(q)) return null
        val recs = load()
        if (recs.isEmpty()) return null
        val known = recs.map { it.whose }.filter { it != PersonalText.ME }.distinct()
        val a = asked(q, known) ?: return null
        val links = if (a.names.isEmpty()) emptyList() else runCatching { linked(q) }.getOrDefault(emptyList())
        val names = (a.names + links).distinct()
        // "Daniel's sister": once memory has said who that is (Rosa), "sister" no longer narrows the records.
        val topic = if (links.isEmpty()) a.topic else a.topic - a.relations.toSet()
        // "What email…" wants an email, "What's her mobile?" a phone number, whatever else the record shares.
        val lower = q.lowercase()
        val medium = when {
            Regex("\\be-?mail\\b").containsMatchIn(lower) -> "email"
            Regex("\\b(?:phone|mobile|call|ring|text)\\b").containsMatchIn(lower) -> "phone"
            else -> null
        }
        fun fits(r: Rec) = r.kind in a.kinds && (names.isEmpty() || names.any { n -> r.whose.equals(n, ignoreCase = true) }) &&
            (r.kind != Kind.CONTACT || medium == null || r.medium == medium)
        fun hits(r: Rec, words: List<String>) = topic.count { t -> words.any { w -> same(t, w) } }
        // All the question's words in a record's own words: it answers. All only somewhere in its note, or some of them:
        // d1 decides, and may say none of them does.
        val strict = recs.filter { fits(it) && hits(it, it.own) == topic.size }
        val partial = if (strict.isNotEmpty()) emptyList() else recs.filter { fits(it) && (topic.isEmpty() || hits(it, it.words) > 0) }
        Log.i(TAG, "\"$question\" → $a; ${strict.size} fit, ${partial.size} in part")
        val chosen = when {
            strict.size == 1 -> strict
            strict.isNotEmpty() -> choose(q, strict, none = false)
            partial.isNotEmpty() -> choose(q, partial, none = true)
            else -> emptyList()
        }
        if (chosen.isEmpty()) {
            // Someone else's detail Nodel doesn't hold may be in the phone's contacts or the notes' own words.
            if (names.isNotEmpty() || partial.isEmpty() && strict.isEmpty() && topic.isEmpty()) return null
            if (Kind.NUMBER !in a.kinds && Kind.SECRET !in a.kinds && strict.isEmpty() && partial.isEmpty()) return null
            return Answer("I don't have ${thing(q, a)} in your notes or documents.", null, false)
        }
        return text(chosen, a)
    }

    private suspend fun load(): List<Rec> = graph.lock.withLock {
        memory.use { m ->
            m.client.db.runRaw("""
                MATCH (n) WHERE n:Identifier OR n:Secret OR n:ContactPoint OR n:Address OR n:Expiry OR n:MedicalDetail
                OPTIONAL MATCH (n)-[:ISSUED_BY|RENEWS_WITH]->(e:Entity)
                RETURN labels(n)[0] AS kind, n.label AS label, n.value AS value, n.whose AS whose, n.sentence AS sentence, n.context AS context,
                       toString(n.on) AS on, n.document AS document, n.medium AS medium, n.trigger AS trigger, coalesce(n.issuer, e.name) AS issuer
            """.trimIndent(), emptyMap()).mapNotNull { r ->
                val kind = when (r["kind"]) {
                    "Identifier" -> Kind.NUMBER; "Secret" -> Kind.SECRET; "ContactPoint" -> Kind.CONTACT; "Address" -> Kind.ADDRESS
                    "Expiry" -> Kind.EXPIRY; "MedicalDetail" -> Kind.MEDICAL; else -> return@mapNotNull null
                }
                Rec(kind, r["label"] as? String ?: "", r["value"] as? String ?: return@mapNotNull null, r["whose"] as? String ?: PersonalText.ME,
                    r["sentence"] as? String ?: "", r["context"] as? String ?: "", (r["on"] as? String)?.let { LocalDate.parse(it.take(10)) } ?: LocalDate.MIN,
                    r["document"] as? String, r["medium"] as? String, r["trigger"] as? String, r["issuer"] as? String)
            }
        }
    }

    // d1 picks the record that answers, among those that fit; "none of these" too when none fits fully.
    private suspend fun choose(question: String, recs: List<Rec>, none: Boolean): List<Rec> {
        val options = recs.withIndex().associate { (i, r) -> "R$i" to describe(r) } + (if (none) mapOf(NONE to "None of these: the notes don't hold what is asked") else emptyMap())
        val p = runCatching { if (decider.isInstalled()) decider.choose("Question: $question", PICK, options) else null }.getOrNull()
            ?: return if (none) emptyList() else recs.take(1)
        Log.i(TAG, "d1: ${p.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key} %.2f".format(it.value) }}")
        val best = p.maxByOrNull { it.value }?.key ?: return emptyList()
        if (best == NONE) return emptyList()
        val first = recs[best.removePrefix("R").toInt()]
        // An address question gets every address (now and to come); others the one chosen.
        return if (first.kind == Kind.ADDRESS) recs.filter { it.kind == Kind.ADDRESS } else listOf(first)
    }

    private fun text(recs: List<Rec>, a: Asked): Answer {
        val r = recs.first()
        val owner = if (r.whose == PersonalText.ME) "Your" else "${r.whose}'s"
        val from = if (r.document != null) "from your ${r.issuer?.let { "$it " }.orEmpty()}document" else "from your note of ${r.on.format(DAY)}"
        val spoken = if (r.kind == Kind.SECRET && SPOKEN_DIGITS.matches(r.value)) " (${digits(r.value)})" else ""
        val text = when (r.kind) {
            // Which address is now and which is to come, said: unlabelled, a model called the one from January current.
            Kind.ADDRESS -> addresses(recs).joinToString(" ") { (x, w) -> "${w.replaceFirstChar(Char::uppercase)}: ${x.value} (${source(x)})." }
            // A document's own line ("Next renewal: 3 June 2027") is given as printed; a note's as "Your passport runs until…".
            Kind.EXPIRY -> if (r.trigger == null || r.trigger == r.label.lowercase() || r.trigger == r.label) "${r.label}: ${r.value} ($from)."
                else "$owner ${what(r)} ${r.trigger} ${r.value} ($from)."
            Kind.MEDICAL -> if (r.label == "allergy") "You're allergic to ${r.value} ($from)." else "$owner ${r.label} is ${r.value} ($from)."
            Kind.CONTACT -> if (Regex("(?i)\\bcontact\\b").containsMatchIn(r.label)) "Your ${r.label} is ${r.whose}, ${r.value} ($from)."
                else if (r.label in setOf("phone number", "email", "number", "mobile")) "$owner ${r.label} is ${r.value} ($from: ${app.nodel.agent.AgentReplyModel.toYou(r.sentence)})."
                // A document's line ("Claims and questions: 01632 960 552"): what the number is for.
                else "$owner ${if (r.medium == "email") "email" else "number"} for ${r.label.lowercase()} is ${r.value} ($from)."
            else -> "$owner ${what(r)} is ${r.value}$spoken ($from)."
        }
        // The same, one labelled fact a line, for the reply to be written from (agent/AgentReplyModel).
        val facts = when (r.kind) {
            Kind.ADDRESS -> addresses(recs).map { (x, w) -> "Your address $w: ${x.value} (${source(x)})." }
            Kind.EXPIRY -> listOf("$owner ${what(r)}: ${if (r.trigger == null || r.trigger.equals(r.label, true)) "" else "${r.trigger} "}${r.value}.", "Source: $from.")
            Kind.MEDICAL -> listOf(if (r.label == "allergy") "Your allergy: ${r.value}." else "$owner ${r.label}: ${r.value}.", "Source: $from.")
            Kind.CONTACT -> listOf(if (Regex("(?i)\\bcontact\\b").containsMatchIn(r.label)) "Your ${r.label}: ${r.whose}, ${r.value}."
                else "$owner ${if (r.label in setOf("phone number", "email", "number", "mobile")) r.label else "${if (r.medium == "email") "email" else "number"} for ${r.label.lowercase()}"}: ${r.value}.",
                "Source: $from.")
            else -> listOf("$owner ${what(r)}: ${r.value}$spoken.", "Source: $from.")
        }.joinToString("\n") { "- $it" }
        return Answer(text, r.kind, r.kind == Kind.NUMBER || r.kind == Kind.SECRET, facts)
    }

    // Each address with when it holds: "now", or "from 9 January" when its note says so ("From 9 January my address will
    // be…"). Now first.
    private fun addresses(recs: List<Rec>): List<Pair<Rec, String>> = recs.distinctBy { it.value }.map { x ->
        val from = Regex("(?i)\\bfrom (\\d{1,2}(?:st|nd|rd|th)? [A-Z][a-z]+(?: \\d{4})?)").find(x.sentence)?.groupValues?.get(1)
        x to when {
            from != null -> "from $from"
            Regex("(?i)\\bwill be\\b|\\bmoving\\b").containsMatchIn(x.sentence) -> "to come"
            else -> "now"
        }
    }.sortedBy { if (it.second == "now") 0 else 1 }

    private fun source(x: Rec): String = if (x.document != null) "on your ${x.issuer?.let { "$it " }.orEmpty()}document" else "your note of ${x.on.format(DAY)}"

    companion object {
        const val TAG = "NodelPersonalAsk"
        private const val PICK = "Which of these answers the question?"
        private const val NONE = "NONE"
        private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
        // A question, or "remind me what…", "tell me my…": not "Remind me to call the dentist", a request for a reminder.
        private val QUESTION = Regex("^(?:what|what's|whats|when|when's|where|where's|who|who's|which|how|do|does|did|is|are|" +
            "(?:can you )?(?:remind|tell) me (?:what|of|how|when|where|who|my|the|about))\\b")
        private val REQUEST = Regex("^(?:remind me to|remind me that|set|add|call|text|send|email|ring|make|book|create|schedule)\\b")

        /** True when [q] asks something ("What's my NHS number?", "Remind me of the bike lock code"), not a request. */
        internal fun isQuestion(q: String): Boolean {
            val lower = q.trim().lowercase()
            return !REQUEST.containsMatchIn(lower) && (QUESTION.containsMatchIn(lower) || lower.endsWith("?"))
        }
        private val SPOKEN_DIGITS = Regex("(?i)(?:(?:zero|oh|one|two|three|four|five|six|seven|eight|nine)[ -]*){3,}")
        private val KINDS = listOf(
            Regex("\\b(?:number|no\\.|nr|reference|ref|serial|registration|reg)\\b") to setOf(Kind.NUMBER, Kind.CONTACT),
            Regex("\\b(?:password|passcode|pin|code|combination|wi-?fi|network|unlock)\\b") to setOf(Kind.SECRET),
            Regex("\\b(?:phone|mobile|email|e-mail|contact|call|ring|text)\\b") to setOf(Kind.CONTACT),
            Regex("(?<!email )\\baddress\\b") to setOf(Kind.ADDRESS),
            Regex("\\b(?:expire|expires|expiry|run out|runs out|renew|renews|renewal|valid until|until when)\\b") to setOf(Kind.EXPIRY),
            Regex("\\b(?:blood group|blood type|allergic|allergy|allergies)\\b") to setOf(Kind.MEDICAL),
        )
        // Words that say nothing about which detail: question words, and the heads every number or code shares.
        private val STOP = setOf("what", "what's", "whats", "when", "when's", "where", "where's", "who", "who's", "which", "how", "is", "are", "was", "were",
            "do", "does", "did", "i", "i'm", "me", "my", "our", "we", "the", "a", "an", "to", "for", "of", "at", "in", "on", "with", "it", "its", "it's",
            "be", "will", "would", "can", "could", "should", "up", "out", "run", "runs", "called", "have", "has", "had", "tell", "remind", "again",
            "there", "that", "this", "new", "old", "current", "next", "now", "still", "any", "am", "from", "about", "by", "please", "number", "no",
            "nr", "code", "phone", "mobile", "call", "ring", "details", "detail", "info", "get", "got", "need", "use", "expire", "expires", "expiry",
            "renew", "renews", "renewal", "valid", "until", "when", "date", "you", "your", "them", "their", "his", "her", "give", "gave", "given",
            "moment", "say", "said", "again", "currently", "right", "actually", "today", "think", "know", "should")
        private val FAMILY = Regex("(?i)\\b(mum|mom|dad|mother|father)'s\\b")

        /** What [q] asks for, given the names Personal's records hold ([known]); null if it doesn't ask for a detail. */
        internal fun asked(q: String, known: List<String>): Asked? {
            val lower = q.lowercase()
            val kinds = KINDS.filter { it.first.containsMatchIn(lower) }.flatMap { it.second }.toSet()
            if (kinds.isEmpty()) return null
            // Someone's: "Rosa's number", "my mum's mobile", a name the records hold, "Daniel's sister" (linked later).
            val names = (Regex("\\b([A-Z][a-z]+)'s\\b").findAll(q).map { it.groupValues[1] }.filter { it !in setOf("What", "Who", "Where", "When", "That", "It") } +
                FAMILY.findAll(q).map { it.groupValues[1].replaceFirstChar(Char::uppercase) } +
                known.filter { k -> Regex("(?i)\\b" + Regex.escape(k) + "\\b").containsMatchIn(q) && Regex("(?i)\\b" + Regex.escape(k) + "'s\\b|\\bfor " + Regex.escape(k) + "\\b").containsMatchIn(q) }
                ).distinct().toList()
            val named = names.map { it.lowercase() }.toSet()
            val topic = tokens(lower).map { it.removeSuffix("'s") }.filter { it !in STOP && it !in named && it.length >= 2 }.distinct()
            // The word after a name's "'s" ("Daniel's sister"): who it is, for memory's links, rather than what is asked.
            val relations = names.flatMap { n -> Regex("\\b" + Regex.escape(n) + "'s\\s+([a-z]+)").findAll(q).map { it.groupValues[1] }.toList() }
            return Asked(kinds, names, topic, relations)
        }

        internal fun tokens(s: String): List<String> = s.lowercase().split(Regex("[^a-z0-9'-]+")).map { it.trim('\'', '-') }.filter { it.isNotEmpty() }

        // The same word, the same stem ("dentist" and "dental", "allergic" and "allergy"), or words for the same thing.
        internal fun same(a: String, b: String): Boolean = a == b || stem(a) == stem(b) || SYNONYMS.any { a in it && b in it }

        private val SYNONYMS = listOf(setOf("wi-fi", "wifi", "internet", "broadband", "router"), setOf("mum", "mother", "mom"),
            setOf("dad", "father"), setOf("licence", "license"), setOf("mobile", "phone"), setOf("email", "e-mail"), setOf("car", "vehicle"))

        internal fun stem(w: String): String = w.replace(Regex("(?:ists?|ies|ing|ed|ic|al|y|es|(?<!s)s)$"), "").takeIf { it.length >= 3 } ?: w

        private fun describe(r: Rec): String =
            "${if (r.whose == PersonalText.ME) "The user's" else "${r.whose}'s"} ${r.label}${r.issuer?.let { " (from $it)" }.orEmpty()}: “${r.sentence.take(120)}”" +
                (r.document?.let { " in “$it”" }.orEmpty())

        // What the record is, for the answer: "NHS number", "policy number with Harbour Mutual Insurance".
        private fun what(r: Rec): String {
            // "Policy number" reads "policy number"; "NHS number" and "Wi-Fi network" keep their capitals.
            val first = r.label.substringBefore(' ')
            val label = if (Regex("^[A-Z][a-z]+$").matches(first)) r.label.replaceFirstChar { it.lowercase() } else r.label
            return label + (r.issuer?.takeIf { r.document != null && it.lowercase() !in label.lowercase() }?.let { " with $it" }.orEmpty())
        }

        // What was asked, in the question's own words: "the PIN for my debit card" → "the PIN for your debit card".
        private fun thing(q: String, a: Asked): String {
            val phrase = Regex("(?i)\\b(?:my|the|your)\\s+([^?]+?)(?:\\s+(?:is|are|expires?|runs? out|renews?)\\b|\\?|$)").find(q)
            val words = phrase?.value?.trim()?.removeSuffix("?")?.replace(Regex("(?i)\\s+(?:is|are|expires?|runs? out|renews?)$"), "")
                ?.replace(Regex("(?i)\\bmy\\b"), "your")?.trim()
            return when {
                words == null -> "that"
                Kind.EXPIRY in a.kinds -> "when $words expires"
                else -> words
            }
        }

        private fun digits(s: String): String = s.lowercase().split(Regex("[ -]+")).mapNotNull {
            mapOf("zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6", "seven" to "7",
                "eight" to "8", "nine" to "9")[it]
        }.joinToString("")
    }
}
