package app.brain2.agent

import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import app.brain2.agent.device.DeviceRules
import app.brain2.ai.AiClient
import app.brain2.data.Brain2Database

/** Which agent handles a turn (spec/agent-architecture.md §3.1). */
enum class Intent { DEVICE, BRAIN2_ACTION, MEMORY, GENERAL }

/**
 * The router's deterministic part: decides most turns without a model call (every call
 * saved is ~1 s). Returns null when only a model can tell.
 */
object RouterRules {
    private val GREETING = Regex("^(?:hi|hello|hey|hiya|yo|good (?:morning|afternoon|evening|night)|thanks|thank you|cheers|how are you|who are you|what can you do|what are you|are you there)\\b")
    private val STRONG_GENERAL = Regex("^(?:tell me (?:a|another) (?:joke|story|fun fact)|(?:write|compose)\\b|translate\\b|spell\\b|calculate\\b|convert\\b|what(?:'s| is) \\d|[\\d\\s+*/x().%-]+=?$)")
    private val WORLD = Regex("^(?:what is (?:a|an|the)\\b|what's (?:a|an|the)\\b|what are\\b|who (?:was|were|invented|wrote|discovered|painted|founded)\\b|when (?:was|did (?!i\\b|we\\b))|where (?:is|are) the\\b|how (?:many|much is|far|tall|old is|do you|does|long does it take)\\b|define\\b|explain\\b|what does .+ mean|why (?:is|are|do|does) (?:the|a|an)\\b)")
    private val FIRST_PERSON = Regex("\\b(?:i|i'm|i've|i'd|i'll|me|my|mine|myself|we|we're|we've|our|ours|us)\\b")
    /** "me" after a command verb ("time me", "wake me", "find me") is not a sign of a question about the user's life. */
    private val HELPER_ME = Regex("\\b(?:tell|give|show|help|let|teach|time|wake|find|get|take|send|bring|call|text|email|remind) me\\b")
    private val QUESTION = Regex("^(?:what|what's|when|where|who|who's|whom|whose|why|how|which|did|do|does|was|were|is|are|am|have|has|had|can|could|should|would|will)\\b")

    fun quick(text: String, names: Collection<String>): Intent? {
        val raw = text.lowercase().replace('’', '\'').trim()
        if (GREETING.containsMatchIn(raw) && raw.split(Regex("\\s+")).size <= 6) return Intent.GENERAL
        if (DeviceRules.parse(text) != null) return Intent.DEVICE
        // Retrieving something Brain2 stored (a receipt, a letter, a photo) is a memory request, never a phone command.
        if (DeviceRules.isRetrieval(text)) return Intent.MEMORY
        if (Agent.looksLikeAction(text)) return Intent.BRAIN2_ACTION
        if (DeviceRules.looksLikeDevice(text)) return Intent.DEVICE
        val n = DeviceRules.norm(text)
        if (STRONG_GENERAL.containsMatchIn(n)) return Intent.GENERAL
        val personal = FIRST_PERSON.containsMatchIn(n.replace(HELPER_ME, " "))
        val named = names.any { it.length >= 3 && Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(n) }
        // Questions about the user's life go to memory; statements ("I want to get up at six") are left to the model.
        val question = raw.endsWith("?") || QUESTION.containsMatchIn(n)
        if ((personal || named) && question) return Intent.MEMORY
        if (WORLD.containsMatchIn(n)) return Intent.GENERAL
        return null
    }
}

/** Rules first; the on-device model (on the phone) only for what the rules can't place. Defaults to the memory agent. */
class Router(private val db: Brain2Database, private val ai: AiClient) {
    data class Decision(val intent: Intent, val by: String)

    suspend fun route(text: String): Decision = Tracing.span("router", input = mapOf("text" to text)) { s ->
        routeImpl(text).also { s.output("intent" to it.intent, "by" to it.by).tag("route:${it.by}") }
    }

    private suspend fun routeImpl(text: String): Decision {
        val names = db.retrieval().aliases().filter { it.type != "thing" }.map { it.alias.lowercase() }.distinct()
        RouterRules.quick(text, names)?.let { return Decision(it, "rules") }
        val r = runCatching { ai.route(text) }.getOrNull() ?: return Decision(Intent.MEMORY, "default")
        val intent = when (r.value.intent.trim().lowercase()) {
            "device" -> Intent.DEVICE; "general" -> Intent.GENERAL; "notes" -> Intent.BRAIN2_ACTION; else -> Intent.MEMORY
        }
        return Decision(intent, r.engine.ifEmpty { "model" })
    }
}
