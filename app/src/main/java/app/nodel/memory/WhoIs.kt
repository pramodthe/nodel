package app.nodel.memory

import app.nodel.core.privacy.NameSpotter

/**
 * "Who is Priya?", answered on the phone straight from the context graph: what memory knows about that person, each
 * fact with the exact words it came from. No model and no network, so it is instant, works offline and sends nothing.
 *
 * Only questions about a person memory knows come here; anything else (or a name memory doesn't know) goes to the
 * memory agent as before.
 */
object WhoIs {
    private val ASKS = Regex("^\\s*(?:who(?:'s| is| was)|whos|tell me about)\\s+(.+?)\\s*\\??\\s*$", RegexOption.IGNORE_CASE)

    /**
     * Returns the name [question] asks about, e.g. "Priya" for "Who is Priya?"; null if it isn't a who-is question.
     * "Who is my sister?" gives "my sister", which matches only if memory knows that alias.
     */
    fun asks(question: String): String? =
        ASKS.find(question.replace('’', '\''))?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!')?.takeIf { it.isNotBlank() && it.length <= 40 }

    /**
     * Returns [name] as it should read: a person or place learned from a voice note in lower case ("aunt carol") gets
     * capitals ("Aunt Carol"); anything else is kept as stored.
     */
    fun display(name: String, type: String?): String =
        if (type in setOf("PERSON", "LOCATION") && name == name.lowercase()) name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        else name

    /** A person in memory: [name] as stored, and what else they are called. */
    data class Person(val name: String, val aliases: List<String>)

    /** One fact: "[source] [type] [target]", with the [quote] it came from. */
    data class Fact(val source: String, val type: String, val target: String, val quote: String?)

    /**
     * Returns the people in [people] that [asked] names: by name or alias, ignoring case and punctuation ("Dr Okafor"
     * is "Dr. Okafor"), or by the name a learned sentence opener hides ("Paid Priya" is Priya).
     */
    fun matches(asked: String, people: List<Person>): List<Person> {
        // Punctuation doesn't matter: "Who is Dr Okafor?" is about "Dr. Okafor".
        fun bare(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), "").replace(Regex("\\s+"), " ").trim()
        val a = bare(asked.trim().removePrefix("the "))
        return people.filter { p ->
            bare(p.name) == a || p.aliases.any { bare(it) == a } || NameSpotter.tidy(p.name, "person")?.let(::bare) == a
        }
    }

    /**
     * What memory knows about one person, for the answer's text and its profile card.
     *
     * @property name The name as it reads, e.g. "Priya".
     * @property also What else they're called, at most two, e.g. ["best friend"]. Empty if nothing.
     * @property lines One per fact, most telling first, at most six: the sentence ("Priya knows you") and the user's
     *   own words it came from, if memory kept them.
     * @property more How many more facts there are beyond [lines]; 0 if none.
     * @property summary Who they are in a sentence from the user's notes ("Daniel is a sound engineer…", see
     *   [WhoIsModel]), without citation marks; null if the notes didn't say.
     */
    data class Profile(val name: String, val also: List<String>, val lines: List<Pair<String, String?>>, val more: Int,
                       val summary: String? = null)

    /**
     * Returns the answer, e.g. "Priya: your best friend.\n• Priya knows you: “Priya is my best friend”".
     *
     * @param asked The name as asked, e.g. "Priya".
     * @param who The matching people, from [matches]; their facts are listed together.
     * @param facts Every current fact in memory.
     * @return The answer; null if memory knows nothing about them (then the memory agent answers instead).
     */
    fun answer(asked: String, who: List<Person>, facts: List<Fact>): String? = profile(asked, who, facts)?.let(::text)

    /**
     * Returns [p] as text: who they are (the sentence from the notes, or else the name and what they're called), then one
     * line per fact with its quote.
     */
    fun text(p: Profile): String {
        // The sentence starts with the name already ("Priya is your friend."): the name alone before it read "Priya. Priya is…".
        val head = p.summary ?: (p.name + if (p.also.isNotEmpty()) ": your ${p.also.joinToString(", ")}." else ".")
        val lines = p.lines.joinToString("\n") { (sentence, quote) ->
            "• " + sentence + (quote?.let { q -> ": “${q.take(90)}${if (q.length > 90) "…" else ""}”" } ?: "")
        }
        val more = if (p.more > 0) "\n…and ${p.more} more in Memory." else ""
        return "$head\n$lines$more"
    }

    /**
     * Returns what memory knows about the person [asked] names, for the answer and the profile card.
     *
     * @param asked The name as asked, e.g. "Priya".
     * @param who The matching people, from [matches]; their facts are listed together.
     * @param facts Every current fact in memory.
     * @return The profile; null if memory knows nothing about them.
     */
    fun profile(asked: String, who: List<Person>, facts: List<Fact>): Profile? {
        if (who.isEmpty()) return null
        val names = who.map { it.name.lowercase() }.toSet()
        // A relation word learned as a person ("sister") names nobody: its facts say nothing.
        fun nobody(n: String) = ' ' !in n.trim() && app.nodel.core.privacy.NameSpotter.isGeneric(n.trim())
        val about = facts.filter { (it.source.lowercase() in names || it.target.lowercase() in names) && !nobody(it.source) && !nobody(it.target) }
            // Who they are to the user and where they work or live first; then facts with the person as subject, then
            // facts with a quote.
            .sortedWith(compareBy({ rank(it.type) }, { it.source.lowercase() !in names }, { it.quote.isNullOrBlank() }))
        if (about.isEmpty()) return null
        val display = who.firstOrNull { it.name.equals(asked, true) }?.name ?: NameSpotter.tidy(who.first().name, "person") ?: who.first().name
        val also = who.flatMap { it.aliases }.map { it.trim() }.filter { it.isNotBlank() && !it.equals(display, true) }.distinctBy { it.lowercase() }
        // One line per fact as it reads ("Priya" and "Paid Priya" are both Priya), the quoted one kept when there are two.
        val rendered = about.map { f -> "${person(f.source, names, display)} ${verb(f.type)} ${person(f.target, names, display)}" to f.quote?.trim()?.takeIf { it.isNotBlank() } }
            .groupBy { it.first.lowercase() }.values.map { same -> same.firstOrNull { it.second != null } ?: same.first() }
        if (rendered.isEmpty()) return null
        // Facts a small model readily over-reads ("plans to visit Bond Street", "likes you") are shown only to fill the
        // card up to [MIN] lines; the rest are counted in "more".
        val vague = about.filter { rank(it.type) == 2 }.map { f -> "${person(f.source, names, display)} ${verb(f.type)} ${person(f.target, names, display)}".lowercase() }.toSet()
        val solid = rendered.filter { it.first.lowercase() !in vague }
        val shown = (solid + rendered.filter { it.first.lowercase() in vague }.take(maxOf(0, MIN - solid.size))).take(MAX)
        return Profile(display, also.take(2), shown, maxOf(0, rendered.size - shown.size))
    }

    private const val MAX = 4
    private const val MIN = 2
    // 0: who someone is to the user and what they do; 2: what a small model readily over-reads; 1: the rest.
    private val TIES = setOf("PARENT_OF", "SIBLING_OF", "PARTNER_OF", "RELATIVE_OF", "EMPLOYED_BY", "MEMBER_OF", "RESIDES_AT", "MANAGES")
    private val VAGUE = setOf("LIKES", "USES", "PLANS_TO_VISIT", "INTERESTED_IN", "VISITED", "PARTICIPATED_IN", "LOCATED_AT", "NEAR")
    private fun rank(type: String) = when (type) { in TIES -> 0; in VAGUE -> 2; else -> 1 }

    // The user is "you"; the person asked about goes by the name as asked ("Priya", not "Paid Priya").
    private fun person(name: String, asked: Set<String>, display: String) = when {
        name.equals("user", true) -> "you"
        name.lowercase() in asked -> display
        else -> name
    }

    // "SIBLING_OF" → "sibling of", "RESIDES_AT" → "lives at".
    private fun verb(type: String) = MemoryGraph.verb(type)
}
