package app.brain2.agent

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.fillPrompt
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What the router sends to the phone's model, for messages its rules can't place.

/** The router's prompt, versioned. */
object RouterPrompts {
    const val ROUTE_VERSION = "route.v4"

    /**
     * Router (spec/agent-architecture.md §3.1): only for messages the rules could not place. [withSave] false leaves out
     * `save`, for a message that is a request or a question (asked again when the model chose `save` for one).
     */
    fun route(message: String, withSave: Boolean = true): String = fillPrompt("""
        Brain2 is a private assistant on the user's phone. Decide which helper should handle this message.
        - device: the user wants the phone to DO something now: alarm, timer, flashlight, calendar, call, text, email, maps, directions, settings, music, volume, open an app, take a photo.
        - memory: the user ASKS about their OWN life: their notes, people they know, what they did, said, decided, bought or promised, or plans they made.
        - health: the user's own food, calories, diet, weight, steps, exercise or fitness.{{save}}
        - general: anything else: facts about the world, explanations, advice, writing help, maths, jokes, chit-chat.

        Message: {{message}}
    """, "message" to message, "save" to if (withSave) "\n- save: the user TELLS Brain2 something about their life to keep, and asks nothing: a fact, a plan, what happened, a promise, a number, where they put something. Never a request or a command." else "")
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
