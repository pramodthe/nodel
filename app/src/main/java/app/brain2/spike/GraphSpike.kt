package app.brain2.spike

import android.content.Context
import android.os.SystemClock
import ai.relatedb.Database
import java.io.File

/**
 * Task 38.0 smoke test: Relate by Neo4j (embedded Cypher graph DB) running inside the app on Android.
 * Creates a tiny typed-relationship graph and runs a relationship lookup and a shortest-path query.
 */
class GraphSpike(private val context: Context, private val log: (String) -> Unit) {

    fun run() {
        val dir = File(context.filesDir, "graph-smoke").apply { deleteRecursively() }
        val t0 = SystemClock.elapsedRealtime()
        val db = Database.open(dir.absolutePath)
        val conn = db.connect()
        log("Relate opened in ${SystemClock.elapsedRealtime() - t0} ms at ${dir.name}")
        try {
            listOf("Maya", "Priya", "Daniel", "Rosa", "Tom", "Mum").forEach { conn.query("CREATE (:Person {name: \$n, kind: 'person'})", mapOf("n" to it)) }
            listOf(
                Triple("Priya", "friend_of", "Maya" to ""), Triple("Daniel", "friend_of", "Priya" to ""),
                Triple("Rosa", "family_of", "Daniel" to "sister"), Triple("Tom", "manages", "Maya" to ""),
                Triple("Mum", "family_of", "Maya" to "mother"),
            ).forEach { (a, p, bq) ->
                conn.query("MATCH (a:Person {name: \$a}), (b:Person {name: \$b}) CREATE (a)-[:RELATED {predicate: \$p, qualifier: \$q}]->(b)",
                    mapOf("a" to a, "b" to bq.first, "p" to p, "q" to bq.second))
            }
            timed(conn, "Daniel's sister",
                "MATCH (d:Person {name: 'Daniel'})<-[r:RELATED {predicate: 'family_of'}]-(s:Person) WHERE r.qualifier = 'sister' RETURN s.name")
            timed(conn, "Tom → Rosa shortest path",
                "MATCH (a:Person {name: 'Tom'}), (b:Person {name: 'Rosa'}) MATCH p = shortestPath((a)-[:RELATED*1..6]-(b)) " +
                    "RETURN [n IN nodes(p) | n.name] AS people, [r IN relationships(p) | r.predicate] AS how")
            timed(conn, "Two hops from Priya",
                "MATCH (a:Person {name: 'Priya'})-[:RELATED*1..2]-(b:Person) WHERE b.name <> 'Priya' RETURN DISTINCT b.name ORDER BY b.name")
            log("Relate smoke test PASSED")
        } catch (e: Exception) {
            log("Relate smoke test FAILED: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            conn.close(); db.close()
        }
    }

    private fun timed(conn: Database.Connection, label: String, q: String) {
        val t0 = System.nanoTime()
        val rows = conn.query(q).rows().map { it.joinToString(" | ") }
        log("$label → ${rows.joinToString("; ")}  (${"%.1f".format((System.nanoTime() - t0) / 1e6)} ms)")
    }
}

/** Task 38.2 check on the real memory: backfill, counts, Daniel's neighbourhood, and a Tom → Rosa path. */
suspend fun GraphSpike.real(g: app.brain2.AppGraph) {
    val log = { m: String -> android.util.Log.i("Brain2", m) }
    val t0 = SystemClock.elapsedRealtime()
    val n = g.contextGraph.backfillIfNeeded()
    log("graph backfill: $n notes in ${SystemClock.elapsedRealtime() - t0} ms · ${g.contextGraph.stats()}")
    val aliases = g.db.retrieval().aliases()
    fun id(name: String) = aliases.firstOrNull { it.canonicalName.equals(name, true) || it.alias.equals(name, true) }?.entityId
    val daniel = id("Daniel"); val tom = id("Tom"); val rosa = id("Rosa")
    if (daniel != null) {
        val t1 = System.nanoTime(); val hops = g.contextGraph.twoHopFacts(listOf(daniel))
        log("two-hop facts from Daniel: ${hops.size} (${hops.count { it.depth == 0 }} direct) in ${"%.1f".format((System.nanoTime() - t1) / 1e6)} ms")
    }
    if (tom != null && rosa != null) {
        val t2 = System.nanoTime(); val path = g.contextGraph.pathBetween(tom, rosa)
        log("path Tom → Rosa (${"%.1f".format((System.nanoTime() - t2) / 1e6)} ms): " +
            path.joinToString("  ") { (it.via?.let { v -> "-[$v]- " } ?: "") + it.label.take(60) })
    }
    // Ontology checks: typed relationships of "You", per-class counts, and the database refusing an edge the ontology forbids.
    g.db.graph().selfEntity()?.let { me ->
        log("You: " + g.contextGraph.relations(me.id).joinToString("; ") { r ->
            if (r.outgoing) "You -${r.predicate}-> ${r.other}" else "${r.other} -${r.predicate}${r.qualifier?.let { q -> "($q)" } ?: ""}-> You" })
    }
    val counts = app.brain2.graph.Ontology.Cls.entries.map { c -> "${c.table}=" + g.graphDb.rows("MATCH (e:${c.table}) RETURN count(e)").first().first() }
    val edges = app.brain2.graph.Ontology.relations.map { r -> r.table to g.graphDb.rows("MATCH ()-[x:${r.table}]->() RETURN count(x)").first().first() }
        .filter { (it.second as Number).toLong() > 0 }
    log("classes: ${counts.joinToString(", ")} · edges: ${edges.joinToString(", ") { "${it.first}=${it.second}" }}")
    val refused = app.brain2.graph.Ontology.guard("friend_of", app.brain2.graph.Ontology.Cls.ORGANIZATION, app.brain2.graph.Ontology.Cls.PERSON)
    log("ontology enforcement: Organization -[FRIEND_OF]-> Person " +
        if (refused != null) "REFUSED by the ontology guard: $refused" else "was ACCEPTED (ontology not enforcing!)")
    val badEdges = app.brain2.graph.Ontology.relations.sumOf { r ->
        r.domain.flatMap { d -> app.brain2.graph.Ontology.Cls.entries.filter { it !in r.range }.map { d to it } }.sumOf { (d, o) ->
            (g.graphDb.rows("MATCH (:${d.table})-[x:${r.table}]->(:${o.table}) RETURN count(x)").first().first() as Number).toLong()
        } + app.brain2.graph.Ontology.Cls.entries.filter { it !in r.domain }.sumOf { d ->
            (g.graphDb.rows("MATCH (:${d.table})-[x:${r.table}]->() RETURN count(x)").first().first() as Number).toLong()
        }
    }
    log("ontology audit: $badEdges stored edges outside domain × range")
}
