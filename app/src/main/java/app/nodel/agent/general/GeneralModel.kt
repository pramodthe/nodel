package app.nodel.agent.general

import app.nodel.core.ai.fillPrompt

// What the general agent sends to its model: everyday questions, answered on the phone.

/** The general agent's prompts, versioned. */
object GeneralPrompts {
    const val GENERAL_VERSION = "general.v3"

    /**
     * The general agent: everyday questions, not about the user's notes. LFM3 sees a line only when the message calls
     * for it: it read every rule out as part of its answers ("The capital of Peru is Lima. … For health questions, I
     * can give general info… I don't have live data…"), and the date and time into answers that didn't need them; rules
     * worded "only if they ask about…" made it refuse questions it can answer (bench/results/agent/general-replies.md).
     *
     * @param today Today's date, e.g. "Thursday 10 December 2026"; null when the message isn't about time.
     * @param aboutUser The message is about the user ("my", "I"): LFM3 is told not to make up facts about them.
     * @param live The message asks for live data (weather, news, prices): LFM3 is told it can't see it.
     * @param health The message is about health or a medicine: LFM3 adds that a doctor or pharmacist should be asked.
     */
    fun general(message: String, history: String, today: String? = null, aboutUser: Boolean = false, live: Boolean = false,
                health: Boolean = false): String {
        val lines = listOfNotNull(
            today?.let { "Today is $it." },
            "Answer the user's message directly and briefly: at most 120 words, plain sentences, no headings.",
            "Never make up facts about the user or the people they know.".takeIf { aboutUser },
            LIVE_RULE.takeIf { live },
            HEALTH_RULE.takeIf { health },
        )
        return fillPrompt("""
            You are Nodel, a friendly assistant on the user's phone.
            {{rules}}
            {{history}}
            User: {{message}}
            Nodel:
        """, "message" to message, "history" to history, "rules" to lines.joinToString("\n"))
    }

    private const val LIVE_RULE = "You can't see live data (weather, news, prices, scores, opening hours): say so briefly."
    private const val HEALTH_RULE = "Give general information only, and suggest asking a doctor or pharmacist about their own situation."
}
