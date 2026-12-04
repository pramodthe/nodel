package app.brain2.memory.adk

import android.util.Log
import app.brain2.memory.HealthGuard
import app.brain2.memory.Brain2Memory
import app.brain2.retrieval.AskAgent
import app.brain2.retrieval.ToolUse
import com.google.adk.kt.agents.Instruction
import com.google.adk.kt.agents.LlmAgent
import com.google.adk.kt.agents.RunConfig
import com.google.adk.kt.agents.ToolExecutionMode
import com.google.adk.kt.callbacks.AfterAgentCallback
import com.google.adk.kt.callbacks.CallbackChoice
import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.runners.InMemoryRunner
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCallingConfig
import com.google.adk.kt.types.FunctionCallingConfigMode
import com.google.adk.kt.types.Part
import com.google.adk.kt.types.ThinkingConfig
import com.google.adk.kt.types.ThinkingLevel
import com.google.adk.kt.types.ToolConfig
import io.github.pramodthe.relatememory.adk.RelateMemoryService
import io.github.pramodthe.relatememory.adk.RememberedTurn
import io.github.pramodthe.relatememory.providers.LLMException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.ZonedDateTime

/**
 * Ask's memory agent: a Google ADK agent with relate-memory as its memory (relate-memory's RelateMemoryService).
 *
 * Each turn the prompt holds what relate-memory's own agent puts in its prompt (Python `memory/client.py` get_context,
 * see [memoryContext]): the user's current preferences, similar past tasks, and this chat: `<earlier_excerpts>`, older
 * messages of this chat session that relate to the new one, and `<recent_conversation>`, the newest messages that fit
 * [WINDOW_TOKENS] tokens, each with when it was written. It is read before the turn is saved, so the question isn't sent
 * twice. Other conversations and the user's sources are not in the prompt: as in relate-memory's agent, the model
 * reaches them with memory's search_memory tool (`all_sessions`) when the question needs them. The model may also use
 * Brain2's own [otherTools]; then the turn is saved, learned from (so "I moved to Osaka" said here updates the graph), and
 * recorded as a reasoning trace. After [MAX_ROUNDS] rounds of tool calls the model must answer. The conversation summary tool is Brain2's
 * [SummarizeConversationTool]: the library's summarizer, without the messages about health.
 *
 * Every call to the cloud goes through [model], which hides names and leaves out health (see PrivateModel).
 *
 * @param memory The memory file.
 * @param model The cloud model for one turn, given what that turn must leave out.
 * @param otherTools Brain2's own tools for the agent, e.g. finding documents.
 */
class AdkMemoryAgent(
    private val memory: Brain2Memory,
    private val model: (HealthGuard) -> Model,
    private val otherTools: () -> List<BaseTool> = { emptyList() },
) {
    /**
     * Answers [question] from memory, then saves and learns from the turn.
     *
     * @param question What the user asked, e.g. "Which hotel did my sister recommend?". Its names must already be in the
     *     name book, so they are hidden in every call.
     * @param health What came from health sources, left out of every cloud call.
     * @return The answer, its trace id (for 👍/👎), the tool calls and the ids of the saved messages.
     * @throws LLMException If the model couldn't answer.
     */
    suspend fun ask(question: String, health: HealthGuard, session: String = Brain2Memory.CHAT, learn: Boolean = false): AskAgent.Reply = memory.use { m ->
        val started = System.nanoTime()
        // One memory across apps, so the agent's memory user is Brain2's user: the one every source is saved under.
        // A plain question teaches nothing new; learning from it would cost two model calls before the answer shows.
        // [learn]: the user told Brain2 something, so memory learns from this turn's messages (relate-memory's own flow:
        // each fact links to the chat message that stated it). A question teaches nothing, and learning would cost two
        // model calls before the answer shows.
        val service = RelateMemoryService(m, shareAcrossApps = true, learn = learn)
        // What memory picked for this turn, read before the turn is saved (as relate-memory's handle_turn does).
        val context = memoryContext(m, session, question, ZonedDateTime.now())
        check(service.memoryUserId(APP, Brain2Memory.USER) == Brain2Memory.USER) { "the agent would read another memory user" }
        var remembered: RememberedTurn? = null
        val agent = LlmAgent(
            name = AGENT,
            // The limits are applied in the model itself: ADK doesn't use a request changed by a before-model callback.
            model = Limited(model(health)),
            // Brain2's instruction, then memory's guidance with its tools guide (as service.agentInstruction), then what
            // memory picked for this turn.
            instruction = Instruction { _ -> Content(role = "user", parts = listOf(Part(text =
                INSTRUCTION.trimEnd() + "\n\n" + service.instruction() + "\n\n" + context))) },
            tools = (service.tools(includeSummary = false) + SummarizeConversationTool(m, session, health) + otherTools()).map(::Timed),
            afterAgentCallbacks = listOf(AfterAgentCallback { context ->
                remembered = service.remember(context)
                CallbackChoice.Continue(Unit)
            }),
        )
        var reply = ""
        InMemoryRunner(agent, appName = APP, memoryService = service).use { runner ->
            // The chat's earlier turns, from memory (ADK's in-memory sessions don't outlive the process).
            // The chat so far reaches the model as the recent window above, not as ADK history: the ADK session starts
            // empty and holds only this turn, which remember() saves to the memory session.
            runner.sessionService.createSession(SessionKey(APP, Brain2Memory.USER, session))
            runner.runAsync(
                userId = Brain2Memory.USER, sessionId = session,
                newMessage = Content(role = "user", parts = listOf(Part(text = question))),
                // Memory's tools keep per-call state, so a round's calls run one after another.
                runConfig = RunConfig(maxLlmCalls = MAX_ROUNDS + 2, toolExecutionMode = ToolExecutionMode.SEQUENTIAL),
            ).collect { e ->
                e.errorMessage?.let { throw LLMException("ADK: ${e.errorCode ?: "error"}: ${it.take(200)}") }
                if (e.isFinalResponse) e.contentText().takeIf { it.isNotBlank() }?.let { reply = it }
            }
        }
        val turn = remembered
        val seconds = (System.nanoTime() - started) / 1e9
        if (reply.isBlank()) throw LLMException("The memory agent gave no answer")
        Log.i(Brain2Memory.TAG, "agent (cloud, ADK, %.1f s): ${turn?.calls?.size ?: 0} tool call(s)".format(seconds) +
            turn?.calls.orEmpty().joinToString("") { "; ${it.name}(${it.arguments.take(60)}) -> ${if (it.found) "found" else "nothing"}" } +
            "; learned ${turn?.saved?.update?.relations?.size ?: 0} fact(s)")
        // The chat shows plain text: Markdown's bold and headings would show as "**" and "#".
        AskAgent.Reply(plain(reply), turn?.traceId, turn?.calls.orEmpty().map { ToolUse(it.step, it.name, it.arguments, it.result, it.found) },
            onPhone = false, seconds = seconds, savedIds = turn?.saved?.messages?.map { it.id }.orEmpty(),
            learned = turn?.saved?.update?.relations?.mapNotNull { it.id }.orEmpty())
    }

    /**
     * The agent's model with Brain2's limits on every request: no tools after [MAX_ROUNDS] rounds of tool calls, and
     * little thinking. One per turn: it counts that turn's model calls.
     */
    internal class Limited(private val inner: Model) : Model {
        private var calls = 0
        override val name: String get() = inner.name
        override val capabilities get() = inner.capabilities
        override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> {
            val call = ++calls
            val replies = inner.generateContent(quick(limited(request, call)), stream)
            if (call <= MAX_ROUNDS) return replies
            // Out of rounds, the model may still ask for a tool (none is offered): the turn ends as "not found" instead.
            return replies.map { r ->
                if (r.content?.parts.orEmpty().none { it.functionCall != null }) r
                else r.copy(content = Content(role = "model", parts = listOf(Part(text = NOT_FOUND))))
            }
        }
    }

    /** A tool that logs how long it takes: its run, and what it adds to each request (the memory preload). */
    private class Timed(private val tool: BaseTool) : BaseTool(tool.name, tool.description) {
        override fun declaration() = tool.declaration()
        override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any = timed("tool ${tool.name}") { tool.run(context, args) }
        override suspend fun processLlmRequest(context: ToolContext, request: LlmRequest): LlmRequest =
            timed("${tool.name} on the request") { tool.processLlmRequest(context, request) }

        private inline fun <T> timed(what: String, block: () -> T): T {
            val start = System.nanoTime()
            try { return block() } finally { Log.i(Brain2Memory.TAG, "%s: %.1f s".format(what, (System.nanoTime() - start) / 1e9)) }
        }
    }

    companion object {
        /** The ADK app name; with one memory across apps it doesn't change the memory user. */
        const val APP = "brain2"
        private const val AGENT = "brain2"
        /** The budget of the recent conversation window, in tokens: relate-memory's default (Python get_window). */
        const val WINDOW_TOKENS = 1000
        /** The newest messages always in the window, however long (relate-memory's min_messages). */
        const val WINDOW_MIN_MESSAGES = 2
        // As relate-memory's own agent: three rounds of tool calls, then an answer.
        const val MAX_ROUNDS = 3
        // How many memory matches Think ahead puts into its request before any tool call (the chat agent preloads none).
        const val SEARCH_LIMIT = 10
        private const val INSTRUCTION = "You are Brain2, a private assistant that remembers the user's life: their notes, " +
            "documents, calendar and chats. Answer briefly, in plain sentences. Names are hidden as tokens such as [PERSON_1] " +
            "or [PLACE_2]: a token is that entity's name, so write it exactly as it appears, with its square brackets, in tool " +
            "arguments and in your answer, and never guess the real name. If memory doesn't say, say you don't know. " +
            "When the user tells you something rather than asking (about themselves, their plans, people, their day), it is " +
            "being added to their memory: reply like a friend would, in one or two short sentences that show you understood " +
            "what matters to them, and you may ask one natural follow-up question. Don't say you don't know when nothing " +
            "was asked. Write plain text, without Markdown."
        // What a turn that ran out of rounds answers; Ask then answers from the notes.
        private const val NOT_FOUND = "I don't know."
        private const val OUT_OF_ROUNDS = "You have used all your tool calls. Answer now from what the tools returned and what memory showed."

        /**
         * Returns true if [message] tells Brain2 something: a sentence that is not a question, e.g. "I moved to Osaka last
         * week. Where do I live now?". "Who is Daniel?" and "Hi, what is my name" tell nothing.
         *
         * @param message What the user wrote.
         * @return True if the turn may teach memory something, so it is learned from.
         */
        fun tells(message: String): Boolean = message.trim().split(SENTENCE).any { sentence ->
            val s = sentence.trim()
            val words = s.lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }.dropWhile { it in GREETINGS }
            words.isNotEmpty() && !s.endsWith("?") && words.first() !in QUESTION_STARTS
        }
        private val SENTENCE = Regex("(?<=[.!?])\\s+|\\n+")
        private val GREETINGS = setOf("hi", "hey", "hello", "ok", "okay", "so", "and", "thanks", "thank", "you", "please", "brain2")
        private val QUESTION_STARTS = setOf("what", "what's", "who", "who's", "whom", "whose", "where", "where's", "when", "why", "how",
            "which", "do", "does", "did", "is", "are", "was", "were", "am", "can", "could", "will", "would", "should", "shall",
            "have", "has", "had", "tell", "show", "list", "find", "give")

        // A reasoning model can think at length (seconds per call); answering from memory needs little of it.
        private fun quick(request: LlmRequest) =
            request.copy(config = request.config.copy(thinkingConfig = ThinkingConfig(thinkingLevel = ThinkingLevel.LOW)))

        // Removes Markdown's bold, italics and heading marks, which the chat would show as they are.
        internal fun plain(text: String) = text.replace("**", "").replace(Regex("(?m)^#{1,6}\\s+"), "").trim()

        /**
         * Returns what relate-memory's own agent puts in its prompt each turn (Python `memory/client.py` get_context),
         * in order: the user's current preferences, similar past tasks from other conversations (with the tool calls
         * that answered them), then this chat ([conversationContext]). Messages of other conversations are not
         * included: the model reaches them with memory's search_memory tool (`all_sessions`).
         *
         * @param m The open memory.
         * @param session The chat session, e.g. "chat-1764501234567".
         * @param question The user's new message, e.g. "What did I say about Kyoto?".
         * @param now The phone's time, for "3 min ago" and for showing each message's time in the phone's zone.
         * @return The sections, each left out when empty; the start-of-conversation note if this chat has nothing yet.
         */
        suspend fun memoryContext(m: io.github.pramodthe.relatememory.Memory, session: String, question: String, now: ZonedDateTime): String {
            val c = m.client
            val preferences = io.github.pramodthe.relatememory.memory.preferencesBlock(c.longTerm.preferences.active(Brain2Memory.USER))
            val past = io.github.pramodthe.relatememory.memory.pastTasksBlock(c.reasoning.pastTasks(Brain2Memory.USER, question, excludeSessionId = session))
            return listOf(preferences, past, conversationContext(m, session, question, now)).filter { it.isNotEmpty() }.joinToString("\n\n")
        }

        /**
         * Returns short-term memory for the prompt, as relate-memory's own agent builds it (Python `memory/context.py`
         * build_context), line for line:
         * - `<earlier_excerpts>`: messages of [session] that match [question] by meaning (the library's search: 5
         *   matches, its minimum score), each with the message before and after it; each message once, in order, the
         *   ones already in the recent window left out, "..." between messages that don't follow each other.
         * - `<recent_conversation>`: the newest messages of [session] that fit [WINDOW_TOKENS] tokens (the newest
         *   [WINDOW_MIN_MESSAGES] always), oldest first.
         * A message whose facts have since ended is marked "[out of date: …]" in both. If both are empty, the
         * library's start-of-conversation note.
         *
         * @param m The open memory.
         * @param session The chat session, e.g. "chat-1764501234567".
         * @param question The user's new message, e.g. "What did I say about Kyoto?".
         * @param now The phone's time, for "3 min ago" and for showing each message's time in the phone's zone.
         * @return The sections, ready for the instruction.
         */
        suspend fun conversationContext(m: io.github.pramodthe.relatememory.Memory, session: String, question: String, now: ZonedDateTime): String {
            val short = m.client.shortTerm
            val recent = short.getWindow(Brain2Memory.USER, session, WINDOW_TOKENS, WINDOW_MIN_MESSAGES)
            val recentIds = recent.map { it.id }.toSet()
            val results = short.search(Brain2Memory.USER, question, sessionId = session)
            // One lookup for every message that may be shown: which of them stated facts that have ended since.
            val shown = recentIds + results.flatMap { listOfNotNull(it.before, it.message, it.after) }.map { it.id }
            val ended = m.client.longTerm.entities.endedFactsStatedIn(shown.toList())
            fun line(x: io.github.pramodthe.relatememory.memory.Message) =
                line(x.role, x.content, x.createdAt, now) + io.github.pramodthe.relatememory.memory.outOfDateNote(ended[x.id].orEmpty())
            // Hits and their neighbours, each once, in conversation order, without what the recent window already shows.
            val ordered = results.flatMap { listOfNotNull(it.before, it.message, it.after) }.associateBy { it.id }.values
                .filter { it.id !in recentIds }.sortedBy { it.position }
            val linked = if (ordered.isEmpty()) emptySet() else short.linkedPairs(ordered.map { it.id })
            val excerpts = ordered.flatMapIndexed { i, x ->
                val gap = i > 0 && (ordered[i - 1].id to x.id) !in linked
                listOfNotNull("...".takeIf { gap }, line(x))
            }
            Log.i(Brain2Memory.TAG, "short-term memory: ${recent.size} recent and ${ordered.size} earlier message(s) of $session")
            if (recent.isEmpty() && excerpts.isEmpty()) return EMPTY_NOTE
            val sections = mutableListOf<String>()
            if (excerpts.isNotEmpty()) sections += (listOf("<earlier_excerpts>", EXCERPTS_NOTE) + excerpts + "</earlier_excerpts>").joinToString("\n")
            if (recent.isNotEmpty()) sections += (listOf("<recent_conversation>", RECENT_NOTE) + recent.map(::line) + "</recent_conversation>").joinToString("\n")
            return sections.joinToString("\n\n")
        }

        /**
         * Returns one message as relate-memory writes it, e.g. "[2026-11-30 19:38, 3 min ago] user: I'm an engineer".
         * The time is shown in [now]'s zone (the library shows it as stored, in UTC).
         */
        internal fun line(role: String, content: String, at: java.time.OffsetDateTime?, now: ZonedDateTime): String {
            val local = at?.atZoneSameInstant(now.zone)
            val time = local?.format(MINUTE)?.let { "$it, " } ?: ""
            return "[$time${ago(local, now)}] $role: $content"
        }

        /** Returns "just now", "5 min ago", "3 hours ago", "yesterday" or "12 days ago", as relate-memory's time_ago. */
        internal fun ago(at: ZonedDateTime?, now: ZonedDateTime): String {
            if (at == null) return "unknown time"
            val seconds = java.time.Duration.between(at, now).toNanos() / 1e9
            val minutes = seconds / 60; val hours = seconds / 3600; val days = seconds / 86400
            return when {
                minutes < 1 -> "just now"
                hours < 1 -> "${minutes.toInt()} min ago"
                days < 1 -> "${hours.toInt()} hour${if (hours.toInt() > 1) "s" else ""} ago"
                days < 2 -> "yesterday"
                else -> "${days.toInt()} days ago"
            }
        }

        private val MINUTE = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        // relate-memory's own notes (Python memory/context.py RECENT_NOTE and EMPTY; internal in the Kotlin library).
        internal const val RECENT_NOTE = "The most recent messages, oldest first. This is the latest state of the conversation."
        internal const val EMPTY_NOTE = "(This is the start of the conversation. There is nothing earlier to remember.)"
        internal const val EXCERPTS_NOTE = "Older parts of this conversation, chosen because they relate to the user's new message. " +
            "They are not the whole history: \"...\" marks a gap. Oldest first."

        /**
         * After [MAX_ROUNDS] rounds of tool calls the model must answer: no tools are offered any more, tool calling is
         * off, and a note says so. (Turning tool calling off alone isn't enough: ADK's Gemini model ignored it.)
         *
         * @param round The model call about to be made, counting from 1.
         * @return [request] unchanged up to round [MAX_ROUNDS]; after that, the request without tools.
         */
        fun limited(request: LlmRequest, round: Int): LlmRequest {
            if (round <= MAX_ROUNDS) return request
            return request.copy(config = request.config.copy(
                tools = emptyList(),
                toolConfig = ToolConfig(FunctionCallingConfig(mode = FunctionCallingConfigMode.NONE)),
                systemInstruction = (request.config.systemInstruction ?: Content()).let { it.copy(parts = it.parts + Part(text = OUT_OF_ROUNDS)) },
            ))
        }
    }
}
