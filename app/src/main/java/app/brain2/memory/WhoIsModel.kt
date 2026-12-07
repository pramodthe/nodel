package app.brain2.memory

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.ai.fillPrompt
import app.brain2.core.data.Brain2Database
import app.brain2.retrieval.Lexical
import java.time.LocalDate

/**
 * The sentence at the top of a "Who is Daniel?" card, written by LFM3 from the user's notes that name the person:
 * "Daniel is a sound engineer who is described as "really funny"." The card's facts come from the graph, which can be
 * thin or vague; this says who they are in the user's own words.
 *
 * Only notes that name the person are given, oldest first (where they came into the user's life), at most [NOTES]. Only
 * the first sentence is kept, and only if it starts with the name: on Maya's notes the 1.7B model's first sentence was
 * reliable, the ones after it sometimes joined facts that the notes keep apart ("he lives in Kemp Town with her").
 * A general answer prompt made it write "You are Daniel…", hence a prompt of its own.
 */
object WhoIsModel {
    private const val NOTES = 6

    /**
     * One sentence about [name] from the notes that name them, or null.
     *
     * @param name As the card shows it, e.g. "Daniel" or "Aunt Carol".
     * @return E.g. "Daniel is a sound engineer who is described as "really funny"."; null if no note names them, the
     *   model found nothing, or its first sentence doesn't start with the name.
     */
    suspend fun summary(ai: AiClient, db: Brain2Database, name: String, today: LocalDate = LocalDate.now()): String? {
        val match = Lexical.ftsMatch(Lexical.keywords(name)) ?: return null
        val pieces = db.retrieval().chunksForNotes(db.retrieval().ftsNoteIds(match))
            .filter { it.text.contains(name, ignoreCase = true) }.sortedBy { it.noteDate }.distinctBy { it.noteId }.take(NOTES)
        if (pieces.isEmpty()) return null
        val sources = pieces.mapIndexed { i, c -> "[${i + 1}] (${c.noteDate.take(10)}, note) \"${c.text.replace('\n', ' ').take(600)}\"" }
        val out = try { ai.onDeviceText(prompt(name, sources.joinToString("\n"), today), maxTokens = 160).value } catch (e: AiException) { return null }
        return firstSentence(out, name).also { if (it == null) android.util.Log.i("Brain2Memory", "no card sentence for $name; the model wrote: ${out.take(200)}") }
    }

    /** The prompt: describe [name] from [sources], starting with their name. */
    fun prompt(name: String, sources: String, today: LocalDate): String = fillPrompt("""
        You describe one person from the user's own diary, using ONLY the numbered sources below. Today is $today.
        The diary's writer is the user: "I", "me" and "my" in a source mean the user, never {{name}}.
        Rules:
        - Write one or two short sentences about {{name}}, starting with "{{name}} is" or "{{name}} was".
        - Say who {{name}} is to the user (a friend, family, a colleague, a contact…) and what the sources say they do, only as the sources state it.
        - Call the user "you". Cite every claim with its source number in square brackets, like [1] or [2][3].
        - If no source says anything about {{name}}, reply with the single word NOT_FOUND.

        Sources:
        {{sources}}
    """, "name" to name, "sources" to sources)

    /**
     * The model's first sentence, if it is about [name]: citation marks removed.
     *
     * @return E.g. "Rosa is Daniel's sister."; null for NOT_FOUND, or when the first sentence doesn't start with the
     *   name or says the notes don't describe them.
     */
    fun firstSentence(answer: String, name: String): String? {
        if (answer.trim().startsWith("NOT_FOUND")) return null
        val first = answer.trim().split(Regex("(?<=[.!?])\\s+")).firstOrNull()
            ?.replace(Regex("\\s*\\[\\d{1,2}](?:\\s*(?:,|and)?\\s*\\[\\d{1,2}])*"), "")
            ?.replace(Regex(",?\\s*(?:according to|as noted in|as stated in|as mentioned in)(?: the)?(?: sources?| notes?)?(?=\\s*[.,;]|$)"), "")
            ?.replace(Regex(",?\\s*(?:according to|as noted in|as stated in)(?: the)? (?:source|sources|notes?)\\b"), "")
            ?.replace(Regex("\\s+([.,;!?])"), "$1")?.trim() ?: return null
        if (!first.startsWith(name, ignoreCase = true) || NOTHING.containsMatchIn(first.lowercase())) return null
        // "…for the user and themselves" reads "…for you"; a run-on sentence stops at a comma near [MAX_CHARS].
        val you = first.replace(Regex("\\bthe user's\\b"), "your").replace(Regex("\\bthe user\\b"), "you")
        if (you.length <= MAX_CHARS) return you
        val cut = you.lastIndexOf(", ", MAX_CHARS).takeIf { it > name.length + 10 } ?: return you.take(MAX_CHARS).substringBeforeLast(' ') + "…"
        return you.substring(0, cut) + "."
    }
    private const val MAX_CHARS = 200

    // "…but there is no source that describes Sam as a friend": says nothing about them.
    private val NOTHING = Regex("\\bno source|\\bnot (?:described|stated|mentioned)")
}
