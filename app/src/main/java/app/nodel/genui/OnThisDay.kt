package app.nodel.genui

import app.nodel.AppGraph
import app.nodel.history.HistoryRules
import app.nodel.memory.NodelMemory
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "On this day" on Home, by rule: what the user wrote a month, 3 months, 6 months or a year ago today (the nearest note
 * within 2 days of that day), and since then, how often the people and things that note names came up, and the latest.
 * No model: the note's own words, and who it names by memory's names for them.
 */
object OnThisDayRules {
    /** How far back, and how it's said. */
    val AGO = listOf(1L to "A month ago", 3L to "3 months ago", 6L to "6 months ago", 12L to "A year ago")
    /** At most this many memories on Home. */
    const val MAX = 2
    /** How far from the very day a note may be. */
    const val SLACK = 2L

    /**
     * Returns the notes for [today]: for each of [AGO], the note nearest that day, within [SLACK] days; at most [MAX],
     * the most recent first.
     */
    fun pick(notes: List<HistoryRules.Mention>, today: LocalDate): List<Pair<String, HistoryRules.Mention>> =
        AGO.mapNotNull { (months, label) ->
            val day = today.minusMonths(months)
            notes.filter { kotlin.math.abs(it.day.toEpochDay() - day.toEpochDay()) <= SLACK }
                .minByOrNull { kotlin.math.abs(it.day.toEpochDay() - day.toEpochDay()) }?.let { label to it }
        }.distinctBy { it.second }.take(MAX)

    /**
     * Returns what came of someone or something the old note names: "Since then, Dr Okafor came up once more, on Wed
     * 18 Nov: “…”". Null when nothing later names them.
     */
    fun since(name: String, later: List<HistoryRules.Mention>, names: Collection<String>, today: LocalDate): String? {
        val last = later.lastOrNull() ?: return null
        val times = if (later.size == 1) "once more" else "${later.size} more times"
        return "Since then, $name came up $times, ${if (later.size == 1) "on" else "last on"} ${HistoryRules.day(last.day, today)}: " +
            "“${HistoryRules.sentence(last.text, names) ?: HistoryRules.opening(last.text)}”"
    }

    /**
     * Returns the card: per memory, a line with the note's opening and, when one is known, a line of what came since.
     * Null when no note is near any of those days. [key] "otd:<today>": "Got it" hides it for the day.
     *
     * @param picked Each memory with its "since" line, if any.
     */
    fun review(today: LocalDate, picked: List<Triple<String, HistoryRules.Mention, String?>>): WeekRules.Review? {
        if (picked.isEmpty()) return null
        val lines = picked.flatMap { (ago, m, since) ->
            listOfNotNull(WeekRules.Line("then", "$ago, on ${HistoryRules.day(m.day, today)}: “${HistoryRules.opening(m.text)}”"),
                since?.let { WeekRules.Line("changed", it) })
        }
        return WeekRules.Review("otd:$today", "On this day, ${today.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))}", lines)
    }
}

/** Gathers "On this day" from the user's dated notes and the names memory has for the people and things they name. */
class OnThisDay(private val g: AppGraph) {
    /** Returns the card for [today], or null when no note is near those days. */
    suspend fun review(today: LocalDate): WeekRules.Review? {
        val notes = g.db.notes().written().mapNotNull { n -> runCatching { LocalDate.parse(n.noteDate) }.getOrNull()?.let { HistoryRules.Mention(it, n.text) } }
        val picked = OnThisDayRules.pick(notes, today)
        if (picked.isEmpty()) return null
        val known = names()
        return OnThisDayRules.review(today, picked.map { (ago, m) ->
            // The first person, organisation or place the note names that later notes name too.
            val since = known.filter { (_, all) -> all.any { HistoryRules.mentions(m.text, it) } }
                // Where the note first names them, by a name's last word ("Okafor" of "Dr Okafor", written "Dr. Okafor").
                .sortedBy { (_, all) -> all.mapNotNull { n -> n.split(' ').last().takeIf { it.length >= 3 }
                    ?.let { w -> Regex("(?<![\\p{L}])" + Regex.escape(w) + "(?![\\p{L}])", RegexOption.IGNORE_CASE).find(m.text)?.range?.first } }.minOrNull() ?: Int.MAX_VALUE }
                .firstNotNullOfOrNull { (name, all) ->
                    val later = notes.filter { it.day.isAfter(m.day) && !it.day.isAfter(today) && all.any { n -> HistoryRules.mentions(it.text, n) } }
                    OnThisDayRules.since(name, later, all, today)
                }
            Triple(ago, m, since)
        })
    }

    // People, organisations and places memory knows, each with all its names (other names, entities merged into it).
    private suspend fun names(): List<Pair<String, List<String>>> = g.memory.use { m ->
        m.client.db.runRaw("""
            MATCH (e:Entity {user_id: ${'$'}u}) WHERE e.type IN ['PERSON', 'ORGANIZATION', 'LOCATION'] AND toLower(e.name) <> 'user'
              AND NOT (e)-[:MERGED_INTO]->()
            OPTIONAL MATCH (x:Entity)-[:MERGED_INTO]->(e)
            RETURN e.name AS name, coalesce(e.aliases, []) AS aliases, collect(x.name) AS merged
        """.trimIndent(), mapOf("u" to NodelMemory.USER))
    }.mapNotNull { r ->
        val name = (r["name"] as? String)?.takeIf { it.length >= 3 && it.none(Char::isDigit) } ?: return@mapNotNull null
        name to (listOf(name) + (r["aliases"] as? List<*>).orEmpty() + (r["merged"] as? List<*>).orEmpty()).filterIsInstance<String>()
            .map { it.trim() }.filter { it.length >= 3 }.distinctBy { it.lowercase() }
    }
}
