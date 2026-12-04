package app.brain2.memory

import android.util.Log
import app.brain2.AppGraph
import app.brain2.memory.adk.AdkMemoryAgent
import io.github.pramodthe.relatememory.ChatTurn
import io.github.pramodthe.relatememory.agent.ToolCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.ZonedDateTime

/**
 * Debug builds only: runs relate-memory's evaluation scenarios (its demo's scenarios.json) through Brain2's own chat path,
 * as relate-memory's demo Eval tab does, and logs what passed. Tag "Brain2Eval".
 *
 * For each scenario: memory is emptied; the setup messages go through the one agent (answered, saved, then learned
 * from, as in the chat), an "earlier" answer is saved as it was with its trace, and a 👍/👎 is given where the
 * scenario says; each question is asked in its session and checked (patterns its answer must have or not, and what
 * the agent's prompt must or must not show); then the graph checks run (skipped when they need value facts and those
 * are off, as by default). Unlike the demo, questions are learned from too, as Brain2's chat does.
 *
 * Empties the user's real memory before each scenario: only for a phone whose memory is test data. Started with
 * `adb shell am start -n app.brain2/.MainActivity --es eval_file /data/local/tmp/scenarios.json [--es eval_only a,b]`.
 */
object ScenarioEval {
    private const val TAG = "Brain2Eval"

    /** Runs the scenarios in [path] (only those named in [only], if any) and logs each result and a summary. */
    suspend fun run(graph: AppGraph, path: String, only: Set<String>) {
        val root = Json.parseToJsonElement(File(path).readText())
        val scenarios = ((root as? JsonArray) ?: root.jsonObject["scenarios"]!!.jsonArray).map { it.jsonObject }
            .filter { only.isEmpty() || it.str("name") in only }
        val chatSession = MemoryPrefs.chatSession(graph.context)
        val summary = mutableListOf<String>()
        try {
            for (s in scenarios) summary += runCatching { scenario(graph, s) }
                .getOrElse { e -> Log.w(TAG, "${s.str("name")} failed", e); "${s.str("name")}: FAILED (${e.javaClass.simpleName}: ${e.message?.take(120)})" }
        } finally {
            MemoryPrefs.useChatSession(graph.context, chatSession)
        }
        log("== summary ==")
        summary.forEach(::log)
        log("== eval done ==")
    }

    private suspend fun scenario(graph: AppGraph, s: JsonObject): String {
        val name = s.str("name")
        val stamp = System.currentTimeMillis()
        log("== $name: ${s.str("tests")} ==")
        graph.memory.use { it.forget(Brain2Memory.USER) }
        fun sessionOf(id: String, i: Int) = if (id == "new") "eval-$name-new$i-$stamp" else "eval-$name-$id-$stamp"

        for (step in s.arr("setup").map { it.jsonObject }) {
            val session = sessionOf(step.str("session"), -1)
            MemoryPrefs.useChatSession(graph.context, session)
            val earlier = step["earlier"] as? JsonObject
            val traceId = if (earlier != null) saveEarlier(graph, session, step.str("text"), earlier).also {
                log("setup [$session] ${step.str("text")} → earlier answer saved: \"${earlier.str("reply")}\"")
            } else turn(graph, step.str("text")).let { (reply, trace) ->
                log("setup [$session] ${step.str("text")} → ${reply.take(160)}"); trace
            }
            step.optStr("feedback")?.let { verdict ->
                if (traceId != null) { graph.memoryAgent.feedback(traceId, verdict); log("   feedback: $verdict") }
            }
        }

        var right = 0
        val questions = s.arr("questions").map { it.jsonObject }
        questions.forEachIndexed { i, q ->
            val session = sessionOf(q.str("session"), i)
            MemoryPrefs.useChatSession(graph.context, session)
            val text = q.str("text")
            // What memory puts in the agent's prompt for this question (before names are hidden for the cloud).
            val prompt = graph.memory.use { m -> AdkMemoryAgent.memoryContext(m, session, text, ZonedDateTime.now()) }
            val (reply, _) = turn(graph, text)
            fun found(p: String, t: String) = Regex(p, RegexOption.IGNORE_CASE).containsMatchIn(t)
            val problems = q.strings("expect").filterNot { found(it, reply) }.map { "missing /$it/" } +
                q.strings("reject").filter { found(it, reply) }.map { "has /$it/" } +
                (if (q.bool("expect_past_task") && "</similar_past_tasks>" !in prompt) listOf("no similar past task in the prompt") else emptyList()) +
                q.strings("expect_in_prompt").filterNot { found(it, prompt) }.map { "prompt lacks /$it/" } +
                q.strings("reject_in_prompt").filter { found(it, prompt) }.map { "prompt has /$it/" }
            if (problems.isEmpty()) right++
            log("Q [$session] $text → ${reply.take(200)}")
            log("   ${if (problems.isEmpty()) "PASS" else "FAIL: " + problems.joinToString("; ")}")
        }

        // Checks about value facts run only when they are on (MemoryPrefs.valueFacts); off, nothing could pass them.
        val needValues = s["checks_need_value_facts"]?.jsonPrimitive?.booleanOrNull == true && !MemoryPrefs.valueFacts(graph.context)
        val checks = s.arr("graph_checks").map { it.jsonObject }.map { c ->
            val ok = if (needValues) null else runCatching {
                graph.memory.use { m -> m.client.db.run(c.str("cypher"), "user_id" to Brain2Memory.USER).firstOrNull()?.get("ok") == true }
            }.getOrElse { e -> log("   check error: ${e.message?.take(160)}"); false }
            log("check ${when (ok) { true -> "PASS"; false -> "FAIL"; null -> "SKIPPED (needs value facts)" }}: ${c.str("description")}")
            ok
        }
        return "$name: answers $right/${questions.size}, graph checks ${checks.count { it == true }}/${checks.count { it != null }}" +
            (if (checks.any { it == null }) " (${checks.count { it == null }} skipped)" else "")
    }

    // One chat turn as Brain2's chat runs it: the one agent answers and saves the turn, then the turn is learned from.
    private suspend fun turn(graph: AppGraph, text: String): Pair<String, String?> {
        val started = System.currentTimeMillis()
        val reply = runCatching { graph.memoryAgent.chat(text) }.getOrElse { e -> return "(the agent failed: ${e.message?.take(120)})" to null }
        log("   answered on the ${if (reply.onPhone) "phone (Qwen)" else "cloud"}" + reply.calls.joinToString("") { c ->
            "\n   tool ${c.tool}(${c.arguments.take(80)}) → ${c.result.replace("\n", " / ").take(260)}" })
        runCatching {
            graph.memoryAgent.record(text, reply.text, started)?.let { saved -> graph.memoryAgent.learnFrom(saved, health = false) }
        }.onFailure { Log.w(TAG, "learning failed", it) }
        return reply.text to reply.traceId
    }

    // An answer the agent gave earlier, saved as it was (both messages, not learned from) with its trace and the one
    // tool call that led to it, as relate-memory's demo does.
    private suspend fun saveEarlier(graph: AppGraph, session: String, text: String, e: JsonObject): String = graph.memory.use { m ->
        val saved = m.add(listOf(ChatTurn("user", text), ChatTurn("assistant", e.str("reply"))), Brain2Memory.USER, session, extract = false)
        val used = (e["used_fact"] as? JsonArray)?.map { it.jsonPrimitive.content }?.takeIf { it.size == 2 }?.let { (source, target) ->
            m.client.db.run(FIND_FACT, "user_id" to Brain2Memory.USER, "source" to source, "target" to target).map { it["id"] as String }
        }.orEmpty()
        val call = ToolCall(e.str("tool"), e["arguments"].toString(), e.str("result"), touched = e.strings("touched"), found = true, usedFacts = used)
        m.recordTurn(Brain2Memory.USER, session, saved.messages[0], e.str("reply"), listOf(call))
    }

    // relate-memory's demo: the current fact from one entity to another, by name.
    private val FIND_FACT = """
        MATCH (s:Entity {user_id: ${'$'}user_id})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity {user_id: ${'$'}user_id})
        WHERE toLower(s.name) = toLower(${'$'}source) AND toLower(o.name) = toLower(${'$'}target) AND f.valid_until IS NULL
        RETURN f.id AS id
    """.trimIndent()

    private fun JsonObject.str(key: String) = this[key]!!.jsonPrimitive.content
    private fun JsonObject.optStr(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
    private fun JsonObject.strings(key: String) = arr(key).map { it.jsonPrimitive.content }
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
    private fun log(s: String) = Log.i(TAG, s)
}
