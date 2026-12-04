package app.brain2.health

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Reads the medicines on a prescription or repeat slip: each medicine's name, strength and form, the directions as
 * printed, the quantity, the date it was dispensed and the repeat date when one is printed. How many doses a day the
 * directions mean ("one tablet twice daily" → 2), and so when a supply runs out, is worked out here in code. Nothing
 * is guessed: a medicine without a strength isn't taken, and directions Brain2 can't count leave the supply unknown.
 * Pure, so it is unit-tested.
 */
object MedParser {
    /**
     * One medicine as printed.
     *
     * [perDay] is the doses a day the directions mean, or null when they can't be counted ("as directed").
     */
    data class Med(val name: String, val strength: String, val form: String?, val directions: String?, val perDay: Double?,
                   val quantity: Int?, val dispensed: LocalDate?, val repeatDue: LocalDate?) {
        /** For matching the same medicine across prescriptions: "Levetiracetam". */
        val key: String get() = name.lowercase().filter { it.isLetter() }

        /** When the supply runs out: the day dispensed plus the quantity over the doses a day. Null when either is unknown. */
        val runsOut: LocalDate? get() = if (dispensed != null && quantity != null && perDay != null && perDay > 0)
            dispensed.plusDays((quantity / perDay).toLong()) else null
    }

    private val FORM = "(?:film-coated |gastro-resistant |modified-release |prolonged-release |chewable |soft |dispersible |effervescent )?" +
        "(?:tablets?|capsules?|caps|tabs|oral solution|oral suspension|liquid|cream|ointment|gel|inhaler|patch(?:es)?|drops|nasal spray|spray|injection|sachets?|pessar(?:y|ies)|suppositor(?:y|ies))"
    private val STRENGTH = "\\d[\\d,.]*\\s?(?:mg|mcg|micrograms?|g|ml|mL|units?|unit|IU|%)(?:\\s?/\\s?\\d*\\s?(?:ml|mL|dose|actuation))?"
    private val MED = Regex("^([A-Z][A-Za-z]+(?:[ -][A-Za-z]+){0,3}?)\\s+($STRENGTH)\\s*($FORM)?\\b", RegexOption.IGNORE_CASE)
    private val NOT_A_MED = Regex("(?i)^(quantity|qty|take|use|apply|patient|repeat|dispensed|date|pharmacy|prescriber|dr|doctor|total|price|nhs|surgery|issue)\\b")
    private val QTY = Regex("(?i)\\b(?:quantity|qty|supply)\\s*[:=]?\\s*(\\d{1,4})\\b")
    private val QTY_ALONE = Regex("^(\\d{1,4})\\s*(?:x\\s*)?(?:tablets?|capsules?|caps|tabs|sachets?)?$", RegexOption.IGNORE_CASE)
    private val DIRECTIONS = Regex("(?i)^(?:take|apply|use|inhale|insert|dissolve|chew|spray|put|one|two|three|half|1|2|3)\\b.*\\b(?:daily|a day|each day|every day|per day|at night|night|morning|evening|hours|hourly|weekly|a week|bd|tds|qds|od|nocte|mane)\\b.*")
    private val REPEAT = Regex("(?i)(?:repeat|next due|re-?order|reorder|due)\\D{0,30}?(\\d{1,2}/\\d{1,2}/20\\d\\d|\\d{1,2} [A-Za-z]{3,9} 20\\d\\d)")
    private val DISPENSED = Regex("(?i)(?:dispensed|issued|supplied|date)\\D{0,6}(\\d{1,2}/\\d{1,2}/20\\d\\d|\\d{1,2} [A-Za-z]{3,9} 20\\d\\d)")

    /** The medicines in a prescription's [text] (rows joined with " | ", or plain lines). [fallbackDate]: when it was dispensed if not printed. */
    fun parse(text: String, fallbackDate: LocalDate? = null): List<Med> {
        val cells = text.lines().flatMap { it.split(" | ") }.map { it.trim() }.filter { it.isNotEmpty() }
        val dispensed = DISPENSED.find(text)?.let { date(it.groupValues[1]) } ?: fallbackDate
        val printedRepeat = REPEAT.find(text)?.let { date(it.groupValues[1]) }
        val out = mutableListOf<Med>()
        var cur: Med? = null
        fun flush() { cur?.let { out += it }; cur = null }
        for (c in cells) {
            val m = MED.find(c)
            if (m != null && !NOT_A_MED.containsMatchIn(c)) {
                flush()
                cur = Med(m.groupValues[1].trim().replaceFirstChar { it.uppercase() }, m.groupValues[2].replace(Regex("\\s+"), " ").trim(),
                    m.groupValues[3].trim().ifBlank { null }?.lowercase(), null, null, null, dispensed, null)
                // Directions or a quantity on the same cell after the medicine.
                val rest = c.substring(m.range.last + 1).trim()
                if (rest.isNotEmpty()) cur = apply(cur!!, rest)
                continue
            }
            cur = cur?.let { apply(it, c) }
        }
        flush()
        // A single printed repeat date belongs to the medicines on the slip that don't have their own.
        return out.map { if (it.repeatDue == null && printedRepeat != null) it.copy(repeatDue = printedRepeat) else it }.distinctBy { it.key }
    }

    private fun apply(m: Med, c: String): Med {
        var r = m
        QTY.find(c)?.let { if (r.quantity == null) r = r.copy(quantity = it.groupValues[1].toInt()) }
        if (r.quantity == null) QTY_ALONE.find(c)?.let { r = r.copy(quantity = it.groupValues[1].toInt()) }
        if (r.directions == null && DIRECTIONS.matches(c)) r = r.copy(directions = c.trim().trimEnd('.'), perDay = perDay(c))
        REPEAT.find(c)?.let { r = r.copy(repeatDue = date(it.groupValues[1])) }
        return r
    }

    private val WORDS = mapOf("half" to 0.5, "one" to 1.0, "a" to 1.0, "an" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "1" to 1.0, "2" to 2.0, "3" to 3.0, "4" to 4.0)

    /** Doses a day from directions: "one tablet twice daily" → 2, "two capsules three times a day" → 6, "as directed" → null. */
    fun perDay(directions: String): Double? {
        val d = directions.lowercase()
        val amount = Regex("\\b(half|one|two|three|four|1|2|3|4)\\s+(?:tablets?|capsules?|caps|tabs|puffs?|drops?|sachets?|sprays?|5\\s?ml)").find(d)
            ?.let { WORDS[it.groupValues[1]] } ?: 1.0
        val times = when {
            Regex("\\b(four times|qds)\\b").containsMatchIn(d) -> 4.0
            Regex("\\b(three times|tds)\\b").containsMatchIn(d) -> 3.0
            Regex("\\b(twice|two times|bd)\\b").containsMatchIn(d) -> 2.0
            Regex("\\bevery (\\d{1,2}) hours\\b").find(d) != null -> 24.0 / Regex("\\bevery (\\d{1,2}) hours\\b").find(d)!!.groupValues[1].toDouble()
            Regex("\\b(once a week|weekly|each week)\\b").containsMatchIn(d) -> 1.0 / 7
            Regex("\\b(once|daily|a day|each day|every day|per day|at night|each night|in the morning|each morning|nocte|mane|od)\\b").containsMatchIn(d) -> 1.0
            else -> return null
        }
        return amount * times
    }

    private val LONG = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
    private val SHORT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

    private fun date(s: String): LocalDate? {
        Regex("^(\\d{1,2})/(\\d{1,2})/(20\\d\\d)$").find(s.trim())?.let { m ->
            return runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
        }
        return runCatching { LocalDate.parse(s.trim(), LONG) }.getOrNull() ?: runCatching { LocalDate.parse(s.trim(), SHORT) }.getOrNull()
    }
}
