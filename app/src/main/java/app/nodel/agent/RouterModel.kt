package app.nodel.agent

import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiResult
import app.nodel.core.ai.Generable
import app.nodel.core.ai.Guide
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
     * Router, for the language model: only for messages the rules could not place.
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

    /**
     * Nodel's agents, each with what it answers, for d1 to say whether a message is about the user's own records
     * ([Router.mayBeAboutUser]). On the 244 labelled messages of `testdata/maya/route_labels.jsonl`, d1 chose right for
     * 211 of the 229 that need one agent, alone; it is used only to tell the user's own life from the rest.
     */
    val AGENTS = mapOf(
        "health" to "Health agent: the user's own lab results (blood tests such as TSH, vitamin D, ferritin, cholesterol), their medicines " +
            "and prescriptions, pharmacies, repeat prescriptions, clinic letters.",
        "finance" to "Finance agent: the user's money: what they spent or bought and what it cost, bills, income and invoices, who owes " +
            "whom, lending and paying back, rent, deposits, subscriptions, savings, warranties.",
        "personal" to "Personal agent: the user's personal details: ID numbers (NHS number, policy numbers), passport and other expiry " +
            "dates, passwords, Wi-Fi, lock codes, phone numbers and emails of people and companies, addresses, blood group, allergies, " +
            "emergency contact.",
        "plans" to "Plans agent: the user's plans and appointments, the promises they made or were made, and their deadlines: when " +
            "something is, what is on a day, who promised what.",
        "notes" to "Notes agent: the rest of the user's own life from their notes: people they know and who they are, what happened, " +
            "what they decided and why, where they put things; and anything the user tells Nodel to remember.",
        "tasks" to "Tasks agent: the user asks Nodel to add a reminder or a to-do, or asks what is on their to-do list.",
        "phone" to "Phone agent: the user wants the phone to do something now: alarm, timer, flashlight, brightness, call, text, maps " +
            "and directions, music, volume, camera, settings.",
        "fitness" to "Fitness agent: food the user ate or wants to log, calories, diet, weight, steps, exercise.",
        "general" to "General agent: anything not about the user's own life: facts about the world, explanations, writing, translation, " +
            "maths, jokes, chit-chat.",
    )

    /** The agents that answer from the user's own records and notes. */
    val MEMORY_AGENTS = setOf("health", "finance", "personal", "plans", "notes")

    /** d1's question for [AGENTS]. */
    const val AGENT_QUESTION = "Which agent should answer this message?"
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
