package app.brain2.spike

import android.content.Context
import app.brain2.AppGraph
import app.brain2.graph.Ontology
import app.brain2.trace.Experiment
import app.brain2.trace.Span
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * B15 — graph traversal by hop depth, over the live Relate graph, against testdata/maya/graph_queries.jsonl (every
 * expectation there is computed from the golden relationships by scripts/make_graph_queries.py). No model is called:
 * this measures what extraction put in the graph and what Relate's traversals return from it.
 *  - resolve (0 hops): the name finds exactly one node of the right class; a nickname finds the same node as the name.
 *  - relation (1 hop): [ContextGraph.relations] holds the golden relationship, with the right qualifier and direction.
 *  - chain (2–3 hops): a typed Cypher pattern (e.g. Mum ←sister– x –lives_in→ ?) returns exactly the golden answers.
 *  - path (2–5 hops): Relate's typed `shortestPath` matches the golden path; negatives must have no typed path.
 *    The app's own [ContextGraph.pathBetween] (which may also cross a shared fact) is recorded next to it.
 * Names are matched to nodes leniently (case, "the", titles like "Aunt"), so a miss means the node is really absent.
 * With Opik running each case is a trace with scores `correct`, `hop<N>.correct`, `<kind>.correct`, `sound` (0 only
 * when the graph returned a wrong answer, as opposed to no answer) and per-kind detail; the trace is tagged `cause:…`.
 */
class GraphHopBench(private val context: Context, private val log: (String) -> Unit) {
    private data class Node(val id: Long, val name: String, val aliases: List<String>, val self: Boolean, val labels: List<String>)
    /**
     * [cause]: ok | missing_node | missing_edge (the graph lacks what the notes state: an extraction or resolution
     * problem) | wrong_answer (the graph returned something that is not the golden answer).
     */
    private data class Result(val correct: Boolean, val reason: String?, val cause: String = if (correct) "ok" else "missing_edge")

    suspend fun b15() {
        val g = AppGraph.get(context)
        val file = File(context.getExternalFilesDir(null), "b15.txt")
        fun line(s: String) { log(s); file.appendText(s + "\n") }
        fun read(name: String) = context.assets.open("spike/$name").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { Json.parseToJsonElement(it).jsonObject }
        val queries = read("graph_queries.jsonl")
        val gold = read("relations_expected.jsonl")

        val nodes = g.graphDb.rows("MATCH (e:${Ontology.ENTITY_LABEL}) RETURN e.id, e.name, e.aliases, e.self, labels(e)").map { r ->
            Node((r[0] as Number).toLong(), r[1] as? String ?: "", (r[2] as? String).orEmpty().split('|').filter { it.isNotBlank() },
                r[3] == true, (r[4] as? List<*>).orEmpty().map { it.toString() })
        }
        fun norm(s: String) = s.lowercase().replace('’', '\'').trim().removeSuffix("'s")
            .replace(Regex("^(the|aunt|uncle|dr\\.?|mr\\.?|mrs\\.?|ms\\.?)\\s+"), "").replace(Regex("\\s+"), " ")
        fun resolve(name: String): List<Node> =
            if (name == "me") nodes.filter { it.self }
            else nodes.filter { n -> (listOf(n.name) + n.aliases).any { norm(it) == norm(name) } }
        fun one(name: String) = resolve(name).firstOrNull()

        // Golden edges as node-id pairs (unordered) + predicate, for "is this edge on the path one the notes state?"
        val goldEdges = gold.mapNotNull { r ->
            val s = one(r.str("subject").let { if (it == "Pri") "Priya" else it })?.id ?: return@mapNotNull null
            val o = one(r.str("object").let { if (it == "Pri") "Priya" else it })?.id ?: return@mapNotNull null
            Triple(minOf(s, o), maxOf(s, o), r.str("predicate").uppercase())
        }.toSet()

        val stats = runCatching { g.contextGraph.stats() }.getOrDefault(emptyMap())
        line("---- B15 graph traversal at ${java.time.LocalDateTime.now()} · ${queries.size} queries · graph $stats")
        val exp = Experiment.start("graph-hops", "relate graph", mapOf("bench" to "B15", "graph" to stats,
            "extract_prompt" to app.brain2.ai.Prompts.EXTRACT_VERSION, "ontology" to Ontology.VERSION,
            "device" to android.os.Build.MODEL, "app_version" to app.brain2.BuildConfig.VERSION_NAME),
            queries.map { q -> q.str("id") to q.toMap() })

        val tally = sortedMapOf<String, IntArray>()   // bucket → [correct, total]
        for (q in queries) {
            val kind = q.str("kind"); val hops = q["hops"]?.jsonPrimitive?.intOrNull
            val bucket = hops?.let { "hop$it" } ?: "negative"
            val r = exp.case(q.str("id"), q.toMap()) { s ->
                val t0 = System.nanoTime()
                val res = when (kind) {
                    "resolve" -> resolveCase(q, s, ::resolve)
                    "relation" -> relationCase(q, s, ::resolve, g)
                    "chain" -> chainCase(q, s, ::resolve, g)
                    else -> pathCase(q, s, ::resolve, goldEdges, g)
                }
                s.meta("graph_ms" to (System.nanoTime() - t0) / 1_000_000.0)
                val v = if (res.correct) 1.0 else 0.0
                s.score("correct", v, res.reason); s.score("$bucket.correct", v, res.reason); s.score("$kind.correct", v, res.reason)
                s.score("sound", if (res.cause == "wrong_answer") 0.0 else 1.0, if (res.cause == "wrong_answer") res.reason else null)
                s.tag("cause:${res.cause}")
                res
            }
            listOf(bucket, kind, "all", "cause:${r.cause}").forEach { k -> tally.getOrPut(k) { IntArray(2) }.let { it[1]++; if (r.correct) it[0]++ } }
            line("  ${q.str("id")} [$kind ${hops ?: "-"}] ${if (r.correct) "ok  " else "FAIL"} ${q.str("question")}" + (r.reason?.let { " — $it" } ?: ""))
        }
        line("B15 " + tally.entries.joinToString(" · ") { (k, v) -> "$k ${v[0]}/${v[1]}" })
        line("B15 done → $file")
    }

    // ------------------------------------------------------------------------------------------------ the four kinds

    private fun resolveCase(q: JsonObject, s: Span, resolve: (String) -> List<Node>): Result {
        val name = q.str("name"); val expect = q.str("expect"); val cls = q.str("expect_class")
        val found = resolve(name)
        s.output("nodes" to found.map { mapOf("id" to it.id, "name" to it.name, "aliases" to it.aliases, "labels" to it.labels) })
        val unique = found.size == 1
        val classOk = found.any { cls in it.labels }
        val merged = if (name == expect) null else (resolve(expect).map { it.id }.toSet() == found.map { it.id }.toSet())
        s.score("found", if (found.isNotEmpty()) 1.0 else 0.0)
        if (found.isNotEmpty()) s.score("unique", if (unique) 1.0 else 0.0, if (!unique) "${found.size} nodes" else null)
        if (found.isNotEmpty()) s.score("class_correct", if (classOk) 1.0 else 0.0, found.first().labels.joinToString())
        merged?.let { s.score("alias_merged", if (it) 1.0 else 0.0, if (!it) "'$name' is ${found.map { n -> n.name }} but '$expect' is ${resolve(expect).map { n -> n.name }}" else null) }
        val why = when {
            found.isEmpty() -> "no node named '$name'"
            !unique -> "${found.size} nodes: ${found.joinToString { "${it.name} (${(it.labels.lastOrNull() ?: "?")})" }}"
            merged == false -> "'$name' is a separate ${(found[0].labels.lastOrNull() ?: "?")} node, not $expect"
            !classOk -> "'${found[0].name}' is ${(found[0].labels.lastOrNull() ?: "?")}, want $cls"
            else -> null
        }
        val cause = when { why == null -> "ok"; found.isEmpty() -> "missing_node"; else -> "wrong_answer" }
        return Result(why == null, why, cause)
    }

    private suspend fun relationCase(q: JsonObject, s: Span, resolve: (String) -> List<Node>, g: AppGraph): Result {
        val from = resolve(q.str("from")).firstOrNull() ?: return Result(false, "no node for '${q.str("from")}'", "missing_node")
        val toIds = resolve(q.str("to")).map { it.id }.toSet()
        if (toIds.isEmpty()) return Result(false, "no node for '${q.str("to")}'", "missing_node")
        val pred = q.str("predicate"); val qual = q["qualifier"]?.jsonPrimitive?.contentOrNull; val dir = q.str("direction")
        val rels = g.contextGraph.relations(from.id)
        s.output("relations" to rels.map { "${if (it.outgoing) "→" else "←"} ${it.predicate}${it.qualifier?.let { x -> "($x)" } ?: ""} ${it.other}" })
        val match = rels.filter { it.predicate == pred && it.otherId in toIds }
        val qualOk = qual == null || match.any { it.qualifier == qual }
        val dirOk = dir == "any" || match.any { it.outgoing }
        s.score("found", if (match.isNotEmpty()) 1.0 else 0.0)
        if (qual != null && match.isNotEmpty()) s.score("qualifier_correct", if (qualOk) 1.0 else 0.0, match.map { it.qualifier }.toString())
        if (dir != "any" && match.isNotEmpty()) s.score("direction_correct", if (dirOk) 1.0 else 0.0)
        val why = when {
            match.isEmpty() -> "no ${pred} edge between ${from.name} and ${q.str("to")}" +
                (rels.filter { it.otherId in toIds }.takeIf { it.isNotEmpty() }?.let { " (has ${it.map { r -> r.predicate }})" } ?: "")
            !qualOk -> "qualifier ${match.map { it.qualifier }}, want $qual"
            !dirOk -> "edge points the other way"
            else -> null
        }
        return Result(why == null, why, when { why == null -> "ok"; match.isEmpty() -> "missing_edge"; else -> "wrong_answer" })
    }

    private suspend fun chainCase(q: JsonObject, s: Span, resolve: (String) -> List<Node>, g: AppGraph): Result {
        val start = resolve(q.str("from")).firstOrNull() ?: return Result(false, "no node for '${q.str("from")}'", "missing_node")
        val steps = q["steps"]!!.jsonArray.map { it.jsonObject }
        val params = HashMap<String, Any?>(); params["id"] = start.id
        val where = mutableListOf<String>()
        val pattern = StringBuilder("(s0)")
        steps.forEachIndexed { i, st ->
            val type = Ontology.rel(st.str("predicate"))?.table ?: return Result(false, "unknown predicate ${st.str("predicate")}")
            val rel = "[r${i + 1}:$type]"
            pattern.append(when (st.str("direction")) { "out" -> "-$rel->"; "in" -> "<-$rel-"; else -> "-$rel-" }).append("(s${i + 1})")
            st["qualifier"]?.jsonPrimitive?.contentOrNull?.let { params["q${i + 1}"] = it; where += "r${i + 1}.qualifier = \$q${i + 1}" }
        }
        val n = steps.size
        where += "s$n.id <> s0.id"
        val cypher = "MATCH (s0:${Ontology.ENTITY_LABEL}) WHERE s0.id = \$id MATCH $pattern WHERE ${where.joinToString(" AND ")} RETURN DISTINCT s$n.id, s$n.name"
        val rows = g.graphDb.rows(cypher, params)
        val got = rows.associate { (it[0] as Number).toLong() to (it[1] as? String ?: "?") }
        val expectNames = q["expect"]!!.jsonArray.map { it.jsonPrimitive.content }
        val expectIds = expectNames.flatMap { resolve(it).map { n -> n.id } }.toSet()
        val recall = if (expectNames.isEmpty()) 1.0 else expectNames.count { e -> resolve(e).any { it.id in got } }.toDouble() / expectNames.size
        val precision = if (got.isEmpty()) (if (expectNames.isEmpty()) 1.0 else 0.0) else got.keys.count { it in expectIds }.toDouble() / got.size
        s.output("cypher" to cypher, "answers" to got.values.toList(), "expected" to expectNames)
        s.score("recall", recall)
        if (got.isNotEmpty()) s.score("precision", precision)   // precision of what was returned; no answer is a recall miss
        val why = when {
            got.isEmpty() -> "no answer (want $expectNames)"
            recall < 1 || precision < 1 -> "got ${got.values.toList()}, want $expectNames"
            else -> null
        }
        val cause = when { why == null -> "ok"; expectIds.isEmpty() -> "missing_node"; got.isEmpty() -> "missing_edge"; else -> "wrong_answer" }
        return Result(why == null, why, cause)
    }

    private suspend fun pathCase(q: JsonObject, s: Span, resolve: (String) -> List<Node>, goldEdges: Set<Triple<Long, Long, String>>, g: AppGraph): Result {
        val a = resolve(q.str("from")).firstOrNull(); val b = resolve(q.str("to")).firstOrNull()
        val expectPaths = q["expect_paths"]!!.jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.content } }
        if (a == null || b == null) {
            val missing = listOfNotNull(q.str("from").takeIf { a == null }, q.str("to").takeIf { b == null })
            return if (expectPaths.isEmpty()) Result(true, null).also { s.score("no_false_path", 1.0, "$missing not in the graph") }
                   else Result(false, "no node for $missing", "missing_node")
        }
        // Typed edges only: the connection as the notes state it.
        val rows = g.graphDb.rows("MATCH (x:${Ontology.ENTITY_LABEL} {id: \$a}), (y:${Ontology.ENTITY_LABEL} {id: \$b}) " +
            "MATCH p = shortestPath((x)-[:${Ontology.REL_TYPES}*1..8]-(y)) " +
            "RETURN [n IN nodes(p) | n.id], [n IN nodes(p) | n.name], [r IN relationships(p) | type(r)] LIMIT 1", mapOf("a" to a.id, "b" to b.id))
        val r = rows.firstOrNull()
        val ids = (r?.get(0) as? List<*>).orEmpty().map { (it as Number).toLong() }
        val names = (r?.get(1) as? List<*>).orEmpty().map { it?.toString() ?: "?" }
        val types = (r?.get(2) as? List<*>).orEmpty().map { it.toString() }
        // What the app shows for "how is X connected to Y" (typed edges or a shared fact).
        val app = g.contextGraph.pathBetween(a.id, b.id)
        val appTyped = app.isNotEmpty() && app.none { it.kind == "fact" }
        val typedPath = names.indices.joinToString(" ") { i -> (if (i > 0) "-${types[i - 1].lowercase()}- " else "") + names[i] }
        s.output("typed_path" to typedPath.ifEmpty { null }, "hops" to (ids.size - 1).coerceAtLeast(0),
            "app_path" to app.map { "${it.kind}: ${it.label}" + (it.via?.let { v -> " via $v" } ?: "") }, "expected" to expectPaths)
        s.score("app_path_typed", if (appTyped) 1.0 else 0.0, if (app.isEmpty()) "no path" else if (!appTyped) "crosses a shared fact" else null)

        if (expectPaths.isEmpty()) {
            val ok = ids.isEmpty()
            s.score("no_false_path", if (ok) 1.0 else 0.0, if (!ok) typedPath else null)
            return Result(ok, if (ok) null else "unexpected path: $typedPath", if (ok) "ok" else "wrong_answer")
        }
        val connected = ids.isNotEmpty()
        val goldHops = expectPaths.first().size - 1
        val exact = expectPaths.any { p -> p.size == ids.size && p.indices.all { i -> resolve(p[i]).any { it.id == ids[i] } } }
        val inGold = if (!connected) 0.0 else ids.zipWithNext().zip(types).count { (e, t) -> Triple(minOf(e.first, e.second), maxOf(e.first, e.second), t) in goldEdges }.toDouble() / types.size
        s.score("connected", if (connected) 1.0 else 0.0)
        if (connected) {
            s.score("hops_match", if (ids.size - 1 == goldHops) 1.0 else 0.0, "${ids.size - 1} hops, gold $goldHops")
            s.score("edges_in_gold", inGold, if (inGold < 1) "some edges are not in the golden set" else null)
        }
        s.score("path_exact", if (exact) 1.0 else 0.0, if (!exact) typedPath.ifEmpty { "no typed path" } else null)
        val why = when {
            !connected -> "no typed path (app: ${if (app.isEmpty()) "none" else app.joinToString(" → ") { it.label.take(30) }})"
            !exact -> "$typedPath (want ${expectPaths.first().joinToString(" - ")})"
            else -> null
        }
        return Result(exact, why, when { exact -> "ok"; !connected -> "missing_edge"; else -> "wrong_answer" })
    }

    // ------------------------------------------------------------------------------------------------ JSON helpers

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull ?: ""
    private fun JsonObject.toMap(): Map<String, Any?> = mapValues { (_, v) -> plain(v) }
    private fun plain(v: kotlinx.serialization.json.JsonElement): Any? = when (v) {
        is JsonNull -> null
        is JsonObject -> v.mapValues { plain(it.value) }
        is JsonArray -> v.map { plain(it) }
        else -> v.jsonPrimitive.let { p -> if (p.isString) p.content else p.intOrNull ?: p.content }
    }
}
