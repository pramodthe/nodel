package app.brain2.agent

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What the router sends to the phone's model, for messages its rules can't place.

/** The router's helpers, each with what it is for: the language model's prompt and d1's options read the same words. */
object RouterPrompts {
    const val ROUTE_VERSION = "route.v5"

    /** Each helper the router can choose, with what it handles. `save` only when [withSave]. */
    fun helpers(withSave: Boolean = true): Map<String, String> = buildMap {
        put("device", "the user wants the phone to DO something now: alarm, timer, flashlight, calendar, call, text, email, maps, " +
            "directions, settings, music, volume, open an app, take a photo.")
        put("memory", "the user ASKS about their OWN life: their notes, people they know, what they did, said, decided, bought or " +
            "promised, or plans they made.")
        put("health", "the user's own food, calories, diet, weight, steps, exercise or fitness.")
        if (withSave) put("save", "the user TELLS Nodel something about their life to keep, and asks nothing: a fact, a plan, what " +
            "happened, a promise, a number, where they put something. Never a request or a command.")
        put("general", "anything else: facts about the world, explanations, advice, writing help, maths, jokes, chit-chat.")
    }

    /**
     * Router (spec/agent-architecture.md §3.1), for the language model: only for messages the rules could not place.
     * [withSave] false leaves out `save`, for a message that is a request or a question (asked again when the model
     * chose `save` for one).
     */
    fun route(message: String, withSave: Boolean = true): String =
        "Nodel is a private assistant on the user's phone. Decide which helper should handle this message.\n" +
            helpers(withSave).entries.joinToString("\n") { (k, v) -> "- $k: $v" } + "\n\nMessage: " + message

    /**
     * What d1 reads: the message, and the names in it that memory knows, which make it about the user's own life.
     *
     * @param named Names from the message that memory knows, e.g. ["Priya"].
     */
    fun state(message: String, named: List<String>): String =
        "Message: $message" + if (named.isEmpty()) "" else "\nIn the user's memory: " + named.joinToString("; ")

    /** d1's question. */
    const val QUESTION = "Which helper should handle this message?"
}

@Serializable
@Generable(description = "Which helper should handle the user's message")
data class RouteDecision(
    @Guide(description = "One of: device, memory, health, save, general")
    val intent: String,
)

/** Router (raw message, so on the phone only): device | memory | health | save | general. */
suspend fun AiClient.route(message: String, withSave: Boolean = true): AiResult<RouteDecision> =
    onDeviceObject(RouteDecision.serializer(), RouterPrompts.route(message, withSave), maxTokens = 24)
