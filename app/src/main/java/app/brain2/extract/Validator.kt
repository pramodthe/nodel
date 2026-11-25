package app.brain2.extract

import app.brain2.graph.Ontology

import app.brain2.ai.Extraction
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Turns raw model output into grounded facts (R5, design.md §6). Pure Kotlin so it is unit-testable.
 *
 * Every accepted fact must point at a span of the note: exact substring first, then a tolerant match
 * (case/punctuation/whitespace-insensitive, mapped back to original offsets). Facts that cannot be
 * located are dropped — the app never shows a fact it cannot cite.
 */
object Validator {

    val FACT_TYPES = listOf("Event", "Decision", "Commitment", "Instruction", "Feeling", "Observation", "Purchase")

    /** Words the model tends to emit as "entities" that are not people, places, orgs or named things. */
    private val ENTITY_STOPLIST = setOf(
        "sleep", "seizure", "seizures", "work", "home", "today", "tonight", "tomorrow", "yesterday", "morning",
        "afternoon", "evening", "night", "week", "weekend", "month", "year", "time", "day", "dose", "medication",
        "meds", "job", "money", "stress", "tired", "headache", "lunch", "dinner", "breakfast", "coffee", "walk",
        "meeting", "call", "email", "message", "text", "appointment", "note", "diary", "i", "me", "my", "we", "us",
        "all my friends", "my friends", "friends", "everyone", "people", "family", "work", "the team", "team",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
        "november", "december",
    )

    data class Span(val start: Int, val end: Int, val exact: Boolean)

    data class ValidFact(
        val type: String,
        val summary: String,
        val entities: List<String>,
        val span: Span,
        val quote: String,
        val date: String?,
        val due: String?,
        val reason: String?,
        val confidence: String,
        val needsReview: Boolean,
    )

    data class ValidEntity(val name: String, val type: String, val relationship: String?)

    /** A grounded, vocabulary-checked relationship. [subject]/[obj] are note spellings or [ME]. */
    data class ValidRelation(val subject: String, val predicate: String, val qualifier: String?, val obj: String,
                             val quote: String, val span: Span)

    data class Result(val facts: List<ValidFact>, val entities: List<ValidEntity>, val dropped: List<String>,
                      val relations: List<ValidRelation> = emptyList())

    const val ME = "me"

    /** Relationship vocabulary, synonyms and inverses come from the ontology (graph/Ontology.kt). */
    val PREDICATES = Ontology.PREDICATES

    /** Maps model output to (predicate, qualifier, swapSubjectAndObject) or null when it isn't a relationship we keep. */
    fun normalizePredicate(raw: String, qualifier: String?): Triple<String, String?, Boolean>? {
        val p = raw.trim().lowercase().replace(Regex("[^a-z]+"), "_").trim('_')
        val q = qualifier?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "null" }
        fun qual(pred: String, value: String?) = if (Ontology.rel(pred)?.qualified == true) RelationRules.normalizeQualifier(value) else null
        if (p in PREDICATES) return Triple(p, qual(p, q), false)
        val role = p.removeSuffix("_of")
        if (role in Ontology.FAMILY_ROLES) return Triple("family_of", RelationRules.normalizeQualifier(role), false)
        Ontology.relations.firstOrNull { p in it.synonyms }?.let { return Triple(it.id, qual(it.id, q), false) }
        Ontology.relations.firstOrNull { p in it.inverseSynonyms }?.let { return Triple(it.id, qual(it.id, q), true) }
        return null
    }

    private fun isMe(s: String) = s.trim().lowercase() in setOf("me", "i", "myself", "the writer", "writer", "the user", "user", "maya_self")

    /** Writing systems of the letters in [s] (Latin, Han, Cyrillic…), ignoring digits and punctuation. */
    fun scripts(s: String): Set<Character.UnicodeScript> =
        s.codePoints().toArray().filter { Character.isLetter(it) }.map { Character.UnicodeScript.of(it) }.toSet() -
            setOf(Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED)

    /** True when [text] uses a writing system the note never uses — e.g. the model writing "blood测试" for an English note. */
    fun foreignScript(text: String, note: String): Boolean = (scripts(text) - scripts(note)).isNotEmpty()

    fun validate(noteText: String, noteDate: String, x: Extraction): Result {
        val dropped = mutableListOf<String>()
        val typeByName = x.entities.associateBy({ norm(it.name) }, { it.type })

        val entities = x.entities
            .filter { e -> keepEntity(e.name, noteText).also { if (!it) dropped += "entity:${e.name}" } }
            .distinctBy { norm(it.name) }
            .map { ValidEntity(it.name.trim(), normalizeEntityType(it.type), groundedRole(it.name, it.relationship, noteText)) }

        val seen = mutableSetOf<String>()
        val facts = x.facts.mapNotNull { f ->
            val span = locate(noteText, f.quote)
            if (span == null) { dropped += "fact(unlocatable):${f.summary}"; return@mapNotNull null }
            val key = norm(f.summary)
            if (key.isBlank() || !seen.add(key)) { dropped += "fact(duplicate):${f.summary}"; return@mapNotNull null }
            val factEntities = f.entities.filter { keepEntity(it, noteText) }.map { it.trim() }.distinctBy { norm(it) }
            var confidence = when (f.confidence.lowercase()) { "high" -> "high"; "low" -> "low"; else -> "medium" }
            // A summary in another writing system than the note is a model slip: fall back to the user's own words.
            val quoted = noteText.substring(span.start, span.end)
            val summary = if (foreignScript(f.summary, noteText)) { dropped += "summary(foreign script):${f.summary}"; quoted.trim().take(200) } else f.summary.trim()
            if (!span.exact && confidence == "high") confidence = "medium"
            ValidFact(
                type = normalizeFactType(f.type),
                summary = summary,
                entities = factEntities,
                span = span,
                quote = noteText.substring(span.start, span.end),
                date = sanitizeDate(f.date, noteDate),
                due = f.due?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
                    ?.let { sanitizeDate(it, noteDate, allowFuture = true) ?: it.take(40) },
                reason = f.reason?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) && !foreignScript(it, noteText) },
                confidence = confidence,
                needsReview = confidence == "low",
            )
        }
        // Keep fact-only entities too (model sometimes lists them only inside facts).
        val known = entities.map { norm(it.name) }.toMutableSet()
        val extra = facts.flatMap { it.entities }.filter { known.add(norm(it)) }
            .map { ValidEntity(it, normalizeEntityType(typeByName[norm(it)] ?: "thing"), null) }
        // Relationships: grounded quote, known predicate, endpoints present in the note (or the writer).
        val allEntities = (entities + extra).toMutableList()
        val relSeen = HashSet<String>()
        val relations = x.relations.mapNotNull { r ->
            val (pred, qual, swap) = normalizePredicate(r.predicate, r.qualifier) ?: run { dropped += "relation(predicate):${r.predicate}"; return@mapNotNull null }
            val span = locate(noteText, r.quote)?.let { withPossessive(noteText, it) } ?: run { dropped += "relation(unlocatable):${r.quote}"; return@mapNotNull null }
            fun endpoint(n: String): String? = when {
                isMe(n) -> ME
                n.trim().lowercase() in RelationRules.PRONOUNS -> null   // "Rosa family_of His": the rules resolve "his sister"
                keepEntity(n, noteText) -> n.trim().replace(Regex("[’']s$"), "")
                else -> null
            }
            var s = endpoint(r.subject) ?: run { dropped += "relation(subject):${r.subject}"; return@mapNotNull null }
            var o = endpoint(r.obj) ?: run { dropped += "relation(object):${r.obj}"; return@mapNotNull null }
            if (swap) { val t = s; s = o; o = t }
            if (norm(s) == norm(o)) return@mapNotNull null
            // Each named side must be in the quote's sentence, or a pronoun there must point back to it ("all my friends
            // are here" doesn't make Tom, named a sentence earlier, a friend).
            listOf(s, o).firstOrNull { it != ME && !RelationRules.nearQuote(noteText, span.start, span.end, it) }?.let {
                dropped += "relation(ungrounded $it):$s-$pred-$o"; return@mapNotNull null
            }
            if (!relSeen.add("${norm(s)}|$pred|${norm(o)}")) return@mapNotNull null
            // Code checks what the model proposes: wording and endpoint types must support the predicate (B10.1).
            fun typeOf(n: String) = if (n == ME) "person" else (x.entities.firstOrNull { norm(it.name) == norm(n) }?.type?.let { normalizeEntityType(it) }
                ?: "unknown")
            if (!RelationRules.supported(pred, noteText.substring(span.start, span.end), s, typeOf(s), o, typeOf(o))) {
                dropped += "relation(unsupported):$s-$pred-$o"; return@mapNotNull null
            }
            // A family role must be the one the quote states ("Mum's younger sister" is a sister, not an aunt).
            val q = if (pred != "family_of") qual else RelationRules.qualifierFromQuote(noteText.substring(span.start, span.end), qual, o)
                ?: run { dropped += "relation(qualifier):$s-$pred($qual)-$o"; return@mapNotNull null }
            if (q != qual) dropped += "corrected(qualifier $qual→$q):$s-$pred-$o"
            // Make sure both endpoints exist as entities with a sensible type.
            listOf(s to subjectType(pred), o to objectType(pred)).forEach { (name, type) ->
                if (name != ME && allEntities.none { norm(it.name) == norm(name) }) allEntities += ValidEntity(name, type, null)
            }
            ValidRelation(s, pred, q, o, noteText.substring(span.start, span.end), span)
        }
        // Deterministic rule relationships from the note text (high precision; complements the model).
        val people = allEntities.filter { it.type == "person" }.map { it.name }
        val ruled = RelationRules.extract(noteText, people)
            .filter { r -> relations.none { norm(it.subject) == norm(r.subject) && it.predicate == r.predicate && norm(it.obj) == norm(r.obj) } }
            .map { r ->
                listOf(r.subject to r.subjectType, r.obj to r.objectType).filter { (n, _) -> n != ME && allEntities.none { e -> norm(e.name) == norm(n) } }
                    .forEach { (n, type) -> allEntities += ValidEntity(n, type, null) }
                ValidRelation(r.subject, r.predicate, r.qualifier, r.obj, r.quote, Span(r.start, r.end, true))
            }
        return Result(facts, allEntities, dropped, relations + ruled)
    }

    /** rdfs:domain / rdfs:range entailment from the ontology. */
    private fun subjectType(pred: String) = Ontology.inferClass(pred, asSubject = true).code
    private fun objectType(pred: String) = Ontology.inferClass(pred, asSubject = false).code

    // ---------- grounding ----------

    /** A quote that stops just after "my"/"our" ("best friend" in "my best friend") takes the word back: it is the evidence. */
    fun withPossessive(text: String, span: Span): Span {
        val m = Regex("\\b(my|our)\\s+$", RegexOption.IGNORE_CASE).find(text.substring(maxOf(0, span.start - 6), span.start)) ?: return span
        return span.copy(start = span.start - m.value.length)
    }

    fun locate(text: String, quote: String): Span? {
        val q = quote.trim().trim('"', '\'', '“', '”')
        if (q.length < 3) return null
        val i = text.indexOf(q)
        if (i >= 0) return Span(i, i + q.length, exact = true)
        // Tolerant: compare on a normalised projection and map indices back.
        val (proj, map) = project(text)
        val pq = project(q).first.trim()
        if (pq.length < 3) return null
        val j = proj.indexOf(pq)
        if (j < 0) return null
        return Span(map[j], map[j + pq.length - 1] + 1, exact = false)
    }

    /** Lowercase, letters/digits/£$€ only, runs of anything else collapse to one space. Returns text + index map. */
    private fun project(s: String): Pair<String, IntArray> {
        val sb = StringBuilder(); val idx = ArrayList<Int>(s.length)
        var lastSpace = true
        s.forEachIndexed { i, c ->
            if (c.isLetterOrDigit() || c == '£' || c == '$' || c == '€') { sb.append(c.lowercaseChar()); idx += i; lastSpace = false }
            else if (!lastSpace) { sb.append(' '); idx += i; lastSpace = true }
        }
        return sb.toString() to idx.toIntArray()
    }

    fun isStopEntity(name: String) = norm(name) in ENTITY_STOPLIST

    private fun keepEntity(name: String, noteText: String): Boolean {
        if (isJunkEntity(name)) return false
        return project(noteText).first.contains(project(name).first.trim())
    }

    private val MONTH = "january|february|march|april|may|june|july|august|september|october|november|december"
    private val JUNK = listOf(
        Regex("^\\d"),   // amounts, times, dates and counts: "£60", "8pm", "26 November", "24 icons"
        Regex("^(?:(?:early|mid|late|end of|start of|beginning of) )?(?:$MONTH)(?: \\d{1,2})?$"),
    )
    private val NOT_NAMES = RelationRules.PRONOUNS + setOf("mine", "yours", "ours", "theirs", "someone", "somebody", "anyone")
    private val NAME_ROLES = setOf("mum", "mom", "dad", "mother", "father")
    private val TITLES = setOf("aunt", "auntie", "uncle", "cousin", "grandma", "grandpa", "granny", "grandad", "gran", "nan", "nana")

    /**
     * Not something to make a node of: a stop word, a pronoun ("she", "hers"), a bare family role ("sister": the person
     * is the node, Mum and Dad excepted), or a time, date or amount. Once the grammar let entity lists fill, the model
     * listed all of these, and privacy redaction then replaced every "she" in a note with a [THING_n] token.
     */
    fun isJunkEntity(name: String): Boolean {
        val n = norm(name)
        if (n.length < 2 || n in ENTITY_STOPLIST || n in NOT_NAMES) return true
        if (n in Ontology.FAMILY_ROLES && n !in NAME_ROLES) return true
        return JUNK.any { it.containsMatchIn(n) }
    }

    /**
     * The entity's relationship *to the writer*, only when the note says so: a title in the name ("Aunt Carol",
     * "Dr. Okafor"), Mum or Dad, or "my friend" / "my ex" in a sentence that names them. "Her friend Daniel" and "her
     * breakup with Sam" are someone else's: labelled "(friend)" and "(ex_partner)", the answer model told the writer Sam
     * was their ex.
     */
    fun groundedRole(name: String, role: String?, noteText: String): String? {
        val r = role?.trim()?.lowercase()?.removeSuffix("_of")?.replace('_', ' ')?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val n = name.trim().lowercase()
        val first = r.substringBefore(' ')
        val word = Regex.escape(first)
        if (n in NAME_ROLES) return r
        if (n.startsWith("dr") && r in setOf("doctor", "gp", "neurologist", "consultant", "specialist")) return r
        val text = noteText.lowercase()
        // A family title used as their name ("aunt carol"), not someone else's ("her aunt carol", "mum's aunt carol").
        if (first in TITLES && Regex("(?<!her |his |their |['’]s )\\b$word ${Regex.escape(n)}\\b").containsMatchIn(text)) return r
        val mine = Regex("\\bmy (?:best |old |close |line |new )?$word")
        return r.takeIf {
            text.split(Regex("(?<=[.!?])\\s+|\\n+")).any { s -> Regex("\\b${Regex.escape(n)}\\b").containsMatchIn(s) && mine.containsMatchIn(s) }
        }
    }

    // ---------- normalisation ----------

    fun normalizeFactType(t: String): String =
        FACT_TYPES.firstOrNull { it.equals(t.trim(), ignoreCase = true) } ?: "Observation"

    fun normalizeEntityType(t: String): String = when (t.trim().lowercase()) {
        "person", "people", "friend", "family", "doctor", "colleague" -> "person"
        "place", "location", "city", "venue" -> "place"
        "organization", "organisation", "company", "org", "employer", "business", "shop", "store" -> "org"
        "medication", "medicine", "drug", "healthitem", "health item", "health", "condition" -> "health"
        "project", "work" -> "project"
        "topic" -> "topic"
        else -> "thing"
    }

    private fun sanitizeDate(d: String?, noteDate: String, allowFuture: Boolean = false): String? {
        if (d.isNullOrBlank()) return null
        return try {
            val date = LocalDate.parse(d.trim().take(10))
            val base = LocalDate.parse(noteDate)
            val ok = !date.isBefore(base.minusYears(3)) && !date.isAfter(base.plusYears(if (allowFuture) 2 else 0).plusDays(1))
            if (ok) date.toString() else null
        } catch (_: DateTimeParseException) { null }
    }

    fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
}
