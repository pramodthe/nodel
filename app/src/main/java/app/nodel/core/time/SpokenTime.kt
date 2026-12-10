package app.nodel.core.time

/**
 * Times of day as people say them, and as speech recognition writes them, turned into the digits [DateResolver] and the
 * Plans reader read: "at ten" → "at 10", "half past six" → "6:30", "quarter to nine" → "8:45", "at seven thirty" →
 * "at 7:30", "eleven o'clock" → "at 11", "at 10.30" → "at 10:30", "9 p.m." → "9 pm". LFM3-Omni's speech recognition
 * writes an hour in words as often as in digits, and minutes after a dot.
 *
 * Only where a time is meant: after "at", before am, pm or o'clock, and in "half past" and "quarter to". "In one week",
 * "at one point" and "£12.50" are left as they are. Hours only from one to twelve, and minutes only as fifteen, thirty
 * and forty-five in words ("seven twenty" isn't read).
 */
object SpokenTime {
    private val WORDS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
    private val HOUR = "(\\d{1,2}|${WORDS.joinToString("|")})"
    private const val MINUTES = "(fifteen|thirty|forty[ -]five)"
    // Words after "at one" that make it something other than a time ("at one point", "at one of them").
    private const val NOT_A_TIME = "(?!\\s+(?:point|of|time|stage|another|or|and a half|end|go|glance|least|once|with)\\b)"

    private val AM_PM = Regex("\\b([ap])\\.m\\b\\.?", RegexOption.IGNORE_CASE)
    private val QUARTER_PAST = Regex("\\b(?:a )?quarter past $HOUR\\b", RegexOption.IGNORE_CASE)
    private val HALF_PAST = Regex("\\bhalf past $HOUR\\b", RegexOption.IGNORE_CASE)
    private val QUARTER_TO = Regex("\\b(?:a )?quarter to $HOUR\\b", RegexOption.IGNORE_CASE)
    private val O_CLOCK = Regex("\\b(?:at )?$HOUR o'?clock\\b", RegexOption.IGNORE_CASE)
    private val AT_HOUR_MINUTES = Regex("\\bat $HOUR[ -]$MINUTES\\b", RegexOption.IGNORE_CASE)
    private val HOUR_MINUTES_AM_PM = Regex("\\b$HOUR[ -]$MINUTES ?([ap]m)\\b", RegexOption.IGNORE_CASE)
    // Digits before am or pm are read already ("9pm"); only an hour in words is changed.
    private val HOUR_AM_PM = Regex("\\b(${WORDS.joinToString("|")}) ?([ap]m)\\b", RegexOption.IGNORE_CASE)
    private val AT_HOUR = Regex("\\bat $HOUR\\b(?![:.]\\d)$NOT_A_TIME", RegexOption.IGNORE_CASE)
    private val AT_DOT = Regex("\\bat (\\d{1,2})\\.([0-5]\\d)\\b(?!\\.\\d)", RegexOption.IGNORE_CASE)
    private val DOT_AM_PM = Regex("\\b(\\d{1,2})\\.([0-5]\\d) ?([ap]m)\\b", RegexOption.IGNORE_CASE)

    /**
     * [text] with each spoken time written in digits; the rest is unchanged, case included. A time with minutes is
     * then read as written, as a typed "6:30" is ([DateResolver]: the morning); a bare hour from 1 to 7 is the evening.
     *
     * @param text Any text, e.g. "Remind me to call the dentist tomorrow at ten."
     * @return The text with its times in digits, e.g. "Remind me to call the dentist tomorrow at 10."; the same text when
     *     it has none.
     */
    fun digits(text: String): String = text
        .replace(AM_PM) { it.groupValues[1].lowercase() + "m" }
        .replace(QUARTER_PAST) { "${hour(it.groupValues[1])}:15" }
        .replace(HALF_PAST) { "${hour(it.groupValues[1])}:30" }
        .replace(QUARTER_TO) { hour(it.groupValues[1]).let { h -> "${if (h == 1) 12 else h - 1}:45" } }
        .replace(O_CLOCK) { "at ${hour(it.groupValues[1])}" }
        .replace(AT_HOUR_MINUTES) { "at ${hour(it.groupValues[1])}:${minutes(it.groupValues[2])}" }
        .replace(HOUR_MINUTES_AM_PM) { "${hour(it.groupValues[1])}:${minutes(it.groupValues[2])} ${it.groupValues[3].lowercase()}" }
        .replace(HOUR_AM_PM) { "${hour(it.groupValues[1])} ${it.groupValues[2].lowercase()}" }
        .replace(AT_HOUR) { "at ${hour(it.groupValues[1])}" }
        .replace(AT_DOT) { "at ${it.groupValues[1]}:${it.groupValues[2]}" }
        .replace(DOT_AM_PM) { "${it.groupValues[1]}:${it.groupValues[2]} ${it.groupValues[3].lowercase()}" }

    private fun hour(h: String) = WORDS.indexOf(h.lowercase()).let { if (it >= 0) it + 1 else h.toInt() }

    private fun minutes(m: String) = when (m.lowercase()) { "fifteen" -> "15"; "thirty" -> "30"; else -> "45" }
}
