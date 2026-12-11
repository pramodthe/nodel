package app.nodel.maps

import android.util.Log
import app.nodel.AppGraph
import app.nodel.places.PlaceFinderRules

/**
 * Answers walking questions in Ask ("How far is my dentist from home?"): [WalkRules] reads the question, the places are
 * found as map requests find them ([app.nodel.places.PlaceFinder], then the user's map), and the walk is worked out on
 * the user's map ([Maps.walk]). Its own sentences, no model.
 */
class WalkAsk(private val graph: AppGraph) {
    /**
     * Returns the reply to [question], or null when it isn't a walking question.
     */
    suspend fun answer(question: String): String? {
        val ask = WalkRules.parse(question) ?: return null
        if (!graph.maps.file.exists())
            return "I can work out walks once your map is downloaded: You → Places → Download maps for my places."
        val to = spot(ask.to) ?: return "I don't know where ${ask.to} is on your map."
        val from = spot(ask.from ?: "home")
            ?: return if (ask.from == null) "I don't know where your home is on your map, so I can't say how far ${to.label} is."
            else "I don't know where ${ask.from} is on your map."
        val route = graph.maps.walk(from.lat, from.lon, to.lat, to.lon)
        Log.i(Maps.TAG, "walk ${from.label} → ${to.label}: ${route?.metres?.toInt()} m")
        return WalkRules.reply(to.label, from.label, route?.metres, StreetGraph.metres(from.lat, from.lon, to.lat, to.lon))
    }

    private class Spot(val label: String, val lat: Double, val lon: Double)

    // A place by what Nodel knows ("my dentist", "home", "Priya's"), else a name the map has ("Brighton Station").
    private suspend fun spot(phrase: String): Spot? {
        val home = HOME.matches(phrase.trim().lowercase())
        val r = graph.placeFinder.find(phrase)
        val (label, where) = when (r) {
            is PlaceFinderRules.Result.Found -> (if (home) "home" else r.label) to r.maps
            is PlaceFinderRules.Result.Missing -> return null
            null -> phrase to phrase
        }
        COORDS.matchEntire(where)?.let { m -> return Spot(label, m.groupValues[1].toDouble(), m.groupValues[2].toDouble()) }
        return graph.maps.locate(where)?.let { Spot(label, it.lat, it.lon) }
    }

    private companion object {
        val HOME = Regex("^(?:my )?(?:home|house|flat|place)$")
        val COORDS = Regex("^(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)$")
    }
}
