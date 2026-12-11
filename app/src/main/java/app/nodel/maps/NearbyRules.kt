package app.nodel.maps

import java.util.Locale

/**
 * "Places near" questions, read and answered by rules: "Restaurants near me", "Is there a pharmacy near my dentist?",
 * "Where's the nearest café?", "Pubs around here", "What's near home?". The places come from the user's own map
 * ([Maps.nearby]), so this works with no internet.
 */
object NearbyRules {
    /**
     * A "near" question.
     *
     * @param kinds OpenStreetMap's kinds to look for, e.g. ["pharmacy", "chemist"]; empty for any kind ("What's near home?").
     * @param label What they are called in the reply, e.g. "pharmacies".
     * @param anchor Near what, as the user said it ("my dentist", "home"); null for the user's own position.
     * @param nearest The question wants the nearest one ("Where's the nearest café?").
     */
    data class Ask(val kinds: List<String>, val label: String, val anchor: String?, val nearest: Boolean)

    // A word for a kind of place → OpenStreetMap's kinds and the plural for the reply.
    private val KINDS: List<Triple<Regex, List<String>, String>> = listOf(
        Triple("restaurants?|places? to eat|somewhere to eat|food", listOf("restaurant"), "restaurants"),
        Triple("caf[eé]s?|coffee(?: shops?| places?)?", listOf("cafe"), "cafés"),
        Triple("pubs?|bars?", listOf("pub"), "pubs"),
        Triple("pharmac(?:y|ies)|chemists?", listOf("pharmacy", "chemist"), "pharmacies"),
        Triple("supermarkets?|grocer(?:y|ies)|food shops?|corner shops?|convenience stores?", listOf("supermarket", "convenience"), "food shops"),
        Triple("doctors?|gps?|(?:gp |doctors'? |doctor's )?surger(?:y|ies)", listOf("doctors"), "GP surgeries"),
        Triple("dentists?", listOf("dentist"), "dentists"),
        Triple("hospitals?|a ?& ?e", listOf("hospital"), "hospitals"),
        Triple("banks?", listOf("bank"), "banks"),
        Triple("post offices?", listOf("post_office"), "post offices"),
        Triple("librar(?:y|ies)", listOf("library"), "libraries"),
        Triple("hotels?", listOf("hotel"), "hotels"),
        Triple("schools?", listOf("school"), "schools"),
        Triple("(?:train )?stations?", listOf("station"), "stations"),
        Triple("gyms?", listOf("fitness_centre", "sports_centre"), "gyms"),
        Triple("parks?", listOf("park"), "parks"),
        Triple("hairdressers?|barbers?", listOf("hairdresser"), "hairdressers"),
        Triple("baker(?:y|ies)", listOf("bakery"), "bakeries"),
        Triple("cinemas?", listOf("cinema"), "cinemas"),
    ).map { (w, k, l) -> Triple(Regex("^(?:$w)$"), k, l) }

    // "near me", "nearby", "around here", "close to Boots", "near my dentist".
    private val NEAR = Regex("^(.+?)\\s+(?:near(?:by| by)?|around|close to|closest to|nearest to|next to)(?:\\s+(.+))?$")
    private val LEAD = Regex("^(?:(?:can you |please )?(?:show me|find(?: me)?|list|search for|look for|get me)|are there(?: any)?|is there(?: an?| any)?|any|" +
        "what are the|where are(?: the)?|where'?s(?: the)?|where is(?: the)?|what'?s(?: the)?|what is(?: the)?|which is the|i need(?: an?)?|i want(?: an?)?)\\s+")
    private val ME = Regex("^(?:me|here|us|my location|where i am|where i'm)$")

    /** Returns the "near" question [question] asks, or null when it isn't one ("How far is Boots?" isn't: it's a walk). */
    fun parse(question: String): Ask? {
        var q = question.trim().trimEnd('?', '.', '!').replace('’', '\'').replace(Regex("\\s+"), " ").lowercase(Locale.UK)
        q = q.replace(Regex("\\s+(?:please|now|right now|today)$"), "")
        val nearest = Regex("\\b(?:nearest|closest)\\b").containsMatchIn(q)
        q = LEAD.replace(q, "").replace(Regex("^(?:the |an? |some |any )"), "").replace(Regex("^(?:nearest|closest)\\s+"), "")
        // "What's near home?": any kind of place.
        Regex("^(?:near|around|close to)\\s+(.+)$").matchEntire(q)?.let { m -> return Ask(emptyList(), "places", anchor(m.groupValues[1]), nearest) }
        val m = NEAR.matchEntire(q)
        val (what, where) = if (m != null) m.groupValues[1] to m.groupValues[2] else if (nearest) q to "" else return null
        val kind = KINDS.firstOrNull { it.first.matches(what.trim().replace(Regex("^(?:a|an|some|any|good)\\s+"), "")) } ?: return null
        return Ask(kind.second, kind.third, anchor(where), nearest)
    }

    /**
     * Returns a near question about the kind of place [words] name, near the user, or null when they name no kind.
     *
     * @param words Just the kind, e.g. "pharmacies", "a good café"; "Pharmacies near home" isn't (see [parse]).
     */
    fun kind(words: String): Ask? {
        val w = words.trim().lowercase(Locale.UK).replace(Regex("^(?:a|an|some|any|good)\\s+"), "")
        val k = KINDS.firstOrNull { it.first.matches(w) } ?: return null
        return Ask(k.second, k.third, null, false)
    }

    private val ONE = mapOf("restaurants" to "restaurant", "cafés" to "café", "pubs" to "pub", "pharmacies" to "pharmacy",
        "food shops" to "food shop", "GP surgeries" to "GP surgery", "dentists" to "dentist", "hospitals" to "hospital", "banks" to "bank",
        "post offices" to "post office", "libraries" to "library", "hotels" to "hotel", "schools" to "school", "stations" to "station",
        "gyms" to "gym", "parks" to "park", "hairdressers" to "hairdresser", "bakeries" to "bakery", "cinemas" to "cinema", "places" to "place")

    /**
     * Returns the reply for [ask] near [near] ("you", "home", "Seafront Dental Practice").
     *
     * @param places What the map has there, nearest walk first.
     * @param note Said first, e.g. that the user's position isn't known so it's near home.
     */
    fun reply(ask: Ask, near: String, places: List<Maps.Near>, note: String? = null): String {
        val lead = note?.let { "$it " } ?: ""
        if (places.isEmpty()) return "${lead}Your map has no ${ask.label} within ${if (ask.nearest) "3 km" else "1.5 km"} of $near."
        fun far(p: Maps.Near) = p.walk?.let { "${WalkRules.distance(it)} walk (${WalkRules.minutes(it)})" } ?: "${WalkRules.distance(p.straight)} away in a straight line"
        fun name(p: Maps.Near) = if (ask.kinds.isEmpty()) "${p.name} (${p.kind.replace('_', ' ')})" else p.name
        if (ask.nearest) {
            val first = places.first()
            val then = places.drop(1).take(2).map { "${name(it)}, ${it.walk?.let(WalkRules::distance) ?: WalkRules.distance(it.straight)}" }
            return "${lead}The nearest ${ONE[ask.label] ?: ask.label} to $near is ${name(first)}, a ${far(first)}." +
                (if (then.isEmpty()) "" else " Then ${then.joinToString(" and ")}.") + " They're on your map: You → Map."
        }
        val head = (if (ask.kinds.isEmpty()) "Near $near" else "${ask.label.replaceFirstChar { it.uppercase() }} near $near") +
            ", from your map on this phone, nearest walk first:"
        return lead + head + "\n" + places.mapIndexed { i, p -> "${i + 1}. ${name(p)}, ${far(p)}" }.joinToString("\n") + "\nThey're on your map too: You → Map."
    }

    /** One line over the places card: "Cafés near you: the nearest is The Blue Man, a 40 m walk (a minute)." */
    fun lead(f: Maps.Focus): String {
        val first = f.places.first()
        return "${f.title}: the nearest is ${first.name}, " +
            (first.walk?.let { "a ${WalkRules.distance(it)} walk (${WalkRules.minutes(it)})" } ?: "${WalkRules.distance(first.straight)} away") + "."
    }

    // The user's own position, or a place as written: "my dentist", "Boots".
    private fun anchor(where: String): String? = where.trim().removePrefix("the ").takeIf { it.isNotEmpty() && !ME.matches(it) }
}
