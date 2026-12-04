package app.brain2.retrieval

import app.brain2.core.ai.Source

/** A numbered source shown under the answer and passed (redacted) to the model. */
data class Citation(val n: Int, val result: RankedResult, val line: String)

/**
 * What a conversation is about, pinned by the user: a note they were reading. Its text is always given to the model
 * first, so "what should I do about this?" is answered from it.
 */
data class Focus(val label: String, val noteIds: List<Long> = emptyList())

/**
 * One memory tool call the agent made.
 *
 * @property round Which round of the tool loop, 1 for the first.
 * @property tool The tool, e.g. "get_entity_relations".
 * @property arguments As the model wrote them, e.g. `{"name":"Tokyo"}`.
 * @property result What the tool sent back.
 * @property found False if it ran but found nothing.
 */
@kotlinx.serialization.Serializable
data class ToolUse(val round: Int, val tool: String, val arguments: String, val result: String, val found: Boolean)

/**
 * A model that looks things up in memory by itself to answer a question (the memory library's agent), as an interface
 * so Ask can run and be tested without it.
 */
interface AskAgent {
    /**
     * @property text The reply, e.g. "You live in Tokyo, which is in Japan."
     * @property traceId Memory's record of how it was answered, for thumbs up or down; null if not recorded.
     * @property calls The memory tools it called, in order; empty if it answered from what memory gave it up front.
     * @property onPhone True if Qwen answered on the phone; false for the cloud model.
     * @property seconds How long the answer took.
     * @property savedIds The question and answer as saved in memory's chat.
     */
    data class Reply(val text: String, val traceId: String?, val calls: List<ToolUse>, val onPhone: Boolean, val seconds: Double,
                     val savedIds: List<String> = emptyList(),
                     /** The facts memory learned from this turn (their ids); empty for a question, which teaches nothing. */
                     val learned: List<String> = emptyList())

    /** Answers [question] from memory. */
    suspend fun ask(question: String): Reply
}

sealed interface AskOutcome {
    val citations: List<Citation>
    val timings: Map<String, Long>
    data class Answer(val text: String, val source: Source, override val citations: List<Citation>, val cited: Set<Int>,
                      override val timings: Map<String, Long>, val redactedTokens: Int, val unverified: List<String> = emptyList(),
                      /** Memory's record of this answer (for thumbs up or down); null if memory was not used. */
                      val traceId: String? = null,
                      /** The memory tools the agent called to find it; empty for an answer from the notes. */
                      val calls: List<ToolUse> = emptyList(),
                      /** How long the agent took, in seconds; null for an answer from the notes. */
                      val seconds: Double? = null) : AskOutcome
    data class NotFound(override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    data class Blocked(val reasons: List<String>, override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    data class Failed(val message: String, override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    /** "Find / show me …": no generation, just the best matching notes (R6). */
    data class Found(override val citations: List<Citation>, override val timings: Map<String, Long>) : AskOutcome
    /** "Find the receipt for the kettle": typed retrieval of stored items (photos, documents, recordings). */
    data class Documents(val query: DocQuery, val docs: List<FoundDoc>, override val citations: List<Citation>,
                         override val timings: Map<String, Long>) : AskOutcome
}
