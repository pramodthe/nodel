package app.nodel.memory

import app.nodel.memory.sources.NotesConnector
import app.nodel.memory.sources.SourceSync
import io.github.pramodthe.relatememory.memory.sourceSessionOf
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * What long-term memory learned from one note: the facts its messages state, each with the words of the note that
 * say so.
 */
class NoteMemory(private val memory: NodelMemory, private val sources: SourceSync) {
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
     */
    data class ForNote(val facts: List<Learned>, val state: String)

    /**
     * Returns what memory learned from a note.
     *
     * @param noteId The Nodel note, e.g. 42.
     * @return Its facts, current ones first, each once; empty if none were found or extraction has not run yet.
     */
    suspend fun forNote(noteId: Long): ForNote {
        val id = NotesConnector.idOf(noteId)
        val source = sources.sources().firstOrNull { it.id == id } ?: return ForNote(emptyList(), NONE)
        val found = memory.use { m ->
            val parts = m.conversation(NodelMemory.USER, source.sessionId).map { it.id }
            if (parts.isEmpty()) emptyList() else m.client.db.run(FACTS, "ids" to parts)
        }
        val facts = found.map { r ->
            Learned(r["id"]?.toString().orEmpty(), r["source"]?.toString().orEmpty(), r["type"]?.toString().orEmpty(), r["target"]?.toString().orEmpty(),
                r["evidence"]?.toString()?.takeIf { it.isNotBlank() }, r["until"] != null)
        }.distinctBy { it.id }.sortedBy { it.ended }
        return ForNote(facts, if (source.pending > 0) WAITING else DONE)
    }

    /**
     * Returns the note a memory message came from, e.g. to open it from the memory graph.
     *
     * @param messageId A message in memory, e.g. one a fact quotes.
     * @return The note's id; null if the message is from the chat or another source, or isn't in memory.
     */
    suspend fun noteOfMessage(messageId: String): Long? = runCatching {
        val session = memory.use { m -> m.client.db.run(SESSION_OF, "id" to messageId) }.firstOrNull()?.get("session")?.toString()
        session?.removePrefix(sourceSessionOf(NodelMemory.USER, ""))?.takeIf { it != session }?.let(NotesConnector::noteOf)
    }.getOrNull()

    /** How many facts memory holds as true now (for the home screen). 0 if none, or if memory can't be read. */
    suspend fun currentFacts(): Int = runCatching {
        memory.use { m -> m.client.db.run("MATCH (:Entity {user_id: ${'$'}user})-[:SUBJECT_OF]->(f:Fact) WHERE f.valid_until IS NULL RETURN count(f) AS n", "user" to NodelMemory.USER) }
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
            val g = m.graphData(NodelMemory.USER)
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
     * Returns memory's graph (people, places, facts with their words and notes) for Nodel's cards.
     *
     * Reads the whole graph each time: fine for a person's memory (hundreds of facts), not for a large shared one.
     *
     * @return The graph; null if memory can't be read.
     */
    suspend fun graph(): MemoryGraph? = runCatching { memory.use { m -> MemoryGraph.parse(m.graphData(NodelMemory.USER)) } }.getOrNull()

    /**
     * The people memory knows by name, most recently added first (for the home screen and Ask's suggestions). Names a
     * small model learned from a sentence's opening verb are tidied ("Paid Priya" is Priya, "Told" is no one), and each
     * person comes once. Empty if none.
     */
    suspend fun people(): List<String> = runCatching {
        memory.use { m -> m.client.db.run("MATCH (e:Entity {user_id: ${'$'}user}) WHERE e.type = 'PERSON' AND e.key <> 'user' RETURN e.name AS name ORDER BY e.created_at DESC", "user" to NodelMemory.USER) }
            .mapNotNull { it["name"]?.toString()?.let { n -> app.nodel.core.privacy.NameSpotter.tidy(n, "person") } }
            .distinctBy { it.lowercase() }
    }.getOrDefault(emptyList())

    /**
     * The person memory knows best, by how many facts are about them, for Ask's starters ("Who is Priya?"); null when
     * it knows no one. The newest person isn't used: a festival taken for a name ("Guru Nanak Jayanti") was the starter.
     */
    suspend fun bestKnownPerson(): String? = closePeople(1).firstOrNull()?.firstOrNull()

    /**
     * The people memory knows best, most facts first, with their other names ("Priya", "Pri"): who the user is close to,
     * so voice mode's mascot can look pleased when one comes up.
     *
     * @param limit How many people, e.g. 5.
     * @return Each person's names, the main one first; empty when memory knows no one or can't be read.
     */
    suspend fun closePeople(limit: Int = 5): List<List<String>> = runCatching {
        memory.use { m -> m.client.db.run("MATCH (e:Entity {user_id: ${'$'}user}) WHERE e.type = 'PERSON' AND e.key <> 'user' " +
            "OPTIONAL MATCH (e)-[r]-() WITH e, count(r) AS n ORDER BY n DESC LIMIT ${'$'}limit RETURN e.name AS name, e.aliases AS aliases, n",
            "user" to NodelMemory.USER, "limit" to limit.toLong()) }
            .mapNotNull { r ->
                val name = r["name"]?.toString()?.let { n -> app.nodel.core.privacy.NameSpotter.tidy(n, "person") } ?: return@mapNotNull null
                listOf(name) + (r["aliases"] as? List<*>).orEmpty().mapNotNull { it?.toString()?.takeIf { a -> a.length >= 3 } }
            }
    }.getOrDefault(emptyList())

    /**
     * Where the user lives, as memory knows it: the place of their current "lives in" fact, e.g. "Brighton".
     *
     * @return The place's name, with capitals; null if memory doesn't know or can't be read.
     */
    suspend fun home(): String? = runCatching {
        memory.use { m ->
            val g = m.graphData(NodelMemory.USER)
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
     * The people memory links to the people a question names, e.g. Rosa for "What's the phone number for Daniel's
     * sister?" when memory knows Daniel and Rosa are related. Ask searches the notes for them too, so a question that
     * names someone only by their link to another person still finds the notes that use their name.
     *
     * Only names come from here: the answer still comes from the notes, in their words, because a fact a small model
     * learned can be wrong. Reads every current link between two people each time (fine for one person's memory).
     *
     * @param question As asked, e.g. "How much have I paid towards the deposit on the flat owned by Daniel's sister?".
     * @return At most three names the question doesn't say, family first when it asks about family ("sister",
     *   "mum"…), e.g. ["Rosa"]. Empty if it names no one memory links to anyone, or memory can't be read.
     */
    suspend fun linkedPeople(question: String): List<String> = runCatching {
        val rows = memory.use { m -> m.client.db.run(LINKS, "user" to NodelMemory.USER) }
        fun aliases(v: Any?) = (v as? List<*>).orEmpty().filterIsInstance<String>()
        linked(question, rows.map { r -> Link(r["a"].toString(), aliases(r["aa"]), r["type"].toString(), r["b"].toString(), aliases(r["ba"])) })
    }.getOrDefault(emptyList())

    /**
     * What the user said in Ask's chat that taught memory something, closest to a question first: "My sister Anna lives
     * in Melbourne" for "Where does Anna live?". Ask gives these to the answer next to the notes, so something told only
     * in the chat is answered in the user's own words.
     *
     * Words are compared as written, not by meaning: a statement that shares no word with the question isn't found.
     * Questions and commands said in the chat are left out. Reads every chat message that stated a fact each time.
     *
     * @param question As asked, e.g. "Where does Anna live?".
     * @param limit The most statements to return, e.g. 3.
     * @return The statements, most words shared first, then the newest; empty if none shares a word, or memory can't be
     *   read.
     */
    suspend fun toldInChat(question: String, limit: Int = 3): List<app.nodel.retrieval.ToldInChat> = runCatching {
        val rows = memory.use { m -> m.client.db.run(TOLD, "prefix" to sourceSessionOf(NodelMemory.USER, "")) }
        val asked = app.nodel.retrieval.Lexical.keywords(question).filter { it.length >= 3 }.toSet()
        rows.mapNotNull { r ->
            val text = r["text"]?.toString()?.trim().orEmpty()
            if (text.isEmpty() || text.endsWith("?") || text.equals(question.trim(), ignoreCase = true)) return@mapNotNull null
            val shared = app.nodel.retrieval.Lexical.keywords(text).count { it in asked }
            if (shared == 0) null else Triple(text, r["at"]?.toString().orEmpty(), shared)
        }.distinctBy { it.first.lowercase() }
            .sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenByDescending { it.second })
            .take(limit)
            .map { (text, at, _) -> app.nodel.retrieval.ToldInChat(text, runCatching { java.time.LocalDate.parse(at.take(10)) }.getOrNull()) }
    }.getOrDefault(emptyList())

    /** A current fact between two people, as stored: "Rang Daniel" RELATIVE_OF "Rosa", with what else each is called. */
    internal data class Link(val a: String, val aAliases: List<String>, val type: String, val b: String, val bAliases: List<String>)

    /**
     * What the user has told Nodel about themselves and still holds: likes, dislikes, diet, allergies.
     *
     * @return One short line each, e.g. "allergic to peanuts". Empty if there are none, or if memory can't be read.
     */
    suspend fun aboutMe(): List<String> = runCatching {
        memory.use { m -> m.preferences(NodelMemory.USER).map { it.preference.trim() }.filter { it.isNotEmpty() } }
    }.getOrDefault(emptyList())

    companion object {
        const val WAITING = "waiting"; const val DONE = "done"; const val FAILED = "failed"; const val NONE = "none"

        // The user's messages in the chat (not a note's or an email's session) that stated at least one fact.
        private const val TOLD = """
            MATCH (c:Conversation)-[:HAS_MESSAGE]->(m:Message)-[:STATES]->(:Fact)
            WHERE m.role = 'user' AND NOT c.session_id STARTS WITH ${'$'}prefix
            RETURN DISTINCT m.content AS text, m.created_at AS at
        """
        // Every current fact between two people other than the user.
        private const val LINKS = """
            MATCH (a:Entity {user_id: ${'$'}user})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(b:Entity {user_id: ${'$'}user})
            WHERE f.valid_until IS NULL AND a.type = 'PERSON' AND b.type = 'PERSON' AND a.key <> 'user' AND b.key <> 'user'
            RETURN a.name AS a, a.aliases AS aa, f.type AS type, b.name AS b, b.aliases AS ba
        """
        private val FAMILY_ASKED = Regex("\\b(?:sister|brother|sibling|mum|mom|mother|dad|father|parent|aunt|uncle|cousin|wife|husband|" +
            "partner|son|daughter|niece|nephew|gran|grandma|grandad|grandmother|grandfather)s?\\b")
        private val FAMILY_FACT = Regex("SIBLING|RELATIVE|PARENT|CHILD|SPOUSE|MARRIED|PARTNER|FAMILY|COUSIN")

        /** [linkedPeople] for these [links]: the people linked to someone [question] names, who it doesn't name itself. */
        internal fun linked(question: String, links: List<Link>): List<String> {
            val q = question.lowercase().replace('’', '\'')
            // A stored name can carry a small model's opening verb ("Rang Daniel"): the tidied name is the person's.
            fun clean(n: String) = app.nodel.core.privacy.NameSpotter.tidy(WhoIs.display(n, "PERSON"), "person") ?: n
            fun said(n: String) = n.length >= 3 && Regex("(?<!\\p{L})${Regex.escape(n.lowercase())}(?!\\p{L})").containsMatchIn(q)
            // Aliases count only when they are names ("Pri", "Dr Okafor"), not words a small model attached ("sister").
            fun named(n: String, aliases: List<String>) = (listOf(n, clean(n)) +
                aliases.filter { it.firstOrNull()?.isUpperCase() == true }.mapNotNull { a -> app.nodel.core.privacy.NameSpotter.tidy(a, "name") }).any(::said)
            val found = links.flatMap { l ->
                listOfNotNull(
                    (clean(l.b) to l.type).takeIf { named(l.a, l.aAliases) && !named(l.b, l.bAliases) },
                    (clean(l.a) to l.type).takeIf { named(l.b, l.bAliases) && !named(l.a, l.aAliases) },
                )
            }
            val family = found.filter { FAMILY_FACT.containsMatchIn(it.second) }
            val picked = if (FAMILY_ASKED.containsMatchIn(q) && family.isNotEmpty()) family else found
            return picked.groupingBy { it.first }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
                .distinctBy { it.lowercase() }.take(3)
        }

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
