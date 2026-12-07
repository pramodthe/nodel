package app.brain2.genui

import app.brain2.memory.WhoIs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The profile card for "Who is Priya?": one person as memory knows them, laid out on the phone with Brain2's A2UI
 * catalogue (the PersonCard component). Nothing is sent: the data comes from the context graph on the phone.
 */
object PersonSurface {
    /**
     * Returns the A2UI messages for [p]'s profile card.
     *
     * @param p What memory knows, from [app.brain2.memory.NoteMemory.whoIs].
     * @return The messages, ready for the chat to draw: createSurface, updateDataModel, updateComponents.
     */
    fun messages(p: WhoIs.Profile): List<String> {
        val record = buildJsonObject {
            put("name", p.name)
            if (p.also.isNotEmpty()) put("subtitle", "Your " + p.also.joinToString(", "))
            p.summary?.let { put("summary", it) }
            put("items", JsonArray(p.lines.map { (sentence, quote) ->
                buildJsonObject { put("text", sentence); quote?.let { put("quote", it) } }
            }))
            if (p.more > 0) put("more", p.more)
        }
        return GenUiEngine.compile(listOf(Part("p0", "PersonCard", "d.person", null)), Dataset(buildJsonObject { put("person", record) }))
    }
}
