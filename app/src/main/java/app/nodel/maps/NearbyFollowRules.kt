package app.nodel.maps

import java.util.Locale

/**
 * Follow-up questions about the places Nodel just listed ("Cafés near me", then "How far is the second one?"), read and
 * answered by rules. A follow-up names a place by its number in the list ("the second one", "number 3"), its name ("the
 * Botanist"), or "it"/"that"/"there" for the nearest, which the one-line reply names.
 */
object NearbyFollowRules {
    /** What a follow-up asks. [index] is the place's position in the list, from 0. */
    sealed interface Ask {
        /** How far the place is: from where the list was asked about when [from] is null, else from [from] ("home"). */
        data class Far(val index: Int, val from: String?) : Ask
        /** Walking directions to the place. */
        data class Directions(val index: Int) : Ask
        /** Whether it's open: the map on the phone doesn't keep opening hours, and the reply says so. */
        data class Open(val index: Int) : Ask
        /** What the place is and how far. */
        data class About(val index: Int) : Ask
        /** The same question for another kind of place or another spot ("What about pharmacies?", "And near home?"). */
        data class Again(val ask: NearbyRules.Ask) : Ask
    }

    /**
     * Returns what [question] asks about the places last listed, or null when it isn't a follow-up about them.
     *
     * @param names The places' names, in the list's order, e.g. ["The Blue Man", "The Botanist Coffee"].
     * @param last What the list answered, so "And near home?" asks for the same kind of place.
     */
    fun parse(question: String, names: List<String>, last: NearbyRules.Ask): Ask? {
        val q = clean(question)
        if (q.isEmpty()) return null
        again(q, last)?.let { return Ask.Again(it) }
        // A whole question of its own ("Is there a pharmacy near me?", "How far is it to Boots?") is for the near and walk
        // steps, not about the list.
        if (NearbyRules.parse(question) != null) return null
        WalkRules.parse(question)?.let { w -> val to = clean(w.to); if (which(to, names) == null && !PRONOUN_ONLY.matches(to)) return null }
        val index = which(q, names)
        val pronoun = PRONOUN.containsMatchIn(q)
        if (index == null && !pronoun) return null
        // "I'll walk there later" tells, it doesn't ask; a request for directions needn't be a question.
        if (DIRECTIONS.containsMatchIn(q)) return Ask.Directions(index ?: 0)
        if (!question.trim().endsWith("?") && !ASKS.containsMatchIn(q)) return null
        return when {
            OPEN.containsMatchIn(q) -> Ask.Open(index ?: 0)
            FAR.containsMatchIn(q) -> Ask.Far(index ?: 0, from(q))
            ABOUT.containsMatchIn(q) && index != null -> Ask.About(index)
            else -> null
        }
    }

    /**
     * Returns how far [place] is from where the list was asked about: "The Botanist Coffee is a 70 m walk (1 minute)
     * from where you are."
     *
     * @param near Where the list was asked about, as the list's reply named it: "you", "home", "Seafront Dental Practice".
     */
    fun far(place: Maps.Near, near: String): String =
        "${place.name} is ${away(place)} from ${origin(near)}."

    /** Returns what [place] is and how far, e.g. "The Botanist Coffee is a café, a 70 m walk (1 minute) from where you are." */
    fun about(place: Maps.Near, near: String): String =
        "${place.name} is ${article(kind(place.kind))} ${kind(place.kind)}, ${away(place)} from ${origin(near)}. It's on your map: You → Map."

    /**
     * Returns the reply to "Is it open?" at [at], from the place's hours on the map ([OpeningHours]): "By its hours on your
     * map, Ross Pharmacy is closed now; it opens at 09:00 tomorrow." Hours it can't read are given as written; with none,
     * it says so.
     */
    fun open(place: Maps.Near, at: java.time.LocalDateTime): String {
        val hours = place.hours ?: return "Your map has no opening hours for ${place.name}, so I can't tell whether it's open. " +
            "Ask for directions and Google Maps shows its hours, when you're online."
        val status = OpeningHours.status(hours, at)
            ?: return "Your map has ${place.name}'s hours as \u201c$hours\u201d, but I can't tell from them whether it's open now."
        return "By its hours on your map, ${place.name} is ${OpeningHours.say(status, at)}. They're OpenStreetMap's, so they can be out of date."
    }

    /** Returns the reply when the list has no place [index] ("the sixth one" in a list of four). */
    fun missing(index: Int, count: Int): String =
        "The list had ${if (count == 1) "one place" else "$count places"}, so there's no ${ORDINAL_WORDS.getOrElse(index) { "number ${index + 1}" }} one."

    // ---- reading the question ----

    private fun clean(s: String) = s.trim().trimEnd('?', '.', '!').replace('’', '\'').replace(Regex("\\s+"), " ").lowercase(Locale.UK)

    // "What about pharmacies?", "And near home?", "Any pubs?", "Pharmacies?": the same question again, changed.
    private fun again(q: String, last: NearbyRules.Ask): NearbyRules.Ask? {
        val lead = AGAIN_LEAD.find(q)
        val rest = (if (lead != null) q.substring(lead.range.last + 1) else q).trim().removePrefix("the ").trim()
        if (rest.isEmpty()) return null
        // "… near home", "… around my dentist": the same kind of place near somewhere else.
        Regex("^(?:near|around|close to|by) (.+)$").matchEntire(rest)?.let { m ->
            if (lead == null) return null
            return last.copy(anchor = anchor(m.groupValues[1]))
        }
        // "pharmacies near home": a whole near question after the lead.
        if (lead != null) NearbyRules.parse(rest)?.let { return it }
        // "pharmacies", "any pubs": another kind of place near the same spot.
        val kind = NearbyRules.kind(rest) ?: return null
        if (lead == null && rest.split(' ').size > 3) return null
        return kind.copy(anchor = last.anchor, nearest = last.nearest)
    }

    // The place the question means: its number in the list, or its name. Null when it names none.
    private fun which(q: String, names: List<String>): Int? {
        ORDINALS.forEach { (re, i) -> if (re.containsMatchIn(q)) return if (i == LAST) names.size - 1 else i }
        NUMBER.find(q)?.let { return it.groupValues[1].toInt() - 1 }
        val words = q.split(Regex("[^a-z0-9']+")).filter { it.isNotEmpty() }.toSet()
        names.forEachIndexed { i, n -> if (Regex("\\b${Regex.escape(plain(n))}\\b").containsMatchIn(q.replace(Regex("^the "), ""))) return i }
        // One word of a name only that place has ("the Botanist"), not a word every café has.
        val distinct = names.mapIndexed { i, n -> i to plain(n).split(' ').filter { it.length >= 4 && it !in COMMON }.toSet() }
        val hits = distinct.filter { (_, ws) -> ws.any { it in words } }.map { it.first }.distinct()
        return hits.singleOrNull()
    }

    private fun plain(name: String) = name.lowercase(Locale.UK).replace('’', '\'').removePrefix("the ").trim()

    // "from home", "near my dentist", "close to Waitrose" after the place: where to measure from. Null for the user.
    private fun from(q: String): String? {
        val m = FROM.find(q) ?: return null
        val w = m.groupValues[1].trim().removePrefix("the ")
        if (Regex("^(?:it|that|this|there|(?:the )?(?:first|second|third|fourth|fifth|sixth|seventh|eighth|last|nearest|closest) one)$").matches(w)) return null
        return anchor(w)
    }

    private fun anchor(w: String): String? = w.trim().takeIf { it.isNotEmpty() && !ME.matches(it) }

    // ---- writing the reply ----

    private fun away(p: Maps.Near) =
        p.walk?.let { "a ${WalkRules.distance(it)} walk (${WalkRules.minutes(it)})" } ?: "${WalkRules.distance(p.straight)} in a straight line"

    private fun origin(near: String) = when (near) { "you" -> "where you are"; else -> near }

    private fun kind(k: String) = KIND_NAMES[k] ?: k.replace('_', ' ')
    private fun article(word: String) = if (word.firstOrNull()?.lowercaseChar() in setOf('a', 'e', 'i', 'o', 'u')) "an" else "a"

    private const val LAST = -1
    private val ORDINAL_WORDS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth")
    // "the second one", "the 3rd", "the last one", "the nearest one" (not "nearest to home", which is about distance).
    private val ORDINALS: List<Pair<Regex, Int>> = listOf(
        "first|1st" to 0, "second|2nd" to 1, "third|3rd" to 2, "fourth|4th" to 3, "fifth|5th" to 4,
        "sixth|6th" to 5, "seventh|7th" to 6, "eighth|8th" to 7,
    ).map { (w, i) -> Regex("\\b(?:$w)(?: one| place| on the list)?\\b") to i } + listOf(
        Regex("\\blast (?:one|place|on the list)\\b") to LAST,
        Regex("\\b(?:nearest|closest) (?:one|place)\\b") to 0,
    )
    private val NUMBER = Regex("\\b(?:number|no\\.?|#)\\s*([1-8])\\b")
    private val PRONOUN = Regex("\\b(?:it|that|that one|this one|there|that place|this place)\\b")
    private val PRONOUN_ONLY = Regex("^(?:it|that|that one|this one|there|that place|this place)$")
    private val DIRECTIONS = Regex("\\b(?:directions?|take me|get me|walk me|lead me|navigate|route|how do i get|how to get|way to|" +
        "show me the way|in (?:google )?maps|on (?:a |the )?map)\\b")
    private val OPEN = Regex("\\b(?:open|opening|hours|shut|clos(?:e|es|ed|ing)\\b(?! to))\\b")
    private val ASKS = Regex("^(?:and |so |ok(?:ay)?,? )?(?:how|what|what's|which|where|when|is|are|does|do|can|could|would|will|tell me|any)\\b")
    private val FAR = Regex("\\b(?:how far|how long|how close|how many minutes|distance|near|close to|far|walk|walking)\\b")
    private val ABOUT = Regex("^(?:(?:and|so) )?(?:tell me (?:more )?about|more about|what(?:'s| is)|what kind of (?:place|shop) is|info on|details (?:of|on|for))\\b")
    private val FROM = Regex("\\b(?:from|near|close to|nearby to)\\s+(.+)$")
    private val AGAIN_LEAD = Regex("^(?:and|what about|how about|also|ok(?:ay)?,? (?:and|what about)|and what about|and any|any|are there any|what about any)\\b")
    private val ME = Regex("^(?:me|here|us|my location|where i am|where i'm)$")
    private val COMMON = setOf("cafe", "café", "coffee", "shop", "house", "restaurant", "kitchen", "pharmacy", "chemist", "store",
        "bar", "pub", "inn", "arms", "hotel", "bakery", "station", "road", "street", "park", "surgery", "dental", "practice", "centre",
        "bank", "library", "school", "cinema", "gym", "express", "local", "metro", "brighton", "hove", "and")
    private val KIND_NAMES = mapOf("cafe" to "café", "fast_food" to "fast-food place", "doctors" to "GP surgery", "fitness_centre" to "gym",
        "sports_centre" to "sports centre", "post_office" to "post office", "convenience" to "corner shop")
}
