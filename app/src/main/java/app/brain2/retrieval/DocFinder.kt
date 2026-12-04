package app.brain2.retrieval

import app.brain2.core.data.DocRow
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.Note
import app.brain2.core.data.NoteDoc.Type
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.temporal.TemporalAdjusters

/**
 * Typed retrieval of stored items (photos, documents, recordings): *what* (a type such as receipt or medical letter,
 * or a kind such as photo or voice note), *about* (content words: kettle, Argos, Okafor) and *when* (a date range).
 * Parsed by rules on the phone — the same idea as a typed decision: the output can only be one of the known types.
 */
data class DocQuery(
    val types: Set<String> = emptySet(),
    val kinds: Set<String> = emptySet(),
    val about: List<String> = emptyList(),
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val label: String = "item",
    /** The type the request names first ("warranty" in "the warranty for the lamp"); ranked above related types. */
    val primary: String? = null,
    /** "latest", "most recent", "my last receipt": newest first, whatever else matches. */
    val newest: Boolean = false,
) {
    companion object {
        private val NEWEST = Regex("\\b(?:latest|newest|most recent|recent|last(?! (?:week|month|year|night|weekend|time|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b))\\b")
        private val TYPE_WORDS: List<Triple<Regex, Set<String>, String>> = listOf(
            Triple(Regex("\\b(?:receipts?|till receipts?|proof of purchase)\\b"), setOf(Type.RECEIPT), "receipt"),
            Triple(Regex("\\b(?:prescriptions?|repeat prescriptions?)\\b"), setOf(Type.PRESCRIPTION, Type.MEDICAL), "prescription"),
            Triple(Regex("\\b(?:medical (?:letters?|documents?|records?|results?|notes?)|clinic letters?|hospital letters?|doctor'?s letters?|gp letters?|" +
                "blood tests?(?: results?| letters?)?|test results?|scan results?|results|check-?ups?(?: letters?| results?)?|appointment letters?|discharge (?:letter|summary)|medical)\\b"),
                setOf(Type.MEDICAL, Type.PRESCRIPTION), "medical document"),
            Triple(Regex("\\b(?:tickets?|boarding pass(?:es)?|e-?tickets?)\\b"), setOf(Type.TICKET), "ticket"),
            Triple(Regex("\\b(?:invoices?|bills?|statements?)\\b"), setOf(Type.INVOICE), "bill"),
            Triple(Regex("\\b(?:warrant(?:y|ies)|guarantees?)\\b"), setOf(Type.WARRANTY, Type.RECEIPT), "warranty"),
            Triple(Regex("\\b(?:passport|driving licen[cs]e|id card|identity card|residence permit)\\b"), setOf(Type.ID), "ID document"),
            // A "letter" can be from a clinic, a bank or a shop: any document type that comes as a letter.
            Triple(Regex("\\bletters?\\b"), setOf(Type.LETTER, Type.MEDICAL, Type.PRESCRIPTION, Type.INVOICE, Type.WARRANTY, Type.OTHER), "letter"),
        )
        private val KIND_WORDS: List<Triple<Regex, Set<String>, String>> = listOf(
            Triple(Regex("\\b(?:photos?|pictures?|pics?|screenshots?|images?)\\b"), setOf(Note.Kind.PHOTO), "photo"),
            Triple(Regex("\\b(?:documents?|docs?|pdfs?|scans?|files?|paperwork)\\b"), setOf(Note.Kind.DOCUMENT, Note.Kind.PHOTO), "document"),
            Triple(Regex("\\b(?:voice notes?|recordings?|voice memos?|memos?)\\b"), setOf(Note.Kind.VOICE), "voice note"),
        )
        private val STOP = setOf("find", "show", "me", "my", "the", "a", "an", "for", "from", "of", "about", "with", "where", "where's", "wheres",
            "is", "are", "was", "were", "did", "do", "i", "get", "pull", "up", "open", "look", "bring", "dig", "out", "search", "please", "can", "you",
            "that", "this", "those", "these", "it", "to", "on", "in", "at", "and", "or", "all", "any", "some", "have", "had", "kept", "saved",
            "photo", "picture", "letter", "document", "scan", "copy", "one", "last", "latest", "recent", "recently", "new", "old", "again", "what",
            "need", "needed", "looking", "still", "got", "find", "want", "where", "which", "there")
        private val MONTHS = Month.entries.associateBy { it.name.lowercase() } + Month.entries.associateBy { it.name.lowercase().take(3) }

        /** null when the request names no type or kind (then it isn't a typed retrieval). */
        fun parse(text: String, today: LocalDate = LocalDate.now()): DocQuery? {
            var t = " " + text.lowercase().replace('’', '\'').replace(Regex("[?!.,;:]"), " ") + " "
            val newest = NEWEST.containsMatchIn(t)
            val types = linkedSetOf<String>(); val kinds = mutableSetOf<String>(); var label: String? = null; var primary: String? = null
            TYPE_WORDS.forEach { (r, ts, l) -> if (r.containsMatchIn(t)) { if (primary == null) primary = ts.first(); types += ts; if (label == null) label = l; t = r.replace(t, " ") } }
            KIND_WORDS.forEach { (r, ks, l) -> if (r.containsMatchIn(t)) { kinds += ks; if (label == null) label = l; t = r.replace(t, " ") } }
            if (types.isEmpty() && kinds.isEmpty()) return null
            val (from, to, rest) = timeRange(t, today)
            val about = rest.split(Regex("\\s+")).map { it.trim('\'', '"', '(', ')') }.filter { it.length >= 3 && it !in STOP && !it.all(Char::isDigit) }.distinct()
            return DocQuery(types, kinds, about, from, to, label ?: "item", primary, newest)
        }

        /** "yesterday", "last week", "this month", "in October", "last year"… → a date range, and the text without it. */
        internal fun timeRange(t0: String, today: LocalDate): Triple<LocalDate?, LocalDate?, String> {
            var t = t0
            fun cut(r: Regex): Boolean { val m = r.containsMatchIn(t); if (m) t = r.replace(t, " "); return m }
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            return when {
                cut(Regex("\\btoday\\b")) -> Triple(today, today, t)
                cut(Regex("\\byesterday\\b")) -> Triple(today.minusDays(1), today.minusDays(1), t)
                cut(Regex("\\bthis week\\b")) -> Triple(monday, today, t)
                cut(Regex("\\blast week\\b")) -> Triple(monday.minusWeeks(1), monday.minusDays(1), t)
                cut(Regex("\\bthis month\\b")) -> Triple(today.withDayOfMonth(1), today, t)
                cut(Regex("\\blast month\\b")) -> today.minusMonths(1).let { Triple(it.withDayOfMonth(1), it.withDayOfMonth(it.lengthOfMonth()), t) }
                cut(Regex("\\bthis year\\b")) -> Triple(today.withDayOfYear(1), today, t)
                cut(Regex("\\blast year\\b")) -> today.minusYears(1).let { Triple(it.withDayOfYear(1), it.withDayOfYear(it.lengthOfYear()), t) }
                Regex("\\b(?:in the )?(?:last|past) (\\d+) days\\b").find(t) != null -> {
                    val m = Regex("\\b(?:in the )?(?:last|past) (\\d+) days\\b").find(t)!!
                    t = t.replace(m.value, " ")
                    Triple(today.minusDays(m.groupValues[1].toLong()), today, t)
                }
                else -> Regex("\\b(?:in |from |during )?(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)(?: (\\d{4}))?\\b")
                    .find(t)?.let { m ->
                        val month = MONTHS[m.groupValues[1]] ?: MONTHS.getValue(m.groupValues[1].take(3))
                        var y = m.groupValues[2].toIntOrNull() ?: today.year
                        if (m.groupValues[2].isEmpty() && LocalDate.of(y, month, 1).isAfter(today)) y -= 1
                        val first = LocalDate.of(y, month, 1)
                        t = t.replace(m.value, " ")
                        Triple(first, first.withDayOfMonth(first.lengthOfMonth()), t)
                    } ?: Triple(null, null, t)
            }
        }
    }
}

/** One stored item found for a request, with why it was chosen. */
data class FoundDoc(
    val noteId: Long, val kind: String, val type: String?, val title: String, val date: String, val mediaPath: String?,
    val merchant: String?, val total: String?, val appointmentAt: LocalDateTime?, val appointmentWhat: String?,
    val matched: List<String>, val snippet: String, val why: String,
)

class DocFinder(private val db: Brain2Database) {
    private companion object {
        val ADJACENT = mapOf(Type.RECEIPT to setOf(Type.INVOICE), Type.INVOICE to setOf(Type.RECEIPT, Type.LETTER),
            Type.MEDICAL to setOf(Type.LETTER, Type.OTHER), Type.PRESCRIPTION to setOf(Type.MEDICAL), Type.WARRANTY to setOf(Type.RECEIPT, Type.OTHER),
            Type.TICKET to setOf(Type.OTHER), Type.LETTER to setOf(Type.OTHER), Type.ID to setOf(Type.OTHER))
    }

    /**
     * Filter on type/kind and date first, then rank by: content words found in the item (title and shop count
     * double), the hybrid ranker's opinion of the request (meaning + graph), and recency. If the strict filter finds
     * nothing that matches the content words, the type filter is relaxed (a "letter" may have been read as "other").
     */
    suspend fun find(q: DocQuery, rankedNoteIds: List<Long>, limit: Int = 4): List<FoundDoc> {
        val all = db.docs().stored()
        fun inRange(r: DocRow): Boolean {
            val d = (r.docDate ?: r.noteDate).take(10)
            return (q.from == null || d >= q.from.toString()) && (q.to == null || d <= q.to.toString())
        }
        fun typed(r: DocRow) = (q.types.isEmpty() || (r.type ?: Type.OTHER) in q.types) && (q.kinds.isEmpty() || r.kind in q.kinds)
        var strict = all.filter { typed(it) && inRange(it) }
        // Nothing of that type: look at close types (a receipt read as an invoice, a clinic letter read as a letter).
        if (strict.isEmpty() && q.types.isNotEmpty()) {
            val near = q.types.flatMap { ADJACENT[it].orEmpty() }.toSet()
            strict = all.filter { (it.type ?: Type.OTHER) in near && (q.kinds.isEmpty() || it.kind in q.kinds) && inRange(it) }
        }
        val scoredStrict = score(strict, q, rankedNoteIds)
        val scored = if (q.about.isNotEmpty() && scoredStrict.none { it.second.isNotEmpty() })
            score(all.filter { inRange(it) && (q.kinds.isEmpty() || it.kind in q.kinds) }, q, rankedNoteIds).filter { it.second.isNotEmpty() }.ifEmpty { scoredStrict }
        else scoredStrict
        // When some items mention the words asked about, show only those (not every other receipt).
        val shown = (if (scored.any { it.second.isNotEmpty() }) scored.filter { it.second.isNotEmpty() } else scored)
            .let { s -> if (q.newest) s.sortedByDescending { (r, _, _) -> (r.docDate ?: r.noteDate).take(10) + "|" + r.noteId.toString().padStart(9, '0') } else s }
        return shown.take(limit).map { (r, matched, _) -> toFound(r, matched, q) }
    }

    private fun score(rows: List<DocRow>, q: DocQuery, ranked: List<Long>): List<Triple<DocRow, List<String>, Double>> =
        rows.map { r ->
            val body = r.text.lowercase(); val head = listOfNotNull(r.title, r.merchant).joinToString(" ").lowercase()
            val matched = q.about.filter { w -> stem(w).let { s -> Regex("\\b${Regex.escape(s)}").containsMatchIn(body) || Regex("\\b${Regex.escape(s)}").containsMatchIn(head) } }
            val inHead = q.about.count { w -> Regex("\\b${Regex.escape(stem(w))}").containsMatchIn(head) }
            val rank = ranked.indexOf(r.noteId).let { if (it < 0) 0.0 else 2.0 / (1 + it) }
            val primary = if (q.primary != null && r.type == q.primary) 2.5 else 0.0
            val recency = (r.docDate ?: r.noteDate).take(10).replace("-", "").toDoubleOrNull()?.let { it / 1e9 } ?: 0.0
            Triple(r, matched, matched.size * 3.0 + inHead + rank + primary + recency)
        }.filter { q.about.isEmpty() || it.second.isNotEmpty() || ranked.take(5).contains(it.first.noteId) }
            .sortedByDescending { it.third }

    private fun stem(w: String) = w.removeSuffix("'s").let { if (it.length > 4 && it.endsWith("s")) it.dropLast(1) else it }

    private fun toFound(r: DocRow, matched: List<String>, q: DocQuery): FoundDoc {
        val date = (r.docDate ?: r.noteDate).take(10)
        val label = r.type?.let { app.brain2.core.data.NoteDoc.Type.label(it) } ?: when (r.kind) { Note.Kind.VOICE -> "Voice note"; Note.Kind.DOCUMENT -> "Document"; else -> "Photo" }
        val title = r.title ?: r.text.lines().firstOrNull { it.isNotBlank() }?.take(60) ?: label
        val snippet = snippetOf(r.text, matched)
        val why = buildList {
            add(label)
            add(runCatching { LocalDate.parse(date).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK)) }.getOrDefault(date))
            if (matched.isNotEmpty()) add("mentions " + matched.joinToString(", ") { "“$it”" })
        }.joinToString(" · ")
        return FoundDoc(r.noteId, r.kind, r.type, title, date, r.mediaPath, r.merchant, r.total,
            r.appointmentAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }, r.appointmentWhat, matched, snippet, why)
    }

    /** The line(s) of the recognised text around the first matched word (or the start), without Brain2's caption line. */
    private fun snippetOf(text: String, matched: List<String>): String {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("📷") && !it.startsWith("📄") && !it.matches(Regex("Page \\d+")) }
        val i = matched.firstNotNullOfOrNull { w -> lines.indexOfFirst { it.lowercase().contains(stem(w)) }.takeIf { it >= 0 } } ?: 0
        return lines.drop((i - 1).coerceAtLeast(0)).take(3).joinToString(" · ").take(180)
    }
}
