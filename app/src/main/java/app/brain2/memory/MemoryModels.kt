package app.brain2.memory

import app.brain2.core.ai.AiClient
import app.brain2.core.privacy.CloudPayload

/**
 * The model calls memory makes: Qwen on the phone, and the cloud model (Fireworks) for a sealed payload. One place, so
 * a test can stand in for the models and see exactly what each one is given.
 */
interface MemoryModels {
    /** The cloud model, e.g. "accounts/fireworks/models/qwen3p8-max" (for the privacy ledger). */
    val cloudModel: String

    /** The cloud model that answered the last call; "" before one. */
    val lastCloudModel: String

    /**
     * Lists the names in a text, on the phone.
     *
     * @throws app.brain2.core.ai.AiException If the phone's model can't answer.
     */
    suspend fun spotNames(text: String): SpottedNames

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

    /** The phone's model, e.g. "Qwen3.5-4B (NPU)". */
    suspend fun phoneModelName(): String

    /**
     * Plain text from the cloud model over a sealed payload (names already hidden).
     *
     * @throws app.brain2.core.ai.AiException If there is no key or the cloud call failed.
     */
    suspend fun cloudText(payload: CloudPayload): String
}

/** The app's models, through [AiClient]. */
class AiMemoryModels(private val ai: AiClient) : MemoryModels {
    override val cloudModel: String get() = ai.cloudModel
    override val lastCloudModel: String get() = ai.lastCloudModel
    override suspend fun spotNames(text: String) = ai.spotNames(text).value
    override suspend fun extractOnPhone(prompt: String) = ai.memoryExtract(prompt).value
    override suspend fun textOnPhone(prompt: String) = ai.onDeviceText(prompt).value
    override suspend fun phoneModelName() = ai.onDeviceModelName()
    override suspend fun cloudText(payload: CloudPayload) = ai.cloudText(payload).value
}
