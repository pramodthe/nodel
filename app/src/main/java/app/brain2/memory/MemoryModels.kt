package app.brain2.memory

import app.brain2.core.ai.AiClient

/**
 * The model calls memory makes, all to the phone's model. One place, so a test can stand in for the model and see
 * exactly what each call is given.
 */
interface MemoryModels {
    /**
     * Extracts the facts of one message on the phone, as structured output.
     *
     * @param prompt The memory library's extraction prompt followed by the message.
     * @throws app.brain2.core.ai.AiException If the phone's model can't answer.
     */
    suspend fun extractOnPhone(prompt: String): MemExtraction

    /**
     * Plain text from the phone's model.
     *
     * @throws app.brain2.core.ai.AiException If the phone's model can't answer.
     */
    suspend fun textOnPhone(prompt: String): String

    /** The phone's model, e.g. "LFM3-1.7B (NPU)". */
    suspend fun phoneModelName(): String
}

/** The app's model, through [AiClient]. */
class AiMemoryModels(private val ai: AiClient) : MemoryModels {
    override suspend fun extractOnPhone(prompt: String) = ai.memoryExtract(prompt).value
    override suspend fun textOnPhone(prompt: String) = ai.onDeviceText(prompt).value
    override suspend fun phoneModelName() = ai.onDeviceModelName()
}
