package app.brain2.agent.tasks

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel
import app.brain2.core.privacy.Rehydrator

/**
 * Runs a [TextTask] on a text: the phone's model (Qwen) first; the cloud model only when the user taps for it, with the
 * names in their notes hidden before it goes and put back on the phone after, and the request in the privacy ledger.
 */
class TextTaskAgent(private val db: Brain2Database, private val ai: AiClient) {
    sealed interface Result {
        /** [cloud]: written by the cloud model (names hidden, then restored here); otherwise by the phone's model (Qwen). */
        data class Done(val text: String, val cloud: Boolean) : Result
        /** Qwen can't do it here; [why] says so, and the card offers the cloud. */
        data class NeedsCloud(val why: String) : Result
        data class Failed(val why: String) : Result
    }

    /** On the phone. Too long for Qwen, or Qwen failed or came back empty → [Result.NeedsCloud]. */
    suspend fun onDevice(r: TextTask.Request, text: String): Result {
        if (text.length > TextTask.NANO_MAX_CHARS) return Result.NeedsCloud("This is too long for the model on this phone.")
        return try {
            val out = TextTask.clean(ai.onDeviceText(TextTask.prompt(r, text)).value)
            if (out.isBlank()) Result.NeedsCloud("The model on this phone didn't manage this.") else Result.Done(out, cloud = false)
        } catch (e: AiException) {
            Result.NeedsCloud("The model on this phone couldn't do this just now.")
        } catch (e: Exception) {
            Result.NeedsCloud("The model on this phone isn't available right now.")
        }
    }

    /** In the cloud, after the user tapped: sealed (names hidden, leak checks), ledgered, then names put back. */
    suspend fun inCloud(r: TextTask.Request, text: String): Result {
        val scope = app.brain2.core.privacy.CloudScope.current()
        val outcome = CloudPayload.seal(TextTask.prompt(r, text), scope, ConsentLevel.ONE_ITEM)
        val payload = (outcome as? CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = outcome as CloudPayload.Outcome.Blocked
            db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "text_task", consentLevel = "-", model = ai.cloudModel, payloadText = "",
                payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return Result.Failed("Brain2 stopped this before sending: ${b.report.failures.joinToString()}")
        }
        val id = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "text_task", consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        return try {
            val out = ai.cloudText(payload).value
            db.ledger().finalize(id, "sent", payload.text, out.length, ai.lastCloudModel)
            val back = TextTask.clean(Rehydrator.apply(out, payload.map))
            if (back.isBlank()) Result.Failed("The cloud model came back empty") else Result.Done(back, cloud = true)
        } catch (e: AiException) {
            db.ledger().fail(id, ai.lastCloudModel.ifBlank { ai.cloudModel })
            Result.Failed(if (e.failure == app.brain2.core.ai.AiFailure.QUOTA) "The cloud model's quota is used up for now" else "The cloud model couldn't do it just now")
        }
    }
}
