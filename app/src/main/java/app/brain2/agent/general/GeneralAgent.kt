package app.brain2.agent.general

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.time.WorldClock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The general agent (spec/agent-architecture.md §3.3): everyday questions that are not about the user's notes.
 * The time and date here or anywhere come from the phone's clock ([WorldClock], no model); anything else, from the
 * phone's model, which never sees the user's notes. It can't see live data (weather, news, prices).
 */
class GeneralAgent(private val ai: AiClient) {
    sealed interface Reply {
        /** [by]: "clock" (worked out on the phone), "nano" (the phone's model; the name is stored in saved chats). */
        data class Text(val text: String, val by: String = "nano") : Reply
        data class Failed(val reason: String) : Reply
    }

    private fun now() = ZonedDateTime.now()
    private fun today(n: ZonedDateTime = now()) = n.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, h:mm a", Locale.UK))

    /** Last two exchanges, so "and in French?" or "and tomorrow?" works. */
    private fun history(h: List<Pair<String, String>>) = h.takeLast(2).joinToString("\n") { (q, a) -> "User: $q\nNodel: ${a.take(400)}" }

    /**
     * Answers an everyday question.
     *
     * @param message The user's message, e.g. "What time is it in Tokyo?".
     * @param recent The last exchanges of the chat, oldest first, as (question, answer).
     * @param h24 True to write clock times as 24-hour.
     * @return The clock's or the model's answer; [Reply.Failed] if the model couldn't answer.
     */
    suspend fun answer(message: String, recent: List<Pair<String, String>> = emptyList(), h24: Boolean = false): Reply {
        WorldClock.answer(message, now(), h24)?.let { return Reply.Text(it.text, by = "clock") }
        return try {
            val r = ai.onDeviceText(GeneralPrompts.general(message, today(), history(recent)))
            if (r.value.isBlank()) Reply.Failed("The model on this phone didn't answer") else Reply.Text(r.value)
        } catch (e: AiException) { Reply.Failed("The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now") }
    }
}
