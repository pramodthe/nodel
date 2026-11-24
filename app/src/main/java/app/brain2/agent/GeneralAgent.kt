package app.brain2.agent

import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import app.brain2.ai.AiClient
import app.brain2.ai.AiException
import app.brain2.ai.Prompts
import app.brain2.data.Brain2Database
import app.brain2.data.LedgerItem
import app.brain2.privacy.CloudPayload
import app.brain2.privacy.ConsentLevel
import app.brain2.privacy.Redactor
import app.brain2.privacy.Rehydrator
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The general agent (spec/agent-architecture.md §3.3): everyday questions that are not about the user's notes.
 * The on-device model answers on the phone; the cloud model only when the user taps for it, over a redacted, logged payload.
 * It never sees the user's notes.
 */
class GeneralAgent(private val db: Brain2Database, private val ai: AiClient) {
    sealed interface Reply {
        data class Text(val text: String, val cloud: Boolean) : Reply
        data class Failed(val reason: String) : Reply
    }

    private fun today() = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK))

    /** Last two exchanges, so "and in French?" works. */
    private fun history(h: List<Pair<String, String>>) = h.takeLast(2).joinToString("\n") { (q, a) -> "User: $q\nBrain2: ${a.take(400)}" }

    suspend fun answer(message: String, recent: List<Pair<String, String>> = emptyList()): Reply =
        Tracing.span("general_agent", input = mapOf("message" to message, "history_turns" to recent.size)) { s ->
            answerImpl(message, recent).also { s.output("reply" to it.toString()) }
        }

    private suspend fun answerImpl(message: String, recent: List<Pair<String, String>>): Reply = try {
        val r = ai.general(Prompts.general(message, today(), history(recent)))
        if (r.value.isBlank()) Reply.Failed("The on-device model didn't answer") else Reply.Text(r.value, cloud = false)
    } catch (e: AiException) { Reply.Failed("The on-device model is ${e.failure.name.lowercase().replace('_', ' ')} right now") }

    suspend fun answerInCloud(message: String, recent: List<Pair<String, String>> = emptyList()): Reply =
        Tracing.span("general_agent.cloud", input = mapOf("message" to message)) { s ->
            answerInCloudImpl(message, recent).also { s.output("reply" to it.toString()) }
        }

    private suspend fun answerInCloudImpl(message: String, recent: List<Pair<String, String>>): Reply {
        val scope = Redactor.scopeFrom(db.retrieval().aliases())
        val outcome = CloudPayload.seal(Prompts.general(message, today(), history(recent)), scope, ConsentLevel.ONE_ITEM)
        val payload = (outcome as? CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = outcome as CloudPayload.Outcome.Blocked
            db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "general", consentLevel = "-", model = ai.cloudModel, payloadText = "",
                payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return Reply.Failed("Blocked before sending: ${b.report.failures.joinToString()}")
        }
        val id = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "general", consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        return try {
            val r = ai.generalCloud(payload)
            db.ledger().finalize(id, "sent", payload.text, r.value.length, ai.lastCloudModel)
            Reply.Text(Rehydrator.apply(r.value, payload.map), cloud = true)
        } catch (e: AiException) {
            db.ledger().finalize(id, "failed", "", 0, ai.cloudModel)
            Reply.Failed("The cloud model is ${e.failure.name.lowercase().replace('_', ' ')}")
        }
    }
}
