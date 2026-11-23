package app.brain2.retrieval

/**
 * Answer verifier (R7.3, R9.7, task 25): every number, amount, date or time in a sentence must appear in
 * the evidence that sentence cites; leftover privacy tokens mean rehydration failed. Pure — unit-tested.
 */
object Verifier {
    private val CITE = Regex("\\[(\\d{1,2})]")
    private val TOKEN = Regex("\\[(PERSON|PLACE|ORG|PROJECT|HEALTH|THING|EMAIL|URL|CARD|PHONE|POSTCODE|ADDRESS|NUMBER)_\\d+]")
    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    /** £24, £1,800, 9pm, 2:40pm, 28th, 2026-10-30, plain numbers ≥ 2 digits. */
    private val CHECKABLE = Regex("£\\s?\\d[\\d,]*(?:\\.\\d{2})?|\\b\\d{1,2}(?::\\d{2})?\\s?(?:am|pm)\\b|\\b\\d{4}-\\d{2}-\\d{2}\\b|\\b\\d{1,2}(?:st|nd|rd|th)\\b|\\b\\d{2,}\\b", RegexOption.IGNORE_CASE)

    /** Returns the claims that could not be verified (empty = verified). [sources] maps citation number → evidence text. */
    fun check(answer: String, sources: Map<Int, String>): List<String> {
        val problems = mutableListOf<String>()
        TOKEN.findAll(answer).forEach { problems += it.value }
        for (sentence in answer.split(Regex("(?<=[.!?])\\s+"))) {
            val cited = CITE.findAll(sentence).map { it.groupValues[1].toInt() }.toList()
            if (cited.isEmpty()) continue
            val evidence = normalize(cited.mapNotNull { sources[it] }.joinToString(" "))
            CHECKABLE.findAll(CITE.replace(sentence, "")).map { it.value }.forEach { v ->
                if (!supported(v, evidence)) problems += v.trim()
            }
        }
        return problems.distinct()
    }

    private fun supported(value: String, evidence: String): Boolean {
        val v = normalize(value)
        if (evidence.contains(v)) return true
        // Ordinals: "28th" is supported by "28" / "the 28th"; ISO dates by "28 october" / "28/10".
        Regex("^(\\d{1,2})(st|nd|rd|th)$").find(v)?.let { return Regex("\\b${it.groupValues[1]}\\b").containsMatchIn(evidence) }
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(v)?.let { m ->
            val day = m.groupValues[3].toInt(); val month = MONTHS[m.groupValues[2].toInt() - 1]
            return evidence.contains(m.value) || (Regex("\\b$day\\b").containsMatchIn(evidence) && (evidence.contains(month) || evidence.contains(month.take(3))))
        }
        // "9pm" vs "9 pm" vs "21:00"
        Regex("^(\\d{1,2})(?::(\\d{2}))?\\s?(am|pm)$").find(v)?.let { m ->
            val h = m.groupValues[1]
            return Regex("\\b$h(?::\\d{2})?\\s?${m.groupValues[3]}\\b").containsMatchIn(evidence)
        }
        return false
    }

    /** Lowercase, "£1,800" → "£1800", "£ 24" → "£24", "£24.00" ≡ "£24". */
    private fun normalize(s: String) = s.lowercase().replace(Regex("(\\d),(\\d{3})"), "$1$2").replace(Regex("£\\s+"), "£")
        .replace(Regex("(£\\d+)\\.00\\b"), "$1")
}
