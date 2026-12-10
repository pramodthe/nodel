package app.nodel.memory

import android.util.Log
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * On-phone checks of the memory file, for debug builds only (started from MainActivity's debug extras). Everything
 * is written to logcat under the tag "NodelMemory"; nothing is shown in the app.
 */
object MemoryDebug {
    const val TAG = "NodelMemory"
    /** The conversation the debug messages go to, apart from anything the app itself stores. */
    const val SESSION = "debug-smoke"

    /** Saves [text] (e.g. "My sister Anna lives in Hove.") as a user message, extracts from it, and logs what was learned. */
    suspend fun add(memory: NodelMemory, model: NodelChatModel, text: String) = report("add") {
        val t0 = System.currentTimeMillis()
        val r = memory.use { it.add(text, NodelMemory.USER, SESSION) }
        val u = r.update
        Log.i(TAG, "add: ${System.currentTimeMillis() - t0} ms, model=${model.lastModel.ifEmpty { "-" }}, message ${r.messages.firstOrNull()?.id}")
        Log.i(TAG, "  entities: ${u.entities.joinToString { "${it.name}/${it.type}" }}")
        Log.i(TAG, "  facts: ${u.relations.joinToString { "$it [\"${it.evidence}\"]" }}")
        Log.i(TAG, "  ended: ${u.endedFacts.joinToString { it.toString() }}")
        Log.i(TAG, "  preferences: ${u.preferenceChanges.joinToString { it.toString() }}")
        Log.i(TAG, "  not stored: dropped=${u.dropped} unsupported=${u.unsupported} errors=${u.errors} failure=${model.lastFailure}")
    }

    /**
     * Logs memory's sources (id, kind, parts and how many wait to be learned; never their text), the debug
     * conversation, every fact (current and ended) and preference, and the context block for [question] if given.
     */
    suspend fun dump(memory: NodelMemory, sources: app.nodel.memory.sources.SourceSync, question: String?) = report("dump") {
        sources.sources().forEach { Log.i(TAG, "  source: ${it.id} ${it.kind} parts=${it.parts} pending=${it.pending}") }
        memory.use { m ->
            val messages = m.conversation(NodelMemory.USER, SESSION)
            Log.i(TAG, "dump: ${messages.size} message(s) in $SESSION")
            messages.forEach { Log.i(TAG, "  [${it.position}] ${it.role}: ${it.content}") }
            m.facts(NodelMemory.USER, includeEnded = true).forEach {
                Log.i(TAG, "  fact: $it${it.ended?.let { e -> " ($e; now: ${it.replacedBy})" } ?: ""}")
            }
            m.preferences(NodelMemory.USER, includeHistory = true).forEach { Log.i(TAG, "  preference: $it") }
            if (!question.isNullOrBlank()) Log.i(TAG, "context for \"$question\":\n" + m.getContext(question, NodelMemory.USER, sessionId = "debug-other"))
        }
    }

    /**
     * Deletes the chat messages saved to memory at or after [since], with the reasoning traces they started, and
     * Nodel's bookkeeping rows for them. For cleaning up after a test on the phone without touching older chat.
     *
     * @param since Epoch milliseconds, e.g. the time the test began.
     */
    suspend fun dropChatSince(memory: NodelMemory, index: MemoryIndexDao, since: Long) = report("drop") {
        val ids = memory.use { m ->
            // Every chat session (the chat starts a new one each time it is cleared).
            val chats = m.client.shortTerm.listConversations(NodelMemory.USER).map { it.sessionId }.filter { it == NodelMemory.CHAT || it.startsWith(NodelMemory.CHAT + "-") }
            val ids = chats.flatMap { m.client.shortTerm.getConversation(NodelMemory.USER, it) }
                .filter { (it.createdAt?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE) >= since }.map { it.id }
            if (ids.isNotEmpty()) {
                // A trace's tool calls and steps first, then the trace (the Tool nodes are shared and stay).
                for (q in listOf(TRACE_CALLS, TRACE_STEPS, TRACES)) m.client.db.run(q, "ids" to ids)
                // What only these messages taught goes too: dropping a test's chat undoes the test (deleting a chat in the
                // app keeps what it taught, by relate-memory's choice).
                m.client.db.run(TAUGHT_ONLY_BY, "ids" to ids)
                ids.forEach { m.client.shortTerm.deleteMessage(NodelMemory.USER, it) }
            }
            ids
        }
        ids.forEach { index.delete(it) }
        Log.i(TAG, "drop: removed ${ids.size} chat message(s) from memory, and their traces")
    }

    private const val TRACE_START = "MATCH (t:ReasoningTrace)-[:INITIATED_BY]->(q:Message) WHERE q.id IN ${'$'}ids "
    private const val TRACE_CALLS = TRACE_START + "MATCH (t)-[:HAS_STEP]->(:ReasoningStep)-[:USES_TOOL]->(c:ToolCall) DETACH DELETE c"
    private const val TRACE_STEPS = TRACE_START + "MATCH (t)-[:HAS_STEP]->(s:ReasoningStep) DETACH DELETE s"
    private const val TRACES = TRACE_START + "DETACH DELETE t"
    private const val TAUGHT_ONLY_BY = "UNWIND ${'$'}ids AS id MATCH (:Message {id: id})-[:STATES]->(f:Fact) WITH DISTINCT f " +
        "WHERE NOT EXISTS { MATCH (m:Message)-[:STATES]->(f) WHERE NOT m.id IN ${'$'}ids } DETACH DELETE f"

    /** Deletes everything in the memory file and Nodel's bookkeeping for it. Only for cleaning up after a check. */
    suspend fun forget(empty: suspend () -> Unit) = report("forget") {
        empty()
        Log.i(TAG, "forget: memory emptied")
    }

    /**
     * Runs the memory library's extraction gold set through Nodel's on-device adapter and saves what memory holds at the end.
     *
     * Each conversation is learned message by message into its own throwaway in-memory graph (the real memory file is
     * not touched), with the phone's model as the extractor. Keep the app in the foreground (ColorOS pauses background work).
     *
     * @param gold The gold file, a JSON list of `{"name": "...", "messages": ["...", ...]}`.
     * @param out Where the results go, as `{"<setup>": [{gold, facts, ended, preferences, entities, seconds, errors}]}`,
     *     the format the library's `evals/extractors.py` scores.
     * @param setup The name of this run in the results, e.g. "nodel-phone".
     * @param model Makes a fresh adapter for each conversation, with enough patience to wait out a busy model,
     *     e.g. `{ NodelChatModel(AiMemoryModels(ai), patience = 6) }`.
     */
    suspend fun gold(gold: java.io.File, out: java.io.File, setup: String, model: () -> NodelChatModel) = report("gold") {
        val json = kotlinx.serialization.json.Json
        val rows = json.parseToJsonElement(gold.readText()).jsonArray.map { c ->
            val name = c.jsonObject["name"]!!.jsonPrimitive.content
            val messages = c.jsonObject["messages"]!!.jsonArray.map { it.jsonPrimitive.content }
            val seconds = mutableListOf<Double>(); val errors = mutableListOf<String>()
            val row = io.github.pramodthe.relatememory.Memory.open(":memory:", llm = model(), embedder = HashEmbedder()).use { memory ->
                for (text in messages) {
                    val start = System.nanoTime()
                    val added = memory.add(text, userId = "u", sessionId = "s")
                    seconds += (System.nanoTime() - start) / 1e9
                    errors += added.update.errors + added.update.unsupported.map { "not quoted: $it" } + added.update.dropped.map { "dropped: $it" }
                }
                val facts = memory.facts("u", includeEnded = true)
                val entities = memory.client.db.run("MATCH (e:Entity {user_id: 'u'}) WHERE NOT (e)-[:MERGED_INTO]->() RETURN e.name AS n").map { it["n"].toString() }
                fun triples(list: List<io.github.pramodthe.relatememory.memory.Relation>) =
                    JsonArray(list.map { JsonArray(listOf(JsonPrimitive(it.source), JsonPrimitive(it.type), JsonPrimitive(it.target))) })
                buildJsonObject {
                    put("gold", name)
                    put("facts", triples(facts.filter { it.ended == null })); put("ended", triples(facts.filter { it.ended != null }))
                    put("preferences", JsonArray(memory.preferences("u").map { JsonPrimitive(it.preference) }))
                    put("entities", JsonArray(entities.map { JsonPrimitive(it) }))
                    put("seconds", JsonArray(seconds.map { JsonPrimitive(it) })); put("errors", JsonArray(errors.map { JsonPrimitive(it) }))
                }
            }
            Log.i(TAG, "gold $name: ${row["facts"]} ended=${row["ended"]} prefs=${row["preferences"]} (${"%.1f".format(seconds.average())} s/msg) errors=$errors")
            row
        }
        out.writeText(buildJsonObject { put(setup, JsonArray(rows)) }.toString())
        Log.i(TAG, "gold DONE: ${out.path}")
    }

    /** Words hashed into 64 numbers: enough for the gold run, which is about extraction, not search. */
    private class HashEmbedder : io.github.pramodthe.relatememory.providers.Embedder {
        override val name = "test:hash-64"
        override suspend fun dimensions() = 64
        override suspend fun embedMany(texts: List<String>) = texts.map { text ->
            val v = DoubleArray(64)
            Regex("[a-z0-9]+").findAll(text.lowercase()).forEach {
                v[(java.util.zip.CRC32().apply { update(it.value.toByteArray()) }.value % 64).toInt()] += 1.0
            }
            val n = kotlin.math.sqrt(v.sumOf { it * it })
            if (n > 0) v.map { it / n } else List(64) { 0.125 }
        }
    }

    private suspend fun report(what: String, block: suspend () -> Unit) {
        try { block() } catch (e: Exception) { Log.e(TAG, "$what failed: ${e.javaClass.simpleName}: ${e.message}", e) }
    }
}
