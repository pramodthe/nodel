package app.brain2.memory.adk

import app.brain2.memory.HealthGuard
import app.brain2.memory.Brain2Memory
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.ingestion.ConversationSummarizer
import io.github.pramodthe.relatememory.memory.Message
import io.github.pramodthe.relatememory.providers.LLMException

/**
 * relate-memory's summarize_conversation tool for Brain2's cloud agent: a summary of this whole chat, made by the
 * library's ConversationSummarizer and saved on the conversation, so the next request only adds what came after.
 *
 * The summary is read by the cloud agent only, so it is made without the messages the privacy wrapper would strip
 * (health, see [HealthGuard]): their words never reach the model that writes the summary, nor the saved summary.
 * The model is memory's own, which hides names before any cloud call. The result goes back one sentence per line, so
 * the privacy wrapper can still drop a single sentence rather than the whole summary.
 *
 * @param memory The open memory.
 * @param session This chat's session, e.g. "chat-1764501234567".
 * @param health What must not reach the cloud this turn.
 */
class SummarizeConversationTool(
    private val memory: Memory,
    private val session: String,
    private val health: HealthGuard,
) : BaseTool(NAME, DESCRIPTION) {
    override fun declaration() = FunctionDeclaration(NAME, DESCRIPTION, parameters = Schema(type = Type.OBJECT, properties = emptyMap<String, Schema>()))

    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        val messages = memory.client.shortTerm.getConversation(Brain2Memory.USER, session)
        val summary = try {
            ConversationSummarizer(memory.client, memory.llm).summarize(Brain2Memory.USER, session, excludeIds = private(messages, health))
        } catch (e: LLMException) {
            return "Error: could not make a summary right now (${e.message})."
        } catch (e: IllegalArgumentException) {
            return "Error: could not make a summary right now (${e.message})."
        }
        return lines(summary)
    }

    internal companion object {
        const val NAME = "summarize_conversation"
        // The library's own description (relate-memory agent/tool_specs.py), so the tools guide fits it.
        const val DESCRIPTION = "A summary of this whole conversation: what was discussed, decided and left open. Use it " +
            "only for questions about the conversation as a whole ('what have we talked about?', 'where did we leave off?', " +
            "'remind me what we decided'), which search_memory can't answer. Not needed for questions about one specific thing."

        /**
         * Return the ids of the messages the cloud must not see: any with a line the privacy wrapper would strip.
         *
         * @param messages The chat's messages.
         * @param health What must not reach the cloud, e.g. [HealthGuard.WORDS_ONLY].
         * @return Their ids; empty if none is about health.
         */
        fun private(messages: List<Message>, health: HealthGuard): Set<String> =
            messages.filter { health.strip(it.content).trim() != it.content.trim() }.map { it.id }.toSet()

        /**
         * Return [summary] one sentence per line.
         *
         * @param summary Prose, e.g. "You talked about ramen. You like apples."
         * @return e.g. "You talked about ramen.\nYou like apples."
         */
        fun lines(summary: String): String = summary.trim().split(Regex("(?<=[.!?])\\s+")).joinToString("\n")
    }
}
