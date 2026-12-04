package app.brain2.memory

import app.brain2.memory.sources.NotesConnector
import app.brain2.memory.sources.SourceSync
import io.github.pramodthe.relatememory.memory.sourceSessionOf
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * What long-term memory learned from one note: the facts its messages state, each with the words of the note that
 * say so.
 */
class NoteMemory(private val memory: Brain2Memory, private val sources: SourceSync) {
    /**
     * One fact a note states.
     *
     * @property id The fact's id in memory.
     * @property source Its subject, e.g. "Anna" ("user" is the writer).
     * @property type Its type as stored, e.g. "RESIDES_AT".
     * @property target Its object, e.g. "Lewes", or a value such as "2026-12-04".
     * @property evidence The words of the note that state it; null if memory kept none.
     * @property ended True if a later note changed or corrected it.
     */
    data class Learned(val id: String, val source: String, val type: String, val target: String, val evidence: String?, val ended: Boolean) {
        /** "Anna RESIDES_AT Lewes", as memory writes a fact. */
        val triple: String get() = "$source $type $target"
    }

    /**
     * A note's facts and where its extraction stands.
     *
     * @property state [WAITING] while parts of it are still to be learned, [DONE], or [NONE] if the note is not in
     *     memory (it has no words, or is in the trash).
     * @property model The model that learned from it; always null now (memory doesn't record it per source).
     * @property onPhoneOnly True if it was kept on the phone because it mentions health.
     */
    data class ForNote(val facts: List<Learned>, val state: String, val model: String?, val onPhoneOnly: Boolean)

    /**
     * Returns what memory learned from a note.
     *
     * @param noteId The Brain2 note, e.g. 42.
     * @return Its facts, current ones first, each once; empty if none were found or extraction has not run yet.
     */
    suspend fun forNote(noteId: Long): ForNote {
        val id = NotesConnector.idOf(noteId)
        val source = sources.sources().firstOrNull { it.id == id } ?: return ForNote(emptyList(), NONE, null, false)
        val found = memory.use { m ->
            val parts = m.conversation(Brain2Memory.USER, source.sessionId).map { it.id }
            if (parts.isEmpty()) emptyList() else m.client.db.run(FACTS, "ids" to parts)
        }
        val facts = found.map { r ->
            Learned(r["id"]?.toString().orEmpty(), r["source"]?.toString().orEmpty(), r["type"]?.toString().orEmpty(), r["target"]?.toString().orEmpty(),
                r["evidence"]?.toString()?.takeIf { it.isNotBlank() }, r["until"] != null)
        }.distinctBy { it.id }.sortedBy { it.ended }
        return ForNote(facts, if (source.pending > 0) WAITING else DONE, null, source.metadata[SourceSync.ON_PHONE] == "true")
    }

    /**
     * Returns the note a memory message came from, e.g. to open it from the memory graph.
     *
     * @param messageId A message in memory, e.g. one a fact quotes.
     * @return The note's id; null if the message is from the chat or another source, or isn't in memory.
     */
    suspend fun noteOfMessage(messageId: String): Long? = runCatching {
        val session = memory.use { m -> m.client.db.run(SESSION_OF, "id" to messageId) }.firstOrNull()?.get("session")?.toString()
        session?.removePrefix(sourceSessionOf(Brain2Memory.USER, ""))?.takeIf { it != session }?.let(NotesConnector::noteOf)
    }.getOrNull()

    /** How many facts memory holds as true now (for the home screen). 0 if none, or if memory can't be read. */
    suspend fun currentFacts(): Int = runCatching {
        memory.use { m -> m.client.db.run("MATCH (:Entity {user_id: ${'$'}user})-[:SUBJECT_OF]->(f:Fact) WHERE f.valid_until IS NULL RETURN count(f) AS n", "user" to Brain2Memory.USER) }
            .firstOrNull()?.get("n")?.let { (it as Number).toInt() } ?: 0
    }.getOrDefault(0)

    /**
     * Answers "Who is [name]?" from the graph: the person's current facts, each with its quote (see [WhoIs]).
     *
     * @param name As asked, e.g. "Priya".
     * @return What memory knows about them, for the text answer ([WhoIs.text]) and the profile card; null if memory
     *   doesn't know that person or can't be read (then the memory agent answers).
     */
    suspend fun whoIs(name: String): WhoIs.Profile? = runCatching {
        memory.use { m ->
            // The graph viewer's data: people with their kind and aliases, and current facts with their quotes.
            val g = m.graphData(Brain2Memory.USER)
            fun kotlinx.serialization.json.JsonObject.str(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            val entities = (g["entities"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            val you = entities.firstOrNull { (it["you"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true }?.str("id")
            val names = entities.mapNotNull { e -> e.str("id")?.let { id -> id to WhoIs.display(e.str("name").orEmpty(), e.str("type")) } }.toMap()
            val people = entities.filter { it.str("type") == "PERSON" && it.str("id") != you }.map { e ->
                WhoIs.Person(names[e.str("id")].orEmpty(), (e["aliases"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull })
            }
            val who = WhoIs.matches(name, people).takeIf { it.isNotEmpty() } ?: return@use null
            val facts = (g["facts"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
                .filter { f -> f.str("ended").isNullOrBlank() && f.str("validUntil").isNullOrBlank() }
                .mapNotNull { f ->
                    fun side(id: String?) = if (id != null && id == you) "user" else names[id]
                    val source = side(f.str("source")) ?: return@mapNotNull null
                    val target = side(f.str("target")) ?: f.str("value") ?: return@mapNotNull null
                    WhoIs.Fact(source, f.str("type").orEmpty(), target, f.str("quote"))
                }
            WhoIs.profile(name, who, facts)
        }
    }.getOrNull()

    /**
     * Returns memory's graph (people, places, facts with their words and notes) for Brain2's cards.
     *
     * Reads the whole graph each time: fine for a person's memory (hundreds of facts), not for a large shared one.
     *
     * @return The graph; null if memory can't be read.
     */
    suspend fun graph(): MemoryGraph? = runCatching { memory.use { m -> MemoryGraph.parse(m.graphData(Brain2Memory.USER)) } }.getOrNull()

    /**
     * The people memory knows by name, most recently added first (for the home screen and Ask's suggestions). Names a
     * small model learned from a sentence's opening verb are tidied ("Paid Priya" is Priya, "Told" is no one), and each
     * person comes once. Empty if none.
     */
    suspend fun people(): List<String> = runCatching {
        memory.use { m -> m.client.db.run("MATCH (e:Entity {user_id: ${'$'}user}) WHERE e.type = 'PERSON' AND e.key <> 'user' RETURN e.name AS name ORDER BY e.created_at DESC", "user" to Brain2Memory.USER) }
            .mapNotNull { it["name"]?.toString()?.let { n -> app.brain2.core.privacy.NameSpotter.tidy(n, "person") } }
            .distinctBy { it.lowercase() }
    }.getOrDefault(emptyList())

    /**
     * Where the user lives, as memory knows it: the place of their current "lives in" fact, e.g. "Brighton".
     *
     * @return The place's name, with capitals; null if memory doesn't know or can't be read.
     */
    suspend fun home(): String? = runCatching {
        memory.use { m ->
            val g = m.graphData(Brain2Memory.USER)
            fun kotlinx.serialization.json.JsonObject.str(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            val entities = (g["entities"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            val you = entities.firstOrNull { (it["you"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true }?.str("id") ?: return@use null
            val byId = entities.associateBy { it.str("id") }
            (g["facts"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
                .filter { f -> f.str("source") == you && f.str("ended").isNullOrBlank() && f.str("validUntil").isNullOrBlank() &&
                    Regex("LIVE|RESID", RegexOption.IGNORE_CASE).containsMatchIn(f.str("type").orEmpty()) }
                .mapNotNull { f -> byId[f.str("target")]?.takeIf { it.str("type") == "LOCATION" }?.str("name") }
                .firstOrNull()?.let { WhoIs.display(it, "LOCATION") }
        }
    }.getOrNull()

    /**
     * What the user has told Brain2 about themselves and still holds: likes, dislikes, diet, allergies.
     *
     * @return One short line each, e.g. "allergic to peanuts". Empty if there are none, or if memory can't be read.
     */
    suspend fun aboutMe(): List<String> = runCatching {
        memory.use { m -> m.preferences(Brain2Memory.USER).map { it.preference.trim() }.filter { it.isNotEmpty() } }
    }.getOrDefault(emptyList())

    companion object {
        const val WAITING = "waiting"; const val DONE = "done"; const val FAILED = "failed"; const val NONE = "none"

        private const val SESSION_OF = """
            MATCH (c:Conversation)-[:HAS_MESSAGE]->(m:Message {id: ${'$'}id}) RETURN c.session_id AS session
        """

        private const val FACTS = """
            MATCH (m:Message)-[st:STATES]->(f:Fact) WHERE m.id IN ${'$'}ids
            MATCH (s:Entity)-[:SUBJECT_OF]->(f)
            OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity)
            RETURN f.id AS id, s.name AS source, f.type AS type, coalesce(o.name, f.value_text) AS target,
                   st.evidence AS evidence, f.valid_until AS until
        """
    }
}
