package app.nodel.retrieval

import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiResult
import app.nodel.core.ai.fillPrompt
import app.nodel.core.ai.Generable
import app.nodel.core.ai.Guide
import kotlinx.serialization.Serializable

// What Ask sends to the phone's model: reading the question, and answering it from numbered sources.

/** Ask's prompts, versioned. */
object AskPrompts {
    const val PARSE_VERSION = "parse.v1"

    fun parse(today: String, question: String): String = fillPrompt("""
        Today is $today. Read the user's question about their own diary and fill the fields.
        Resolve relative times ("last month", "in September", "this week") to dates using today.
        Leave timeStart and timeEnd null when the question does not mention a time.

        Question: {{question}}
    """, "question" to question)

    const val ANSWER_VERSION = "answer.v11"
    const val NOT_FOUND = "NOT_FOUND"

    // With who-did-what lines under the sources (an experiment: `--ez ask_who_lines true`).
    private const val WHO_RULE = "- Under a source, \"Who did what:\" repeats its sentences that leave out who did them, with the doer named " +
        "(\"You rang Daniel\" means the user rang Daniel). Use it to tell who did what.\n"

    /** Answer prompt: the question over the numbered sources, on the phone. */
    fun answer(today: String, question: String, sources: String, context: String = "", whoLines: Boolean = false): String = fillPrompt("""
        You answer questions about the user's own diary from the numbered sources below. Today is $today.
        Rules:
        - Use only facts stated in the sources. Never guess or add outside knowledge.
        - The answer may need two sources together: one can say who someone is ("his sister is called Rosa"), another what they did or said. Connect people, places or things only when a source says how they are connected.
        - Cite every claim with its source number in square brackets, like [1] or [2][3].
        - "You" in a source means the user.
        {{who}}- Answer in 1 to 3 short sentences, addressed to the user as "you". Give only what answers the question: no other facts, no notes about the sources.
        - Only if no source answers the question, reply with the single word $NOT_FOUND and nothing else.

        {{context}}Sources:
        {{sources}}

        Question: {{question}}
    """, "who" to (if (whoLines) WHO_RULE else ""), "sources" to sources, "question" to question, "context" to context)
}

@Serializable
@Generable(description = "A structured reading of the user's question about their own diary")
data class ParsedQuery(
    @Guide(description = "Names of people, places, organizations or things in the question, exactly as written")
    val entities: List<String> = emptyList(),
    @Guide(description = "Start of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeStart: String? = null,
    @Guide(description = "End of the time range the question asks about, as YYYY-MM-DD, or null if none")
    val timeEnd: String? = null,
    @Guide(description = "One of: recall_fact, recall_decision, people, commitments, money, period_summary")
    val intent: String = "recall_fact",
    @Guide(description = "2 to 6 important search words from the question, lowercase")
    val keywords: List<String> = emptyList(),
) {
    companion object
}

/** Question → ParsedQuery. Raw question text, so on the phone only. */
suspend fun AiClient.parse(today: String, question: String): AiResult<ParsedQuery> =
    onDeviceObject(ParsedQuery.serializer(), AskPrompts.parse(today, question), maxTokens = 160)

/** Answer over numbered sources, on the phone. */
suspend fun AiClient.answer(prompt: String): AiResult<String> = onDeviceText(prompt, maxTokens = 600)
