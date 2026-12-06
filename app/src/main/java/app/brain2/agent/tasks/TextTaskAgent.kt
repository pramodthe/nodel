package app.brain2.agent.tasks

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException

/** Runs a [TextTask] on a text (summarise, rewrite, translate, proofread) with the phone's model. */
class TextTaskAgent(private val ai: AiClient) {
    sealed interface Result {
        data class Done(val text: String) : Result
        /** The phone's model couldn't do it; [why] says so, e.g. "This is too long for the model on this phone." */
        data class Failed(val why: String) : Result
    }

    /**
     * Runs [r] on [text] on the phone.
     *
     * @return The result; [Result.Failed] if the text is too long for one call, or the model failed or wrote nothing.
     */
    suspend fun onDevice(r: TextTask.Request, text: String): Result {
        if (text.length > TextTask.NANO_MAX_CHARS) return Result.Failed("This is too long for the model on this phone.")
        return try {
            val out = TextTask.clean(ai.onDeviceText(TextTask.prompt(r, text)).value)
            if (out.isBlank()) Result.Failed("The model on this phone didn't manage this.") else Result.Done(out)
        } catch (e: AiException) {
            Result.Failed("The model on this phone couldn't do this just now.")
        }
    }
}
