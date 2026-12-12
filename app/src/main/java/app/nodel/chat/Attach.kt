package app.nodel.chat

import android.net.Uri

/** Something added to the conversation from outside it: a photo (sorted on the phone) or a file. */
sealed interface Attach {
    /** Words from the Home box or a suggestion. [id] makes the same words sent twice two requests. */
    data class Say(val text: String, val id: Long = System.nanoTime()) : Attach
    data class Photo(val path: String) : Attach
    data class Doc(val uri: Uri, val mime: String?) : Attach
    /** "Remind me" on a suggestion: a to-do with a reminder, shown for Confirm. [at] is an ISO local date-time. */
    data class Remind(val text: String, val at: String, val briefKey: String? = null) : Attach
    /** "Add to calendar" on a suggestion: the calendar event, shown for Confirm. */
    data class Event(val title: String, val at: String, val briefKey: String? = null) : Attach
    /** "Ask about this": a note or a Reflect insight pinned to the conversation, so questions are answered from it. */
    data class About(val focus: app.nodel.retrieval.Focus, val id: Long = System.nanoTime()) : Attach
    /**
     * A phone action asked for on the Nodel device and tapped in its notification (`link/LinkService`): [said] as the
     * user said it, [tool] Nodel's id for the action ("call"), [args] its details as said; shown as its card.
     */
    data class Device(val said: String, val tool: String, val args: Map<String, String>, val id: Long = System.nanoTime()) : Attach

    companion object {
        /**
         * A suggestion's one tap ("ask:<words>", "remind:<at>", "calendar:<at>|<title>") as a request for the conversation.
         * [briefKey] is marked done only once the user confirms there; Cancel leaves the suggestion where it was.
         */
        fun ofAct(act: String, title: String, briefKey: String?): Attach? = when {
            act.startsWith("ask:") -> Say(act.removePrefix("ask:"))
            act.startsWith("remind:") -> Remind(title, act.removePrefix("remind:"), briefKey)
            act.startsWith("calendar:") -> act.removePrefix("calendar:").split('|', limit = 2).let { p -> Event(p.getOrElse(1) { title }, p[0], briefKey) }
            else -> null
        }

        /** Remind me and Add to calendar wait for Confirm; anything else (a photo, a message) just waits till tomorrow. */
        fun waitsForConfirm(act: String) = act.startsWith("remind:") || act.startsWith("calendar:")
    }
}
