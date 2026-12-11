package app.nodel.chat

import app.nodel.maps.PlacesContext
import app.nodel.plans.PlansAsk
import app.nodel.plans.PlansFollow

/**
 * The suggestions over Ask's box after an answer: the follow-ups Nodel can answer about it, so they can be found
 * ("How far is the second one?" after "Cafés near me"; "What did I promise Priya?" after "When am I seeing Priya?").
 * Each is a question the matching step answers by rule ([app.nodel.maps.NearbyFollowRules], [PlansFollow], Plans).
 */
object FollowChips {
    /** How long after an answer Ask still takes a follow-up to it (and offers these): as long as the map keeps its places. */
    const val WINDOW_MS = 30 * 60_000L

    /**
     * Returns at most three questions to offer after the last answer, best first.
     *
     * @param places The places a near answer listed, if the last answer was one.
     * @param plans What Plans answered, if it answered the last question.
     * @param now The time now, in milliseconds: past [WINDOW_MS] nothing is offered, since Ask no longer takes them.
     * @return The questions; empty when there's nothing to follow up.
     */
    fun after(places: PlacesContext?, plans: PlansFollow.Asked?, now: Long = System.currentTimeMillis()): List<String> {
        if (places != null && now - places.focus.at < WINDOW_MS) {
            val n = places.focus.places.size
            val other = if (places.ask.label == "pharmacies") "cafés" else "pharmacies"
            return listOfNotNull("Is the first one open?", "How far is the second one?".takeIf { n >= 2 }, "What about $other?",
                "And near home?".takeIf { places.ask.anchor == null }).take(3)
        }
        if (plans != null && now - plans.at < WINDOW_MS) {
            val who = plans.names.firstOrNull()
            return when (plans.fn) {
                PlansAsk.Fn.ON_DAY -> listOf("What about tomorrow?", "What did I promise?")
                else -> listOfNotNull(who?.let { "What did I promise $it?" }, "What's coming up?")
            }
        }
        return emptyList()
    }
}
