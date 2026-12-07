package app.brain2.memory

import app.brain2.core.ai.AiClient

/**
 * The model calls memory makes, all on the phone: the language model (LFM3) and the decision model (d1). One place, so
 * a test can stand in for the models and see exactly what each call is given.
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

    /**
     * Text from the phone's model that follows a GBNF [grammar], e.g. JSON of one shape.
     *
     * @throws app.brain2.core.ai.AiException If the phone's model can't answer.
     */
    suspend fun textWithGrammar(prompt: String, grammar: String, maxTokens: Int): String

    /**
     * Who and what [text] names, for [labels] (each with a description), from GLiNER2.5 on the phone.
     *
     * @return The spans found; null when GLiNER isn't on the phone, so LFM3 lists them instead.
     * @throws app.brain2.core.ai.AiException If GLiNER can't answer.
     */
    suspend fun entities(text: String, labels: Map<String, String>): List<app.brain2.core.ai.Gliner.Span>? = null

    /** True when the decision model (d1) is on the phone, so [yesNo] can answer. */
    fun canDecide(): Boolean

    /**
     * d1's probability of yes for each of [questions] (by id) about [state].
     *
     * @throws app.brain2.core.ai.AiException If d1 can't answer.
     */
    suspend fun yesNo(state: String, questions: Map<String, String>): Map<String, Double>
}

/** The app's model, through [AiClient]. */
class AiMemoryModels(private val ai: AiClient) : MemoryModels {
    override suspend fun extractOnPhone(prompt: String) = ai.memoryExtract(prompt).value
    override suspend fun textOnPhone(prompt: String) = ai.onDeviceText(prompt).value
    override suspend fun phoneModelName() = ai.onDeviceModelName()
    override suspend fun textWithGrammar(prompt: String, grammar: String, maxTokens: Int) =
        ai.local.generate(AiClient.SYSTEM, prompt, grammar, maxTokens).text
    override suspend fun entities(text: String, labels: Map<String, String>) =
        if (ai.gliner.isInstalled()) ai.gliner.entities(text, labels) else null
    override fun canDecide() = ai.decider.isInstalled()
    override suspend fun yesNo(state: String, questions: Map<String, String>) = ai.decider.yesNo(state, questions)
}
