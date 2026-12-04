package app.brain2.memory.sources

import java.time.OffsetDateTime

/**
 * One item from one of the user's sources, ready to go into memory as a source (relate-memory's `Memory.addSource`).
 *
 * @property id The source's id in memory: its connector's prefix and the item's own id, e.g. "note-42".
 * @property text What memory reads and learns from, e.g. a note's text, or "Calendar: dinner with Anna at Gion,
 *     Friday 5 December 2026, 19:00".
 * @property kind What it is: "note", "document", "event", "contact" or "email".
 * @property title Its name in search results, the agent's tools and the graph, e.g. "Kyoto trip"; null if none.
 * @property author Who wrote it; null means the user did, so it can change the user's facts and preferences. With an
 *     author ("Anna", for an email from her), "I" in it is that person, and it never changes the user's own facts.
 * @property createdAt When it was written; null means now.
 * @property onPhoneOnly True if it is about health: it is learned by the phone's model (Qwen) only, and its words never
 *     reach the cloud (see HealthGuard).
 */
data class SourceItem(
    val id: String,
    val text: String,
    val kind: String,
    val title: String? = null,
    val author: String? = null,
    val createdAt: OffsetDateTime? = null,
    val onPhoneOnly: Boolean = false,
)

/**
 * A place Brain2 reads the user's things from, for memory: notes and documents, the calendar, starred contacts, and later
 * email or Health Connect.
 *
 * Every item a connector returns becomes a source in memory ([SourceSync]); an item it no longer returns is forgotten
 * (the facts only it taught go, and a fact it had ended is current again).
 *
 * An email connector (not built yet) returns each message with kind "email", the sender as [SourceItem.author] (so "I"
 * in it is the sender, and it never changes the user's own facts), the subject as the title, the sent time as
 * [SourceItem.createdAt], and an id such as "gmail:18c2f0".
 */
interface Connector {
    /** The start of every source id this connector owns, e.g. "note-". No two connectors share one. */
    val prefix: String

    /**
     * Returns everything this connector has now.
     *
     * @return The items, each with an id that starts with [prefix]; null if the source can't be read now (e.g. its
     *     permission isn't granted), so nothing of it is forgotten.
     */
    suspend fun items(): List<SourceItem>?
}
