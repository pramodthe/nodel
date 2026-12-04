package app.brain2.memory.adk

import android.util.Log
import app.brain2.memory.Brain2Memory
import com.google.adk.kt.agents.LlmAgent
import com.google.adk.kt.agents.RunConfig
import com.google.adk.kt.agents.ToolExecutionMode
import com.google.adk.kt.models.Model
import com.google.adk.kt.runners.InMemoryRunner
import com.google.adk.kt.tools.PreloadMemoryTool
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import io.github.pramodthe.relatememory.adk.RelateMemoryService
import io.github.pramodthe.relatememory.providers.LLMException

/**
 * Think ahead's agent (agent-v2.md §3.9): a Google ADK agent that thinks about one new item with the user's context
 * graph at hand, so a detail written somewhere else (a passport's expiry, what a nurse said, who is coming) can change
 * what it asks.
 *
 * What memory knows about the item goes into the request first (ADK's PreloadMemoryTool: matching facts, preferences
 * and passages from the user's notes and documents, each named). The model may then search memory itself, up to
 * [AdkMemoryAgent.MAX_ROUNDS] rounds, for anything it suspects matters, before it answers with Think ahead's JSON.
 *
 * Unlike Ask's agent it learns nothing and saves nothing: each item has its own empty session, and memory's tools
 * only read. Every model call goes through [model], which hides names (PrivateModel) and records the request in the
 * ledger as "think_ahead".
 *
 * @param memory The memory file.
 * @param model The cloud model, behind Brain2's privacy rules; one per item.
 */
class ThinkAgent(private val memory: Brain2Memory, private val model: () -> Model) {
    /** What the agent answered, and the memory tools it used, in order (e.g. "search_memory"). */
    data class Answer(val text: String, val tools: List<String>)

    /**
     * Thinks about one item.
     *
     * @param rules What the model must do and how to answer ([app.brain2.agent.loop.ThinkAhead.rules]).
     * @param question The short message about the item ([app.brain2.agent.loop.ThinkAhead.question]), with real names (the
     *     model wrapper hides them). Memory is searched with it before the model thinks, so it names only the item.
     * @param key The item's key, e.g. "todo:31:2026-12-04T09:15", for its session.
     * @param instruction Who the agent is; Think ahead's own by default ([CONNECT] for Connect the dots).
     * @return The final answer, with names put back, and the tools used.
     * @throws LLMException If the model couldn't answer.
     */
    suspend fun think(rules: String, question: String, key: String, instruction: String = INSTRUCTION): Answer = memory.use { m ->
        val started = System.nanoTime()
        // Learns nothing from the turn; ten matches up front, as Ask's agent.
        val service = RelateMemoryService(m, shareAcrossApps = true, learn = false, searchLimit = AdkMemoryAgent.SEARCH_LIMIT)
        val agent = LlmAgent(
            name = AGENT,
            model = AdkMemoryAgent.Limited(model()),
            instruction = service.agentInstruction(instruction + "\n\n" + rules),
            tools = listOf(PreloadMemoryTool()) + service.tools(includeSummary = false),
        )
        var reply = ""
        val tools = mutableListOf<String>()
        InMemoryRunner(agent, appName = AdkMemoryAgent.APP, memoryService = service).use { runner ->
            val session = "think-" + key.hashCode().toUInt().toString(16)
            service.openSession(runner.sessionService, AdkMemoryAgent.APP, Brain2Memory.USER, session, AGENT)
            runner.runAsync(
                userId = Brain2Memory.USER, sessionId = session,
                newMessage = Content(role = "user", parts = listOf(Part(text = question))),
                runConfig = RunConfig(maxLlmCalls = AdkMemoryAgent.MAX_ROUNDS + 2, toolExecutionMode = ToolExecutionMode.SEQUENTIAL),
            ).collect { e ->
                e.errorMessage?.let { throw LLMException("ADK: ${e.errorCode ?: "error"}: ${it.take(200)}") }
                e.content?.parts.orEmpty().mapNotNullTo(tools) { it.functionCall?.name }
                if (e.isFinalResponse) e.contentText().takeIf { it.isNotBlank() }?.let { reply = it }
            }
        }
        if (reply.isBlank()) throw LLMException("Think ahead's agent gave no answer")
        Log.i(Brain2Memory.TAG, "think ahead (cloud, ADK, %.1f s): %d tool call(s)".format((System.nanoTime() - started) / 1e9, tools.size))
        Answer(reply, tools)
    }

    companion object {
        private const val AGENT = "think_ahead"
        /** Connect the dots' agent: a friend who knows the user through small pieces, searching memory for links. */
        const val CONNECT = "You are Brain2, a private assistant that gets to know one person gradually, through the small things " +
            "they write and save. Their memory (notes, documents, calendar, chats) is shown below and can be searched with your " +
            "tools. Names are hidden as tokens such as [PERSON_1]: write a token exactly as it appears in tool arguments, and " +
            "never guess the real name."
        private const val INSTRUCTION = "You are Brain2, a private assistant looking ahead for one person. Their memory (notes, " +
            "documents, calendar, chats) is shown below and can be searched with your tools. Before you decide, search memory " +
            "(with all_sessions set to true) for what this kind of thing depends on, e.g. for a trip: passport, visa, " +
            "tickets, bookings; for a medical test: preparation, what they were told; for an event: who is coming, what " +
            "they promised. If memory shows a problem (something expired, clashing, missing), ask about that; don't ask " +
            "what memory already answers. Names are hidden as tokens such as [PERSON_1]: write a token exactly as it " +
            "appears in tool arguments, and never guess the real name."
    }
}
