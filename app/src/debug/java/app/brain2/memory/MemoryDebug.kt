package app.brain2.memory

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
 * is written to logcat under the tag "Brain2Memory"; nothing is shown in the app.
 */
object MemoryDebug {
    const val TAG = "Brain2Memory"
    /** The conversation the debug messages go to, apart from anything the app itself stores. */
    const val SESSION = "debug-smoke"

    /** Saves [text] (e.g. "My sister Anna lives in Hove.") as a user message, extracts from it, and logs what was learned. */
    suspend fun add(memory: Brain2Memory, model: Brain2ChatModel, text: String) = report("add") {
        val t0 = System.currentTimeMillis()
        val r = memory.use { it.add(text, Brain2Memory.USER, SESSION) }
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
    suspend fun dump(memory: Brain2Memory, index: MemoryIndexDao, sources: app.brain2.memory.sources.SourceSync, question: String?,
                     scope: suspend () -> List<app.brain2.core.privacy.ScopeEntity> = { emptyList() }) = report("dump") {
        sources.sources().forEach {
            Log.i(TAG, "  source: ${it.id} ${it.kind} parts=${it.parts} pending=${it.pending}${if (it.metadata[app.brain2.memory.sources.SourceSync.ON_PHONE] == "true") " on-phone-only" else ""}")
        }
        Log.i(TAG, "  names remembered: ${index.names().size}")
        memory.use { m ->
            val messages = m.conversation(Brain2Memory.USER, SESSION)
            Log.i(TAG, "dump: ${messages.size} message(s) in $SESSION")
            messages.forEach { Log.i(TAG, "  [${it.position}] ${it.role}: ${it.content}") }
            m.facts(Brain2Memory.USER, includeEnded = true).forEach {
                Log.i(TAG, "  fact: $it${it.ended?.let { e -> " ($e; now: ${it.replacedBy})" } ?: ""}")
            }
            m.preferences(Brain2Memory.USER, includeHistory = true).forEach { Log.i(TAG, "  preference: $it") }
            Log.i(TAG, "hidden in cloud requests: " + scope().joinToString(", ") { "${it.canonical} (${it.type})" })
            if (!question.isNullOrBlank()) Log.i(TAG, "context for \"$question\":\n" + m.getContext(question, Brain2Memory.USER, sessionId = "debug-other"))
        }
    }

    /**
     * Deletes the chat messages saved to memory at or after [since], with the reasoning traces they started, and
     * Brain2's bookkeeping rows for them. For cleaning up after a test on the phone without touching older chat.
     *
     * @param since Epoch milliseconds, e.g. the time the test began.
     */
    suspend fun dropChatSince(memory: Brain2Memory, index: MemoryIndexDao, since: Long) = report("drop") {
        val ids = memory.use { m ->
            // Every chat session (the chat starts a new one each time it is cleared).
            val chats = m.client.shortTerm.listConversations(Brain2Memory.USER).map { it.sessionId }.filter { it == Brain2Memory.CHAT || it.startsWith(Brain2Memory.CHAT + "-") }
            val ids = chats.flatMap { m.client.shortTerm.getConversation(Brain2Memory.USER, it) }
                .filter { (it.createdAt?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE) >= since }.map { it.id }
            if (ids.isNotEmpty()) {
                // A trace's tool calls and steps first, then the trace (the Tool nodes are shared and stay).
                for (q in listOf(TRACE_CALLS, TRACE_STEPS, TRACES)) m.client.db.run(q, "ids" to ids)
                ids.forEach { m.client.shortTerm.deleteMessage(Brain2Memory.USER, it) }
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

    /** Deletes everything in the memory file and Brain2's bookkeeping for it. Only for cleaning up after a check. */
    suspend fun forget(empty: suspend () -> Unit) = report("forget") {
        empty()
        Log.i(TAG, "forget: memory emptied")
    }

    /**
     * Runs the memory library's extraction gold set through Brain2's on-device adapter and saves what memory holds at the end.
     *
     * Each conversation is learned message by message into its own throwaway in-memory graph (the real memory file is
     * not touched), with Gemini Nano as the extractor. Keep the app in the foreground: Nano refuses background calls.
     *
     * @param gold The gold file, a JSON list of `{"name": "...", "messages": ["...", ...]}`.
     * @param out Where the results go, as `{"<setup>": [{gold, facts, ended, preferences, entities, seconds, errors}]}`,
     *     the format the library's `evals/extractors.py` scores.
     * @param setup The name of this run in the results, e.g. "brain2-nano" or "brain2-cloud".
     * @param model Makes a fresh adapter for each conversation, with enough patience to wait out Nano's rate limit,
     *     e.g. `{ Brain2ChatModel(AiMemoryModels(ai), ledger, scope, patience = 6) }`.
     */
    suspend fun gold(gold: java.io.File, out: java.io.File, setup: String, model: () -> Brain2ChatModel) = report("gold") {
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
