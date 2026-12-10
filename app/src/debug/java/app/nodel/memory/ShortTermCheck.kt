package app.nodel.memory

import android.util.Log
import app.nodel.AppGraph
import io.github.pramodthe.relatememory.Memory

/**
 * Debug builds only: checks short-term memory (conversations, messages, their order and their searchable pieces)
 * against relate-memory's design, in a scratch memory file, so the user's memory is never touched.
 *
 * Creates three sessions with the library's own `addMessage`, then logs every node and link they made, what the
 * library's reads return, and what search finds. Tag "NodelSTM". Started with
 * `adb shell am start -n app.nodel/.MainActivity --ez stm_check true`.
 */
object ShortTermCheck {
    private const val TAG = "NodelSTM"
    private const val USER = "stm-user"

    private val SESSIONS = linkedMapOf(
        "s-alpha" to listOf(
            "user" to "Hi, I'm Pramod. I work at a construction company.",
            "assistant" to "Nice to meet you, Pramod.",
            "user" to "My dream is to work at Google as an AI researcher.",
            "assistant" to "That's a great goal.",
        ),
        "s-beta" to listOf(
            "user" to "The spare key is under the blue pot by the back door.",
            "assistant" to "Got it.",
        ),
        "s-gamma" to listOf(
            "user" to "Yesterday I went to the Sydney AI Builders meetup at 3 Little Queen St. We talked about DeepSeek. " +
                "Then I had dinner with Priya near the station. She recommended a ramen place called Ippudo.",
        ),
    )

    /** Builds the scratch memory, then logs what it holds. */
    suspend fun run(graph: AppGraph) {
        val dir = graph.context.cacheDir
        dir.listFiles { f -> f.name.startsWith("stm-check") }?.forEach { it.deleteRecursively() }
        val file = java.io.File(dir, "stm-check.rl")
        log("scratch file: ${file.path}")
        val m = Memory.open(file.path, llm = graph.memoryModel, embedder = MemoryEmbedder(graph.embedder))
        try {
            val st = m.client.shortTerm
            for ((session, messages) in SESSIONS) for ((role, text) in messages) {
                val t0 = System.nanoTime()
                val msg = st.addMessage(USER, session, role, text)
                log("add $session $role → id=${msg.id} position=${msg.position} at=${msg.createdAt} (%.1f s)".format((System.nanoTime() - t0) / 1e9))
            }
            nodes(m)
            reads(m)
            similarity(m, MemoryEmbedder(graph.embedder), graph.embedder)
            log("memory's minimum score for search: 0.6 (MemoryConfig default; Nodel passes no config)")
            search(m)
        } catch (e: Exception) {
            Log.w(TAG, "check failed", e)
        } finally {
            runCatching { m.close() }
        }
        log("done")
    }

    /**
     * Logs what the user's real memory holds, read only: node and link counts, every conversation with its messages in
     * order (embedding and pieces), then the long-term side: entities, facts with the words that stated them,
     * mentions and preferences. Started with `--ez memory_inspect true`.
     */
    suspend fun inspect(graph: AppGraph) = graph.memory.use { m ->
        log("== memory inspect ==")
        q(m, "labels", "MATCH (n) RETURN labels(n) AS label, count(n) AS n")
        q(m, "relationships", "MATCH ()-[r]->() RETURN type(r) AS type, count(r) AS n")
        q(m, "conversations", "MATCH (u:User)-[:HAS_CONVERSATION]->(c:Conversation) OPTIONAL MATCH (c)-[:HAS_MESSAGE]->(x:Message) " +
            "RETURN u.id AS user, c.session_id AS session, c.next_position AS next, count(x) AS messages")
        q(m, "first messages", "MATCH (c:Conversation)-[:FIRST_MESSAGE]->(x:Message) RETURN c.session_id AS session, x.position AS position")
        q(m, "messages", "MATCH (c:Conversation)-[:HAS_MESSAGE]->(x:Message) OPTIONAL MATCH (x)-[:HAS_CHUNK]->(k:Chunk) " +
            "RETURN c.session_id AS session, x.position AS pos, x.role AS role, x.content AS content, x.embedding IS NULL AS noEmbedding, " +
            "count(k) AS pieces ORDER BY session, pos")
        q(m, "message order", "MATCH (c:Conversation)-[:HAS_MESSAGE]->(a:Message)-[:NEXT_MESSAGE]->(b:Message) " +
            "RETURN c.session_id AS session, a.position AS from, b.position AS to ORDER BY session, from")
        q(m, "entities", "MATCH (e:Entity) RETURN e.name AS name, e.type AS type, e.aliases AS aliases")
        q(m, "facts", "MATCH (s:Entity)-[:SUBJECT_OF]->(f:Fact) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity) " +
            "RETURN s.name AS subject, f.type AS type, o.name AS object, f.value AS value, f.valid_until AS until")
        q(m, "stated by", "MATCH (x:Message)-[st:STATES]->(f:Fact) RETURN x.content AS message, f.type AS fact, st.evidence AS evidence")
        q(m, "mentions", "MATCH (x:Message)-[:MENTIONS]->(e:Entity) RETURN x.content AS message, e.name AS entity")
        q(m, "preferences", "MATCH (u:User)-[:HAS_PREFERENCE]->(p:Preference) RETURN p.category AS category, p.preference AS preference")
        log("== end ==")
    }

    /**
     * Logs long-term memory, read only: entities, facts (current or ended, how, and what replaced them), the message
     * that stated each fact with its evidence, which messages mention which entities, and preferences. Started with
     * `--ez memory_longterm true`.
     */
    suspend fun longTerm(graph: AppGraph) = graph.memory.use { m ->
        log("== long-term memory ==")
        q(m, "entities", "MATCH (e:Entity) RETURN e.name AS name, e.type AS type, e.aliases AS aliases ORDER BY name")
        q(m, "facts", "MATCH (s:Entity)-[:SUBJECT_OF]->(f:Fact) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity) " +
            "OPTIONAL MATCH (f)-[:SUPERSEDED_BY]->(n:Fact)-[:OBJECT]->(no:Entity) " +
            "RETURN s.name AS subject, f.type AS type, o.name AS object, f.value AS value, " +
            "CASE WHEN f.valid_until IS NULL THEN 'current' ELSE f.ended END AS state, no.name AS replacedBy ORDER BY subject, type")
        q(m, "stated by", "MATCH (x:Message)-[st:STATES]->(f:Fact)<-[:SUBJECT_OF]-(s:Entity) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity) " +
            "RETURN x.role AS role, x.content AS message, s.name + ' ' + f.type + ' ' + coalesce(o.name, f.value, '') AS fact, st.evidence AS evidence")
        q(m, "mentions", "MATCH (x:Message)-[:MENTIONS]->(e:Entity) RETURN x.role AS role, x.content AS message, collect(e.name) AS entities")
        q(m, "preferences", "MATCH (u:User)-[:HAS_PREFERENCE]->(p:Preference) OPTIONAL MATCH (p)-[:SUPERSEDED_BY]->(n:Preference) " +
            "RETURN p.category AS category, p.preference AS preference, CASE WHEN p.valid_until IS NULL THEN 'current' ELSE 'ended' END AS state, " +
            "n.preference AS replacedBy")
        q(m, "merged", "MATCH (a:Entity)-[:MERGED_INTO]->(b:Entity) RETURN a.name AS from, b.name AS into, b.aliases AS aliases")
        q(m, "maybe the same", "MATCH (a:Entity)-[s:SAME_AS]->(b:Entity) RETURN a.name AS a, b.name AS b, s.status AS status")
        log("== end ==")
    }

    /**
     * Logs the rows of one read-only Cypher query on the real memory. Started with `--es memory_query "MATCH …"`;
     * a query that would change memory is refused.
     */
    suspend fun query(graph: AppGraph, cypher: String) = graph.memory.use { m ->
        log("== query ==")
        val write = app.nodel.memory.MemoryQuery.writeClause(cypher)
        if (write != null) log("refused: $write would change memory") else q(m, "rows", cypher)
        log("== end ==")
    }

    /**
     * Removes one test turn from the real memory: the chat messages whose user message is exactly [question], the
     * assistant reply after each, the facts stated only by them, and the preferences whose text is in [preferences]
     * (preferences keep no link to their message). Started with `--es memory_drop_turn "<question>"`
     * `--es memory_drop_prefs "<preference text>|<…>"`. Debug only, for cleaning up after a check.
     */
    suspend fun dropTurn(graph: AppGraph, question: String, preferences: List<String>) = graph.memory.use { m ->
        log("== drop turn \"$question\" ==")
        val st = m.client.shortTerm
        val ids = st.listConversations(app.nodel.memory.NodelMemory.USER).map { it.sessionId }.flatMap { s ->
            val msgs = st.getConversation(app.nodel.memory.NodelMemory.USER, s)
            msgs.withIndex().filter { (_, x) -> x.role == "user" && x.content.trim() == question.trim() }
                .flatMap { (i, x) -> listOfNotNull(x, msgs.getOrNull(i + 1)?.takeIf { it.role == "assistant" }) }
        }.map { it.id }
        if (ids.isEmpty()) log("no such turn (already removed)")
        val facts = m.client.db.run("MATCH (x:Message)-[:STATES]->(f:Fact) WHERE x.id IN \$ids AND NOT EXISTS { " +
            "MATCH (o:Message)-[:STATES]->(f) WHERE NOT o.id IN \$ids } RETURN DISTINCT f.id AS id, f.type AS type", "ids" to ids)
        log("facts stated only by it: " + facts.joinToString { "${it["type"]}" })
        m.client.db.run("MATCH (f:Fact) WHERE f.id IN \$fids DETACH DELETE f", "fids" to facts.map { it["id"] })
        for (p in preferences.filter { it.isNotBlank() }) {
            val n = m.client.db.run("MATCH (p:Preference) WHERE p.preference = \$p DETACH DELETE p RETURN count(*) AS n", "p" to p)
            log("preference \"$p\": removed ${n.firstOrNull()?.get("n") ?: 0}")
        }
        for (q in listOf(TRACE_CALLS, TRACE_STEPS, TRACES)) m.client.db.run(q, "ids" to ids)
        ids.forEach { st.deleteMessage(app.nodel.memory.NodelMemory.USER, it) }
        log("removed ${ids.size} message(s)")
        // Entities left with no fact and no mention once the messages are gone (e.g. "ibuprofen") go too.
        // A "maybe the same" link alone doesn't keep a junk entity: it pointed at the real one.
        val orphans = m.client.db.run("MATCH (e:Entity) WHERE NOT EXISTS { MATCH (e)-[r]-() WHERE type(r) <> 'SAME_AS' } " +
            "DETACH DELETE e RETURN count(*) AS n")
        log("entities left unconnected, removed: ${orphans.firstOrNull()?.get("n") ?: 0}")
        log("== end ==")
    }

    /**
     * Find, and with [apply] remove, what memory learned from questions asked in the chat.
     *
     * Until 7 December 2026 every chat turn was learned from, questions too, and a question's assumptions became facts:
     * "How much was my Netflix subscription?" left "user MEMBER_OF Netflix", "What did my Lighthouse Home Store receipt
     * come to?" left "user EMPLOYED_BY Lighthouse Home Store". This removes facts that no note or document supports and
     * that only questions stated (a question being a message that doesn't tell Nodel anything, `RouterRules.tells`),
     * preferences learned from a question, then entities left with nothing but chat mentions (a "maybe the same" link
     * aside). The messages stay. Started with `--ez memory_drop_question_facts true` (lists only), plus `--ez apply true`
     * to remove. Debug only; back up the memory file first.
     *
     * @param apply False lists what would go; true removes it.
     */
    /**
     * Lists the facts no message states any more, or removes them with [apply]. Deleting chat messages keeps what they
     * taught (relate-memory's choice), so a test that deletes its chat leaves such facts, dated by its test notes (Maya's
     * "Daniel booked a gig" from 13 December, after the note that said it was removed).
     */
    suspend fun dropUnstated(graph: AppGraph, apply: Boolean) = graph.memory.use { m ->
        val db = m.client.db
        val facts = db.run("""
            MATCH (s:Entity)-[:SUBJECT_OF]->(f:Fact {user_id: ${'$'}user}) WHERE NOT ()-[:STATES]->(f)
            OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity)
            RETURN f.id AS id, s.name AS s, f.type AS type, coalesce(o.name, f.value_text) AS o, toString(f.valid_from) AS from
        """.trimIndent(), "user" to app.nodel.memory.NodelMemory.USER)
        facts.forEach { log("unstated: ${it["s"]} ${it["type"]} ${it["o"]} from ${it["from"]}") }
        if (apply && facts.isNotEmpty()) db.run("UNWIND ${'$'}ids AS id MATCH (f:Fact {id: id}) DETACH DELETE f", "ids" to facts.map { it["id"] })
        log("${facts.size} fact(s) no message states${if (apply) ", removed" else " (listing only)"}")
    }

    suspend fun dropQuestionFacts(graph: AppGraph, apply: Boolean) = graph.memory.use { m ->
        val db = m.client.db
        val user = app.nodel.memory.NodelMemory.USER
        log("== facts learned from questions (${if (apply) "removing" else "listing only"}) ==")
        val facts = db.run("""
            MATCH (m:Message)-[:STATES]->(f:Fact {user_id: ${'$'}user})
            WHERE NOT EXISTS { MATCH (:Conversation:Source)-[:HAS_MESSAGE]->(:Message)-[:STATES]->(f) }
            OPTIONAL MATCH (s:Entity)-[:SUBJECT_OF]->(f) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity)
            RETURN f.id AS id, s.name AS s, f.type AS type, o.name AS o,
                   collect(DISTINCT CASE WHEN m.role = 'user' THEN m.content END) AS said
        """.trimIndent(), "user" to user)
        // Only facts that some question stated and no statement did.
        val asked = facts.filter { r ->
            val said = (r["said"] as? List<*>).orEmpty().filterIsInstance<String>()
            said.isNotEmpty() && said.none { app.nodel.agent.RouterRules.tells(it) }
        }
        asked.forEach { log("fact: ${it["s"]} ${it["type"]} ${it["o"]}  ← “${((it["said"] as List<*>).first() as String).take(70)}”") }
        log("${asked.size} of ${facts.size} chat-only fact(s) came from questions only")
        val prefs = db.run("""
            MATCH (:User {id: ${'$'}user})-[:HAS_PREFERENCE]->(p:Preference) WHERE p.source_message_id IS NOT NULL
            MATCH (c:Conversation)-[:HAS_MESSAGE]->(m:Message {id: p.source_message_id}) WHERE NOT c:Source
            RETURN p.id AS id, p.preference AS preference, m.content AS said
        """.trimIndent(), "user" to user).filter { !app.nodel.agent.RouterRules.tells(it["said"] as? String ?: "") }
        prefs.forEach { log("preference: ${it["preference"]}  ← “${(it["said"] as? String)?.take(70)}”") }
        if (apply) {
            // relate-memory's own statements for forgetting a source's facts and preferences (SourcesCypher).
            db.run("UNWIND \$ids AS id MATCH (f:Fact {id: id, user_id: \$user}) DETACH DELETE f", "ids" to asked.map { it["id"] }, "user" to user)
            db.run("UNWIND \$ids AS id MATCH (:User {id: \$user})-[:HAS_PREFERENCE]->(p:Preference {id: id}) " +
                "OPTIONAL MATCH (older:Preference)-[:SUPERSEDED_BY]->(p) SET older.valid_until = null WITH DISTINCT p DETACH DELETE p",
                "ids" to prefs.map { it["id"] }, "user" to user)
        }
        // Entities whose every link is a chat message's mention: nothing is known about them, and their names would
        // otherwise count as names memory knows (the router reads those).
        val loose = db.run("""
            MATCH (e:Entity {user_id: ${'$'}user}) WHERE e.name <> 'user'
              AND NOT EXISTS { MATCH (e)-[r]-(x) WHERE type(r) <> 'SAME_AS' AND NOT (type(r) = 'MENTIONS' AND x:Message) }
              AND NOT EXISTS { MATCH (:Conversation:Source)-[:HAS_MESSAGE]->(:Message)-[:MENTIONS]->(e) }
            RETURN e.id AS id, e.name AS name
        """.trimIndent(), "user" to user)
        log("entities with nothing but chat mentions${if (apply) "" else " (now; more once those facts go)"}: ${loose.joinToString { "${it["name"]}" }}")
        if (apply) db.run("UNWIND \$ids AS id MATCH (e:Entity {id: id, user_id: \$user}) DETACH DELETE e", "ids" to loose.map { it["id"] }, "user" to user)
        log(if (apply) "removed ${asked.size} fact(s), ${prefs.size} preference(s), ${loose.size} entit(ies)" else "nothing removed")
        log("== end ==")
    }

    private const val TRACE_START = "MATCH (t:ReasoningTrace)-[:INITIATED_BY]->(q:Message) WHERE q.id IN \$ids "
    private const val TRACE_CALLS = TRACE_START + "MATCH (t)-[:HAS_STEP]->(:ReasoningStep)-[:USES_TOOL]->(c:ToolCall) DETACH DELETE c"
    private const val TRACE_STEPS = TRACE_START + "MATCH (t)-[:HAS_STEP]->(s:ReasoningStep) DETACH DELETE s"
    private const val TRACES = TRACE_START + "DETACH DELETE t"

    /**
     * Logs the embedding part of the current chat session, read only: the embedder, each message's own vector size and
     * chunk count, every chunk with its vector size, and the vector indexes. Started with `--ez memory_embeddings true`.
     */
    suspend fun embeddings(graph: AppGraph) = graph.memory.use { m ->
        val session = MemoryPrefs.chatSession(graph.context).replace("'", "")
        log("== embeddings of $session ==")
        q(m, "embedder", "MATCH (i:MemoryInfo {key: 'embedder'}) RETURN i.name AS name, i.dimensions AS dimensions")
        q(m, "messages", "MATCH (c:Conversation {session_id: '$session'})-[:HAS_MESSAGE]->(x:Message) OPTIONAL MATCH (x)-[:HAS_CHUNK]->(k:Chunk) " +
            "RETURN x.position AS pos, x.role AS role, size(x.embedding) AS vector, count(k) AS chunks ORDER BY pos")
        q(m, "chunks", "MATCH (c:Conversation {session_id: '$session'})-[:HAS_MESSAGE]->(x:Message)-[:HAS_CHUNK]->(k:Chunk) " +
            "RETURN x.position AS pos, k.position AS chunk, size(k.embedding) AS vector, k.text AS text ORDER BY pos, chunk")
        q(m, "indexes", "SHOW INDEXES")
        log("== end ==")
    }

    /**
     * Logs what memory puts in the chat agent's prompt now for [question], exactly, in the current chat session.
     * Started with `--ez memory_recent true --es memory_q "What did I say about Kyoto?"`.
     */
    suspend fun recent(graph: AppGraph, question: String) = graph.memory.use { m ->
        val session = MemoryPrefs.chatSession(graph.context)
        log("== memory in the prompt for \"$question\" in $session ==")
        m.getContext(question, app.nodel.memory.NodelMemory.USER, sessionId = session).lines().forEach { log(it) }
        log("== end ==")
    }

    // Every label and relationship type with counts, then each kind of node and link, generically.
    private fun nodes(m: Memory) {
        q(m, "labels", "MATCH (n) RETURN labels(n) AS label, count(n) AS n")
        q(m, "relationships", "MATCH ()-[r]->() RETURN type(r) AS type, count(r) AS n")
        q(m, "users", "MATCH (u:User) RETURN u AS user")
        q(m, "user → conversation", "MATCH (u:User)-[r]->(c:Conversation) RETURN type(r) AS rel, c AS conversation")
        q(m, "conversation → message", "MATCH (c:Conversation)-[r]->(x:Message) RETURN type(r) AS rel, x AS message")
        q(m, "message → message", "MATCH (a:Message)-[r]->(b:Message) RETURN type(r) AS rel, a.content AS from, b.content AS to")
        q(m, "message → chunk", "MATCH (x:Message)-[r]->(k:Chunk) RETURN type(r) AS rel, x.content AS message, k AS chunk")
        q(m, "other links from messages", "MATCH (x:Message)-[r]->(o) WHERE NOT o:Message AND NOT o:Chunk RETURN type(r) AS rel, labels(o) AS to, count(*) AS n")
    }

    // What the library's own reads return.
    private fun reads(m: Memory) {
        val st = m.client.shortTerm
        log("listConversations: " + st.listConversations(USER).joinToString(" | "))
        for (s in SESSIONS.keys) {
            log("getConversation($s): " + st.getConversation(USER, s).joinToString(" | ") { "${it.position}:${it.role}:${it.content.take(40)}" })
            log("getLast($s, 2): " + st.getLast(USER, s, 2).joinToString(" | ") { "${it.position}:${it.role}" })
        }
    }

    // The embedder alone: each query's raw cosine similarity to every message, highest first. Search drops a message
    // only when its similarity is below memory's minimum score, so this shows whether the embedder can tell apart.
    private suspend fun similarity(m: Memory, embedder: MemoryEmbedder, raw: app.nodel.core.ai.Embedder) {
        val rows = m.client.db.run("MATCH (x:Message) RETURN x.content AS content, x.embedding AS embedding")
        val messages = rows.mapNotNull { r -> (r["embedding"] as? List<*>)?.map { (it as Number).toDouble() }?.let { r["content"].toString() to it } }
        fun cos(a: List<Double>, b: List<Double>): Double {
            var d = 0.0; var na = 0.0; var nb = 0.0
            for (i in a.indices) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return d / (Math.sqrt(na) * Math.sqrt(nb))
        }
        for (query in QUERIES) {
            val asDocument = embedder.embedMany(listOf(query)).first()
            val asQuery = raw.embedQuery(query).map { it.toDouble() }
            for ((how, q) in listOf("document prompt" to asDocument, "query prompt" to asQuery))
                log("cosine ($how) \"$query\": " + messages.map { (c, e) -> c to cos(q, e) }.sortedByDescending { it.second }
                    .joinToString(" | ") { (c, v) -> "%.2f %s".format(v, c.take(24)) })
        }
    }

    private val QUERIES = listOf("where is 3 little street", "where is the spare key", "what is my dream job", "which ramen place was recommended")

    // Search by meaning across sessions, as the memory agent does.
    private suspend fun search(m: Memory) {
        for (query in QUERIES) {
            val r = runCatching { m.search(query, USER, limit = 3) }.onFailure { log("search \"$query\" failed: $it") }.getOrNull() ?: continue
            log("search \"$query\": " + r.messages.joinToString(" | ") { "${it.sessionId} (score %.2f): ${it.message.content.take(50)}".format(it.score) })
        }
    }

    private fun q(m: Memory, what: String, cypher: String) {
        val rows = runCatching { m.client.db.run(cypher) }.onFailure { log("$what: query failed: ${it.message?.take(160)}") }.getOrNull() ?: return
        log("$what: ${rows.size} row(s)")
        rows.take(40).forEach { row -> log("  " + row.entries.joinToString(", ") { (k, v) -> "$k=${show(v)}" }) }
    }

    // A value as it reads in the log: an embedding is its length, long text is cut.
    private fun show(v: Any?): String = when (v) {
        null -> "null"
        is Map<*, *> -> v.entries.joinToString(", ", "{", "}") { (k, x) -> "$k=${show(x)}" }
        is List<*> -> if (v.size > 8 && v.all { it is Number }) "[${v.size} numbers]" else v.joinToString(", ", "[", "]") { show(it) }
        is FloatArray -> "[${v.size} floats]"
        is DoubleArray -> "[${v.size} doubles]"
        is String -> if (v.length > 70) "\"${v.take(67)}…\"" else "\"$v\""
        else -> v.toString().let { if (it.length > 120) it.take(117) + "…" else it }
    }

    private fun log(s: String) = Log.i(TAG, s)
}
