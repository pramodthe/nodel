package app.brain2.agent.general

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiFailure
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.fillPrompt
import app.brain2.core.privacy.CloudPayload

// What the general agent sends to its model: everyday questions, answered on the phone.

/**
 * Whether web search exists. It needs a search tool behind the cloud model (it was Google Search grounding on Gemini);
 * the Fireworks tier has none, so it is off: the "Search the web" chip, the evening look-ahead and "anything I should
 * know before tomorrow?" stay hidden. The code is kept for a search provider later.
 */
const val WEB_SEARCH_AVAILABLE = false

/** The general agent's prompts, versioned. */
object GeneralPrompts {
    const val GENERAL_VERSION = "general.v1"

    /** The general agent: everyday questions, not about the user's notes (spec/agent-architecture.md §3.3). */
    fun general(message: String, today: String, history: String): String = fillPrompt("""
        You are Brain2, a friendly assistant on the user's phone. Today is {{today}}.
        Answer the user's message directly and briefly: at most 120 words, plain sentences, no headings.
        This reply does not use the user's notes. Never invent facts about the user or the people they know; if they ask about their own life, say you can look it up in their notes.
        For health questions give general information only and suggest asking a doctor or pharmacist about their own situation.
        You cannot see live data (weather, news, prices, opening hours); if asked, say briefly that Brain2 can search the web for it. If you don't know, say so.
        {{history}}
        User: {{message}}
        Brain2:
    """, "message" to message, "today" to today, "history" to history)

    const val WEB_VERSION = "web.v1"

    /** Web search (a cloud model with a search tool; see [WEB_SEARCH_AVAILABLE]): the user's question, redacted, plus the date and their time zone. */
    fun webSearch(message: String, today: String, zone: String, history: String): String = fillPrompt("""
        You are Brain2, a friendly assistant on the user's phone. It is {{today}} in the user's time zone ({{zone}}).
        Search Google and answer with current, accurate information. Answer directly and briefly: at most 120 words, plain
        sentences, no headings, no markdown, no lists unless they ask for one. Use the user's time zone for times and
        dates unless they name another place. Some names appear as tokens like [PLACE_1] or [PERSON_1]: keep them exactly
        as written and never guess what they stand for; if the answer depends on one, say what you'd need to know.
        {{history}}
        User: {{message}}
        Brain2:
    """, "message" to message, "today" to today, "zone" to zone, "history" to history)
}

/** One web page Google Search grounded an answer on. [uri] opens it (a Google redirect to the page). */
data class WebSource(val title: String, val uri: String?, val domain: String?)

/** A grounded answer: text, sources, which sentence each source supports (segment text → source indices), the widget. */
data class WebGrounded(val text: String, val sources: List<WebSource>, val supports: List<Pair<String, List<Int>>>,
                       val queries: List<String>, val widget: String?)

/**
 * Web search over a sealed, redacted payload, the user having tapped for it. Not available: see [WEB_SEARCH_AVAILABLE].
 *
 * @throws AiException Always, CLOUD_UNAVAILABLE.
 */
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
suspend fun AiClient.webSearch(payload: CloudPayload): AiResult<WebGrounded> =
    throw AiException(AiFailure.CLOUD_UNAVAILABLE, UnsupportedOperationException("web search needs a search tool, and the cloud tier has none"))
