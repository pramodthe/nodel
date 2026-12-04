package app.brain2.memory

import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

/**
 * The shape of relate-memory's extraction answer, as a structured-output schema for the phone's model. A grammar built
 * from it fixes the keys, and the result is turned back into the JSON text the memory library reads and checks. The
 * rules for what to extract stay in the library's prompt.
 */
@Serializable
@Generable(description = "Entities, relations between them, ended facts and the user's preferences found in one message")
data class MemExtraction(
    @Guide(description = "Every entity the relations below use, each once")
    val entities: List<MemEntity> = emptyList(),
    @Guide(description = "Facts the message states between two of the entities")
    val relations: List<MemRelation> = emptyList(),
    @Guide(description = "Current facts the user's message says are no longer true or never were")
    val ended: List<MemEnded> = emptyList(),
    @Guide(description = "The user's own likes, dislikes, needs and habits")
    val preferences: List<MemPreference> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "A person, organization, place, event or thing in the message")
data class MemEntity(
    @Guide(description = "The shortest clear name, e.g. 'Anna'; the user is 'user'")
    val name: String,
    @Guide(description = "One of: PERSON, ORGANIZATION, LOCATION, EVENT, OBJECT")
    val type: String,
    @Guide(description = "Other words for it in the message, e.g. ['sister']; empty if none")
    val aliases: List<String> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "One fact: source TYPE target, with the words of the message that state it")
data class MemRelation(
    @Guide(description = "The name of one entity from the entities list")
    val source: String,
    @Guide(description = "One of the allowed relation types, e.g. SIBLING_OF")
    val type: String,
    @Guide(description = "The name of another entity from the entities list")
    val target: String,
    @Guide(description = "0.0 to 1.0: how clearly the message states it")
    val confidence: Double = 1.0,
    @Guide(description = "A few words copied exactly from the message that state this fact")
    val evidence: String,
) {
    companion object
}

@Serializable
@Generable(description = "A listed current fact the message says ended or was never true")
data class MemEnded(
    val source: String,
    val type: String,
    val target: String,
    @Guide(description = "true if it was never true; false if it was true until now")
    val correction: Boolean = false,
    @Guide(description = "A few words copied exactly from the message that say so")
    val evidence: String,
) {
    companion object
}

@Serializable
@Generable(description = "Something the user says about their own likes, dislikes, needs or habits")
data class MemPreference(
    @Guide(description = "One of: food, drink, diet_health, accommodation, transport, activities, schedule, budget, communication, other")
    val category: String,
    @Guide(description = "A short statement, e.g. 'dislikes apples'")
    val preference: String,
    @Guide(description = "When or where it applies, else null")
    val context: String? = null,
    @Guide(description = "The exact text of the current preference it changes, else null")
    val replaces: String? = null,
    val confidence: Double = 1.0,
    @Guide(description = "A few words copied exactly from the message that state it")
    val evidence: String,
) {
    companion object
}

/** The names Qwen finds in a text on the phone, so they can be hidden before the text goes to the cloud. */
@Serializable
@Generable(description = "Every proper name in the text")
data class SpottedNames(
    @Guide(description = "Each name of a person, place, organisation or other named thing, once")
    val names: List<SpottedName> = emptyList(),
) {
    companion object
}

@Serializable
@Generable(description = "One proper name copied from the text")
data class SpottedName(
    @Guide(description = "The name exactly as written in the text, e.g. 'Anna' or 'Hotel Granvia'")
    val name: String,
    @Guide(description = "One of: person, place, org, other")
    val kind: String = "other",
) {
    companion object
}
