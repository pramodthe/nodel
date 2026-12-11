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
    suspend fun answer(question: String): String? {
        val ask = NearbyRules.parse(question) ?: return null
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
