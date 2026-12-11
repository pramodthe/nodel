package app.nodel.maps

import java.util.Locale

/**
 * Walking questions, read and answered by rules: "How far is my dentist from home?", "How long is the walk to Boots?",
 * "Can I walk to Preston Park Surgery from Waitrose?". The distance comes from the user's own map ([Maps.walk]), so the
 * answer is worked out on the phone.
 */
object WalkRules {
    /**
     * A walking question: where to and, if it says, where from.
     *
     * @param from Null when the question doesn't say; the walk starts at home then.
     */
    data class Ask(val to: String, val from: String?)

    /** Metres a minute on foot (4.8 km/h). */
    const val PACE = 80.0

    // "from home", "from Waitrose" at the end, after the place.
    private const val FROM = "(?: from (.+?))?"
    private val PATTERNS = listOf(
        // How far is my dentist (away) (from home)?
        Regex("^how far(?: away)? is (?!it\\b)(.+?)(?: away)?$FROM$"),
        // How far is it (from home) to Boots? / How far to Boots?
        Regex("^how far is it(?: from (.+?))? to (.+)$"),
        Regex("^how far to (.+?)$FROM$"),
        // How long (does it take / would it take) to walk to Boots (from home)? / How long is the walk to Boots?
        Regex("^how long (?:does it take|would it take|will it take|is it|is the walk|to walk|is a walk)(?: me)?(?: to walk)? to (.+?)$FROM$"),
        Regex("^how many minutes(?: is it)?(?: to walk| walk| walking)? to (.+?)$FROM$"),
        // What's the walking distance (from home) to Boots? / Walking distance to Boots
        Regex("^(?:what(?:'s| is) the )?walking distance(?: from (.+?))? to (.+)$"),
        // Can I walk to Boots (from home)? / Is Boots within walking distance (of home)?
        Regex("^can i walk to (.+?)$FROM$"),
        Regex("^is (.+?) (?:within )?walking distance(?: (?:of|from) (.+?))?$"),
    )

    /**
     * Returns the walking question [question] asks, or null when it isn't one ("How far did I walk today?" isn't: it's
     * about the user's steps).
     */
    fun parse(question: String): Ask? {
        val q = question.trim().trimEnd('?', '.', '!').replace('’', '\'').replace(Regex("\\s+"), " ").lowercase(Locale.UK)
            .replace(Regex("\\s+(?:on foot|walking|by foot|please)$"), "")
        for ((i, r) in PATTERNS.withIndex()) {
            val m = r.matchEntire(q) ?: continue
            // Two patterns put "from" before "to".
            val (to, from) = if (i == 1 || i == 5) m.groupValues[2] to m.groupValues[1] else m.groupValues[1] to m.groupValues[2]
            val place = original(question, to.trim()).ifBlank { return null }
            return Ask(place, from.trim().takeIf { it.isNotEmpty() }?.let { original(question, it) })
        }
        return null
    }

    /**
     * Returns the answer for a walk found on the map.
     *
     * @param metres The walk along the streets; null when the map has no way on foot between them.
     * @param straight The distance in a straight line.
     */
    fun reply(to: String, from: String, metres: Double?, straight: Double): String = if (metres == null)
        "I couldn't find a way on foot from $from to $to on your map. They're ${distance(straight)} apart in a straight line."
    else "$to is a ${distance(metres)} walk from $from along your map's streets, about ${minutes(metres)} " +
        "(${distance(straight)} in a straight line)."

    /** "2.1 km", "350 m". */
    fun distance(m: Double) = if (m < 1000) "${((m / 10).toInt() * 10).coerceAtLeast(10)} m" else "%.1f km".format(Locale.UK, m / 1000)

    /** "26 min", "1 h 5 min": the short form, for a card's one line. */
    fun mins(m: Double): String {
        val total = Math.round(m / PACE).toInt().coerceAtLeast(1)
        return if (total < 60) "$total min" else "${total / 60} h" + if (total % 60 == 0) "" else " ${total % 60} min"
    }

    /** "26 minutes", "1 hour 5 minutes", "a minute". */
    fun minutes(m: Double): String {
        val total = Math.round(m / PACE).toInt().coerceAtLeast(1)
        if (total == 1) return "a minute"
        if (total < 60) return "$total minutes"
        val h = total / 60; val min = total % 60
        return (if (h == 1) "1 hour" else "$h hours") + if (min == 0) "" else " $min minutes"
    }

    // The words as the user wrote them (their capitals), found again in the question.
    private fun original(question: String, lower: String): String {
        val i = question.lowercase(Locale.UK).indexOf(lower)
        return if (i < 0) lower else question.substring(i, i + lower.length)
    }
}
