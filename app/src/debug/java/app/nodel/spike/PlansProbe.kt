package app.nodel.spike

import android.content.Context
import app.nodel.AppGraph

/**
 * Debug builds only: builds Plans' graph from Maya's notes and documents and logs every record it wrote, with the
 * people it is linked to and its note (`--es spike plans-probe`; tag Nodel). To read what d1 made of each sentence.
 */
class PlansProbe(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        val g = AppGraph.get(context)
        log("[plans] ${g.plansGraph.sync() ?: "couldn't be built"}")
        val rows = g.memory.use { m ->
            m.client.db.runRaw("""
                MATCH (x) WHERE x:Plan OR x:Promise OR x:Deadline
                OPTIONAL MATCH (x)-[r]->(e:Entity)
                OPTIONAL MATCH (x)-[:FROM_SOURCE]->(s:Source)
                RETURN labels(x)[0] AS kind, x.what AS what, toString(coalesce(x.on, x.due)) AS day, x.at AS at, x.by AS by, x.to AS to,
                       collect(DISTINCT type(r) + ' ' + e.name) AS links, s.source_id AS note, x.sentence AS sentence
                ORDER BY day
            """.trimIndent(), emptyMap())
        }
        for (r in rows) log("  [plans] ${r["kind"]} ${r["day"] ?: "-"} ${r["at"] ?: ""} \"${r["what"]}\" by=${r["by"] ?: ""} to=${r["to"] ?: ""} " +
            "${r["links"]} ${r["note"] ?: "no note"} | ${(r["sentence"] as? String)?.take(90)}")
        log("[plans] done")
    }
}
