package app.brain2.memory

import app.brain2.core.privacy.NameSpotter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/**
 * Memory's graph as Brain2's cards read it: the people, places and things memory knows, and the facts between them,
 * each with the day it holds from, the user's own words, and the note it came from.
 *
 * Built from relate-memory's graph data (the same data the memory viewer draws) with [parse]. Pure, so it is
 * unit-tested; reading the memory file is [NoteMemory.graph]'s job.
 *
 * @property entities Everything memory knows by name, the user included (marked [Entity.you]).
 * @property facts Every fact, current and replaced; see [Fact.current].
 */
class MemoryGraph(val entities: List<Entity>, val facts: List<Fact>, val preferences: List<Preference> = emptyList()) {
    /**
     * Something the user likes, dislikes or wants, in memory's words, e.g. "wants to work for Google as an AI researcher".
     *
     * @property origin Where memory learned it, e.g. "source:me:said-1764…".
     */
    data class Preference(val id: String, val category: String?, val text: String, val current: Boolean, val origin: String?)

    /**
     * Something memory knows by name.
     *
     * @property type PERSON, LOCATION, ORGANIZATION, EVENT or OBJECT.
     * @property aliases What else the user calls it, e.g. "best friend".
     * @property you True for the user themself.
     */
    data class Entity(val id: String, val name: String, val type: String, val aliases: List<String>, val you: Boolean)

    /**
     * One fact: "[source] [type] [target or value]".
     *
     * @property from The day it holds from (or was said), if memory has one.
     * @property current False if it ended or a later fact replaced it.
     * @property replacedBy The id of the fact that replaced it, if any.
     * @property quote The user's own words it came from, if memory kept them.
     * @property noteId The Brain2 note it was learned from, if it came from a note.
     * @property origin Where memory learned it, as memory names it, e.g. "source:me:note-206" or "source:me:said-1764…".
     */
    data class Fact(
        val id: String, val type: String, val source: String, val target: String?, val value: String?, val from: LocalDate?,
        val current: Boolean, val replacedBy: String?, val quote: String?, val noteId: Long?, val origin: String? = null,
    )

    private val byId = entities.associateBy { it.id }
    private val factById = facts.associateBy { it.id }

    /** The user, if memory knows who they are. */
    val you: Entity? = entities.firstOrNull { it.you }

    /** Returns the entity with [id]; null if there is none. */
    fun entity(id: String?): Entity? = id?.let { byId[it] }

    /** Returns the fact with [id]; null if there is none. */
    fun fact(id: String?): Fact? = id?.let { factById[it] }

    /**
     * The people memory knows, the user left out, each once under the name it reads as ("Paid Priya" is Priya).
     * A relation word learned as a person ("sister") is not a person.
     */
    val people: List<Entity> by lazy {
        // A name learned from a sentence's opening verb that names no one ("Told") is not a person, and the user's own
        // name ("my name is Pramod": user ALIAS_OF Pramod) is the user.
        entities.filter { it.type == "PERSON" && !it.you && !generic(it.name) && NameSpotter.tidy(it.name, "person") != null && it.id !in yourNames }
            .distinctBy { display(it).lowercase() }
    }

    // The entities that are the user's own name: what "user ALIAS_OF …" points at.
    private val yourNames: Set<String> by lazy {
        val me = entities.filter { it.you }.map { it.id }.toSet()
        facts.filter { it.type == "ALIAS_OF" && it.current && (it.source in me || it.target in me) }.mapNotNull { if (it.source in me) it.target else it.source }.toSet()
    }

    private val shown = HashMap<String, String>()

    /** Returns how [e] reads: "You" for the user, the tidied name for a person, capitals for a lower-case name. */
    fun display(e: Entity): String = shown.getOrPut(e.id) {
        when {
            e.you -> "You"
            e.type == "PERSON" -> WhoIs.display(NameSpotter.tidy(e.name, "person") ?: e.name, e.type)
            else -> WhoIs.display(e.name, e.type)
        }
    }

    private val byShownName by lazy { entities.groupBy({ display(it).lowercase() }, { it.id }).mapValues { it.value.toSet() } }

    /** Returns the name of the entity with [id] as it reads; null if there is none. */
    fun nameOf(id: String?): String? = entity(id)?.let(::display)

    /** Every entity that reads as [e] does (the same person learned twice, e.g. "Priya" and "Paid Priya"). */
    fun same(e: Entity): Set<String> = byShownName[display(e).lowercase()] ?: setOf(e.id)

    /** Returns the facts about [e] (as source or target), current ones only unless [all], newest first. */
    fun factsOf(e: Entity, all: Boolean = false): List<Fact> {
        val ids = same(e)
        return facts.filter { (it.source in ids || it.target in ids) && (all || it.current) }
            .sortedByDescending { it.from ?: LocalDate.MIN }
    }

    /**
     * Returns [f] as a sentence, e.g. "Priya booked tickets", "You live at Brighton".
     *
     * @return The sentence; null if its source is unknown.
     */
    fun sentence(f: Fact): String? {
        // The user's own name reads from the user's side, whichever way memory stored it: "You are called Pramod".
        // Memory may fold the name into the user's own aliases and drop the other entry: then the alias is the name.
        if (f.type == "ALIAS_OF") {
            val me = entity(f.source)?.takeIf { it.you } ?: entity(f.target)?.takeIf { it.you }
            if (me != null) {
                val other = entity(if (me.id == f.source) f.target else f.source)?.let(::display) ?: me.aliases.lastOrNull()
                return other?.let { "You are called $it" }
            }
        }
        // A relative reads as the family word memory kept as their alias: "Annan is your aunt"; else "your relative".
        if (f.type == "RELATIVE_OF") {
            val s = entity(f.source) ?: return null
            val t = entity(f.target) ?: return null
            val other = if (s.you) t else s
            val role = aliasesOf(other).map { it.lowercase().removePrefix("my ").trim() }.firstOrNull { KIN.matches(it) } ?: "relative"
            return if (s.you || t.you) "${display(other)} is your $role" else "${display(s)} is a relative of ${display(t)}"
        }
        // A manager: "Priya is your manager", "You manage Ben", "Priya manages Ben".
        if (f.type == "MANAGES") {
            val s = entity(f.source) ?: return null
            val t = entity(f.target) ?: return null
            return if (t.you) "${display(s)} is your manager" else if (s.you) "You manage ${display(t)}" else "${display(s)} manages ${display(t)}"
        }
        // Family reads as what they are to the other person: "Anna is your sibling", "Anna is a sibling of Tom".
        FAMILY[f.type]?.let { role ->
            val s = nameOf(f.source) ?: return null
            val t = entity(f.target) ?: return null
            return if (t.you) "$s is your $role" else if (entity(f.source)?.you == true) "You are a $role of ${display(t)}" else "$s is a $role of ${display(t)}"
        }
        val source = nameOf(f.source) ?: return null
        val target = entity(f.target)?.let { if (it.you) "you" else display(it) } ?: f.value?.takeIf { it.isNotBlank() } ?: return null
        // A role reads with its article: "You work as an engineer", "You want to be an AI researcher".
        val role = f.type in setOf("WORKS_AS", "WANTS_TO_BE") && entity(f.target)?.type != "PERSON"
        return "$source ${verb(f.type, source == "You")} ${if (role) article(target) + " " + target else target}"
    }

    /**
     * Returns the people named in [text], by name or alias as whole words, ignoring case, in the order [text] names
     * them. A name inside a longer one is the longer one's: "Aunt Carol" is not also "Carol". Empty if none.
     */
    fun peopleIn(text: String): List<Entity> {
        val t = text.lowercase()
        val hits = people.mapNotNull { p ->
            (listOf(display(p)) + aliasesOf(p).filter { ' ' in it || !generic(it) }).filter { it.length >= 2 }
                .mapNotNull { n -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n.lowercase()) + "(?![\\p{L}\\p{N}])").find(t)?.range }
                .maxByOrNull { it.last - it.first }?.let { p to it }
        }
        return hits.filter { (_, r) -> hits.none { (_, o) -> o.first <= r.first && o.last >= r.last && o.last - o.first > r.last - r.first } }
            .sortedBy { it.second.first }.map { it.first }
    }

    /** Returns what the user calls [e], across every entry that reads as [e], e.g. ["best friend"]. Empty if nothing. */
    fun aliasesOf(e: Entity): List<String> =
        same(e).mapNotNull { entity(it) }.flatMap { it.aliases }.map { it.trim() }.filter { it.isNotBlank() && !it.equals(display(e), true) }
            .distinctBy { it.lowercase() }

    /**
     * Returns the shortest chain of current facts from [a] to [b]: each step the entity reached and how it connects
     * to the one before, e.g. [(Priya, ""), (Daniel, "knows")]. Null if they aren't connected within [maxSteps].
     */
    fun path(a: Entity, b: Entity, maxSteps: Int = 4): List<Pair<Entity, String>>? {
        val start = same(a); val goal = same(b)
        val edges = facts.filter { it.current && it.target != null }
        val prev = HashMap<String, Pair<String, String>>()
        var frontier = start.toList(); val seen = start.toMutableSet()
        repeat(maxSteps) {
            val next = mutableListOf<String>()
            for (id in frontier) for (f in edges) {
                val other = when (id) { f.source -> f.target!!; f.target -> f.source; else -> continue }
                if (!seen.add(other)) continue
                prev[other] = id to verb(f.type, false)
                if (other in goal) {
                    val steps = mutableListOf<Pair<Entity, String>>()
                    var cur = other
                    // A fact can name an entity memory dropped (no name): then there is no path to show.
                    while (cur !in start) { val (p, how) = prev.getValue(cur); steps += (entity(cur) ?: return null) to how; cur = p }
                    steps += (entity(cur) ?: return null) to ""
                    return steps.reversed()
                }
                next += other
            }
            frontier = next
        }
        return null
    }

    companion object {
        private val NOTE = Regex("note-(\\d+)")
        private val FAMILY = mapOf("SIBLING_OF" to "sibling", "PARENT_OF" to "parent", "PARTNER_OF" to "partner")
        // Family words a relative's alias may be ("aunt", "grandma", "mother-in-law").
        private val KIN = Regex("(?:great[- ])?(?:aunt|aunty|auntie|uncle|cousin|grand(?:mother|father|ma|pa|parent|son|daughter|child)|" +
            "gran|nan|nana|niece|nephew|(?:mother|father|sister|brother|son|daughter)-in-law)")

        /** Returns the graph in relate-memory's graph data [g] ("entities" and "facts"). Unreadable entries are left out. */
        fun parse(g: JsonObject): MemoryGraph {
            fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            fun day(s: String?) = s?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            val entities = (g["entities"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
                val id = e.str("id") ?: return@mapNotNull null
                Entity(id, e.str("name") ?: return@mapNotNull null, e.str("type").orEmpty(),
                    (e["aliases"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) },
                    (e["you"] as? JsonPrimitive)?.booleanOrNull == true)
            }
            val facts = (g["facts"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { f ->
                Fact(f.str("id") ?: return@mapNotNull null, f.str("type").orEmpty(), f.str("source") ?: return@mapNotNull null,
                    f.str("target"), f.str("value"), day(f.str("validFrom")) ?: day(f.str("saidAt")),
                    f.str("validUntil") == null && f.str("ended") == null && f.str("replacedBy") == null, f.str("replacedBy"),
                    f.str("quote"), f.str("chat")?.let { NOTE.find(it)?.groupValues?.get(1)?.toLongOrNull() }, f.str("chat"))
            }
            val preferences = (g["preferences"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { p ->
                Preference(p.str("id") ?: return@mapNotNull null, p.str("category"), p.str("text") ?: return@mapNotNull null,
                    p.str("validUntil") == null && p.str("replacedBy") == null, p.str("chat"))
            }
            return MemoryGraph(entities, facts, preferences)
        }

        /**
         * Returns a fact type as words: "RESIDES_AT" → "lives at", "PARTICIPATED_IN" → "took part in"; [you] picks
         * the form for "You" ("You live at"). Unknown types are their own words, e.g. "FRIEND_OF" → "friend of".
         */
        fun verb(type: String, you: Boolean = false): String = when (type.uppercase()) {
            "RESIDES_AT", "LIVES_IN", "LIVES_AT" -> if (you) "live in" else "lives in"
            "WORKS_AT", "EMPLOYED_BY" -> if (you) "work at" else "works at"
            "KNOWS" -> if (you) "know" else "knows"
            "LIKES" -> if (you) "like" else "likes"
            "USES" -> if (you) "use" else "uses"
            "OWNS" -> if (you) "own" else "owns"
            "GAVE" -> "gave"
            "MANAGES" -> if (you) "manage" else "manages"
            "PLANS_TO_VISIT" -> if (you) "plan to visit" else "plans to visit"
            "WORKS_AS" -> if (you) "work as" else "works as"
            "WORKS_IN" -> if (you) "work in" else "works in"
            "INTERESTED_IN" -> if (you) "are interested in" else "is interested in"
            "WANTS_TO_BE" -> if (you) "want to be" else "wants to be"
            "WANTS_TO_WORK_AT" -> if (you) "want to work at" else "wants to work at"
            "ALIAS_OF" -> if (you) "are called" else "is also called"
            "PARTICIPATED_IN" -> "took part in"
            "LOCATED_AT" -> if (you) "are in" else "at"
            "OCCURRED_AT" -> "happened at"
            "HEADQUARTERS_AT" -> "based at"
            "RELATED_TO" -> "linked to"
            // A verb the list doesn't know: "dislikes", or "dislike" after "You".
            else -> type.lowercase().split('_').let { w -> (listOf(if (you) plural(w.first()) else w.first()) + w.drop(1)).joinToString(" ") }
        }

        // The form of a verb after "You": "dislikes" → "dislike", "carries" → "carry", "watches" → "watch", "has" → "have".
        private fun plural(verb: String): String = when {
            verb == "has" -> "have"
            verb == "is" -> "are"
            verb == "was" -> "were"
            verb.endsWith("ies") && verb.length > 4 -> verb.dropLast(3) + "y"
            Regex("(?:ch|sh|ss|x|o)es$").containsMatchIn(verb) -> verb.dropLast(2)
            verb.endsWith("s") && !verb.endsWith("ss") && verb.length > 3 -> verb.dropLast(1)
            else -> verb
        }

        /** Returns "a" or "an" for [word] as it sounds: "an engineer", "an AI researcher", "a nurse", "a UX designer". */
        fun article(word: String): String {
            val w = word.trim().split(' ').first()
            val acronym = w.length > 1 && w.all { it.isUpperCase() }
            return if ((acronym && w.first() in "AEFHILMNORSX") || (!acronym && w.firstOrNull()?.lowercaseChar() in setOf('a', 'e', 'i', 'o', 'u'))) "an" else "a"
        }

        // A relation word learned as a person ("sister") names nobody.
        private fun generic(n: String) = ' ' !in n.trim() && app.brain2.core.privacy.NameSpotter.isGeneric(n.trim())
    }
}
