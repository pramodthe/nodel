package app.nodel.maps

import android.util.Log
import app.nodel.AppGraph
import app.nodel.places.PlaceFinderRules

/**
 * Answers "near" questions in Ask ("Restaurants near me", "Is there a pharmacy near my dentist?"): [NearbyRules] reads
 * the question and writes the reply, the user's position comes from the phone ([Maps.here]) and other places as map
 * requests find them, and the places and walks from the user's own map ([Maps.nearby]). It works with no internet,
 * and the answer is left on the map for the map screen ([Maps.focus]).
 */
class NearbyAsk(private val graph: AppGraph) {
    /** Returns the reply to [question], or null when it isn't a "near" question. */
    suspend fun answer(question: String): String? = NearbyRules.parse(question)?.let { answer(it) }

    /**
     * Answers a follow-up about the places a near answer listed ([NearbyFollowRules]): how far one is (from where the list
     * was asked about, or from "home"), what it is, whether it's open (the map doesn't know), directions to it, or the same
     * question for another kind of place or spot.
     *
     * @param question The follow-up, e.g. "How far is the second one from home?".
     * @param last The places listed and what was asked.
     * @return The answer, or null when [question] isn't a follow-up about those places.
     */
    suspend fun follow(question: String, last: PlacesContext): Followed? {
        val places = last.focus.places
        val f = NearbyFollowRules.parse(question, places.map { it.name }, last.ask) ?: return null
        val near = last.focus.anchor
        fun at(i: Int) = places.getOrNull(i)
        fun missing(i: Int) = Followed(NearbyFollowRules.missing(i, places.size), null, last, listed = false)
        return when (f) {
            is NearbyFollowRules.Ask.Again -> {
                val asked = System.currentTimeMillis()
                val text = answer(f.ask)
                val focus = graph.maps.focus?.takeIf { it.at >= asked && it.places.isNotEmpty() }
                Followed(text, null, focus?.let { PlacesContext(it, f.ask) } ?: last, listed = focus != null)
            }
            is NearbyFollowRules.Ask.Far -> at(f.index)?.let { p ->
                Followed(if (f.from == null) NearbyFollowRules.far(p, near) else walk(p, f.from), null, last, listed = false)
            } ?: missing(f.index)
            is NearbyFollowRules.Ask.About -> at(f.index)?.let { Followed(NearbyFollowRules.about(it, near), null, last, listed = false) } ?: missing(f.index)
            is NearbyFollowRules.Ask.Open -> at(f.index)?.let { Followed(NearbyFollowRules.open(it, java.time.LocalDateTime.now()), null, last, listed = false) }
                ?: missing(f.index)
            is NearbyFollowRules.Ask.Directions -> at(f.index)?.let { Followed(null, it, last, listed = false) } ?: missing(f.index)
        }
    }

    // The walk to a listed place from somewhere the user names ("home", "my dentist").
    private suspend fun walk(p: Maps.Near, from: String): String {
        val (label, at) = spot(from) ?: return "I don't know where $from is on your map."
        val route = graph.maps.walk(at.first, at.second, p.lat, p.lon)
        Log.i(Maps.TAG, "walk $label → ${p.name}: ${route?.metres?.toInt()} m")
        return WalkRules.reply(p.name, label, route?.metres, StreetGraph.metres(at.first, at.second, p.lat, p.lon))
    }

    private suspend fun answer(ask: NearbyRules.Ask): String {
        val maps = graph.maps
        if (!maps.file.exists()) return "I can find places near you once your map is downloaded: You → Places → Download maps for my places."
        var note: String? = null
        val (near, at) = if (ask.anchor == null) {
            maps.here()?.let { "you" to it } ?: spot("home")?.let {
                note = "I can't see where you are (Nodel may not read your location), so near home instead."
                "home" to (it.second)
            } ?: return "I can't see where you are: Nodel may not read your location. Ask near a place instead, e.g. \"cafés near home\"."
        } else spot(ask.anchor) ?: return "I don't know where ${ask.anchor} is on your map."
        if (!maps.covers(at.first, at.second))
            return "Your map doesn't reach ${if (near == "you") "where you are" else near} yet. With maps for your places on, Nodel adds it the next time it's on Wi-Fi."
        val places = maps.nearby(at.first, at.second, ask.kinds, radiusM = if (ask.nearest) 3_000.0 else 1_500.0, limit = if (ask.kinds.isEmpty()) 8 else 6)
        Log.i(Maps.TAG, "near $near: ${places.size} ${ask.label}")
        maps.focus = Maps.Focus("${ask.label.replaceFirstChar { it.uppercase() }} near $near", at.first, at.second, near, places)
        return NearbyRules.reply(ask, near, places, note)
    }

    // A place by what Nodel knows ("my dentist", "home"), else a name the map has; with how the reply names it.
    private suspend fun spot(phrase: String): Pair<String, Pair<Double, Double>>? {
        val home = Regex("^(?:my )?(?:home|house|flat|place)$").matches(phrase.trim().lowercase())
        val (label, where) = when (val r = graph.placeFinder.find(phrase)) {
            is PlaceFinderRules.Result.Found -> (if (home) "home" else r.label) to r.maps
            is PlaceFinderRules.Result.Missing -> return null
            null -> phrase to phrase
        }
        COORDS.matchEntire(where)?.let { m -> return label to (m.groupValues[1].toDouble() to m.groupValues[2].toDouble()) }
        return graph.maps.locate(where)?.let { label to (it.lat to it.lon) }
    }

    private companion object {
        val COORDS = Regex("^(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)$")
    }
}

/** The places a near answer listed and what it asked, so Ask can answer follow-ups about them ([NearbyAsk.follow]). */
class PlacesContext(val focus: Maps.Focus, val ask: NearbyRules.Ask)

/**
 * A follow-up's answer.
 *
 * @param text The reply; null when the answer is walking directions to [directions].
 * @param directions The place to open walking directions to.
 * @param context The places in view after it: a new list for "What about pharmacies?", else the same.
 * @param listed True when [context] is a new list, shown as a card.
 */
class Followed(val text: String?, val directions: Maps.Near?, val context: PlacesContext, val listed: Boolean)
