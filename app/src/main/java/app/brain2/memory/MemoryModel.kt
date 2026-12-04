package app.brain2.memory

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.fillPrompt

// What memory sends to the phone's model: extraction (the library's prompt) and finding names before a cloud call.

/** Memory's own prompt (extraction uses the memory library's prompt). */
object MemoryPrompts {
    /** Lists the names in a text, so they can be replaced by tokens before the text goes to the cloud. */
    fun spotNames(text: String): String = fillPrompt("""
        List every proper name in the text below: people, places, organisations (companies, shops, schools, clinics), and other named things (products, pets, events).
        Copy each name exactly as it is written. Include every name, even one mentioned in passing.
        Do not list ordinary words, dates, amounts, or the writer ("I", "me", "my").

        Text: {{text}}
    """, "text" to text)
}

/**
 * Memory extraction with the phone's model (raw message text, so on the phone only), as structured output.
 *
 * @param prompt The memory library's extraction prompt followed by the message.
 * @return What the model found, in the library's answer shape; empty lists if it found nothing.
 * @throws app.brain2.core.ai.AiException If the model isn't downloaded, won't load, stalls or writes invalid JSON.
 */
suspend fun AiClient.memoryExtract(prompt: String): AiResult<MemExtraction> =
    onDeviceObject(MemExtraction.serializer(), prompt, maxTokens = 1_500)

/**
 * Lists the names in a text with the phone's model (raw text, so on the phone only), before the text is redacted for
 * the cloud.
 *
 * @param text The new text, e.g. "My sister Anna lives in Hove."
 * @return The names the model found with their kind (person, place, org, other); empty if it found none.
 * @throws app.brain2.core.ai.AiException If the model isn't downloaded, won't load, stalls or writes invalid JSON.
 */
suspend fun AiClient.spotNames(text: String): AiResult<SpottedNames> =
    onDeviceObject(SpottedNames.serializer(), MemoryPrompts.spotNames(text), maxTokens = 400)
