package app.nodel.memory

import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiResult

// What memory sends to the phone's model: extraction, with the memory library's prompt.

/**
 * Memory extraction with the phone's model (raw message text, so on the phone only), as structured output.
 *
 * @param prompt The memory library's extraction prompt followed by the message.
 * @return What the model found, in the library's answer shape; empty lists if it found nothing.
 * @throws app.nodel.core.ai.AiException If the model isn't downloaded, won't load, stalls or writes invalid JSON.
 */
suspend fun AiClient.memoryExtract(prompt: String): AiResult<MemExtraction> =
    onDeviceObject(MemExtraction.serializer(), prompt, maxTokens = 1_500)
