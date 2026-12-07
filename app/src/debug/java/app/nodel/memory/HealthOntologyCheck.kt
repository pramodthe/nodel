package app.nodel.memory

import android.util.Log
import app.nodel.AppGraph
import io.github.pramodthe.relatememory.Memory

/**
 * Debug builds only: can Health's ontology (`assets/memory/health-ontology.yaml`) be enforced in a memory file without
 * touching relate-memory's own rules? In scratch files, so the user's memory is never touched.
 *
 * `db.ontology.apply` replaces a database's whole graph type: on a memory file it dropped relate-memory's 8 uniqueness
 * constraints (entity, fact, message ids…). So the ontology is applied in a second, empty scratch file only, to let
 * Relate translate it into a graph type; that graph type is then *added* to the memory file with
 * `ALTER CURRENT GRAPH TYPE ADD`. Checked: relate-memory's constraints are all still there, one valid prescription is
 * written, and four invalid writes are refused. Tag "NodelHealthGraph". Started with
 * `adb shell am start -n app.nodel/.MainActivity --ez health_ontology_check true`.
 */
object HealthOntologyCheck {
    private const val TAG = "NodelHealthGraph"

    suspend fun run(graph: AppGraph) {
        // Relate reads its preview switches from the environment; set before the scratch files are opened.
        runCatching { android.system.Os.setenv("RELATE_PREVIEW", "ontology", true) }
        val dir = graph.context.cacheDir
        fun clean() = dir.listFiles { f -> f.name.startsWith("health-ontology-check") }?.forEach { it.deleteRecursively() }
        clean()
        val memory = Memory.open(java.io.File(dir, "health-ontology-check-memory.rl").path, llm = graph.memoryModel, embedder = MemoryEmbedder(graph.embedder))
        val blank = Memory.open(java.io.File(dir, "health-ontology-check-blank.rl").path, llm = graph.memoryModel, embedder = MemoryEmbedder(graph.embedder))
        try {
            fun run(db: io.github.pramodthe.relatememory.graph.Database, label: String, cypher: String, params: Map<String, Any?> = emptyMap()): List<Map<String, Any?>>? {
                val out = runCatching { db.runRaw(cypher, params) }
                log("$label: " + out.fold({ rows -> "ok ${rows.take(3).toString().take(1200)}" }, { e -> "REFUSED ${e.message?.lineSequence()?.firstOrNull()?.take(160)}" }))
                return out.getOrNull()
            }
            val yaml = graph.context.assets.open("memory/health-ontology.yaml").bufferedReader().readText()
            // Relate translates the ontology into a graph type, in a file whose own rules don't matter.
            val b = blank.client.db
            run(b, "set", "CALL db.ontology.set(\$o)", mapOf("o" to yaml))
            run(b, "apply (blank file)", "CALL db.ontology.apply() YIELD constraintsCreated, constraintsDropped RETURN constraintsCreated, constraintsDropped")
            val spec = run(b, "graph type", "SHOW CURRENT GRAPH TYPE")?.firstOrNull()?.values?.firstOrNull()?.toString() ?: run { log("no graph type"); return }

            val m = memory.client.db
            val count = "SHOW CONSTRAINTS YIELD name, labelsOrTypes WHERE none(l IN labelsOrTypes WHERE l IN " +
                "['Medicine', 'Prescription', 'LabReport', 'LabResult', 'PRESCRIBES', 'DISPENSED_BY', 'PRESCRIBED_AT', 'HAS_RESULT', 'FROM_LAB']) RETURN count(*) AS memoryRules"
            run(m, "memory's own rules before", count)
            run(m, "add Health's graph type", "ALTER CURRENT GRAPH TYPE ADD $spec")
            run(m, "memory's own rules after", count)
            run(m, "Health's rules", "SHOW CONSTRAINTS YIELD labelsOrTypes WHERE any(l IN labelsOrTypes WHERE l IN " +
                "['Medicine', 'Prescription', 'LabReport', 'LabResult', 'PRESCRIBES', 'DISPENSED_BY', 'PRESCRIBED_AT', 'HAS_RESULT', 'FROM_LAB']) RETURN count(*) AS healthRules")
            run(m, "valid prescription",
                "CREATE (b:Entity {name: 'Boots Pharmacy', type: 'Organization'}) " +
                    "CREATE (p:Prescription {directions: 'Take one tablet twice daily', dispensed: date('2026-11-20'), quantity: 56, document: 7})" +
                    "-[:PRESCRIBES]->(:Medicine {name: 'Levetiracetam', strength: '500 mg'}) CREATE (p)-[:DISPENSED_BY]->(b) RETURN 'written' AS r")
            run(m, "medicine without a name (should be refused)", "CREATE (:Medicine {strength: '500 mg'})")
            run(m, "value that is not a number (should be refused)", "CREATE (:LabResult {test: 'TSH', value: 'high'})")
            run(m, "PRESCRIBES to a lab result (should be refused)",
                "CREATE (:Prescription {directions: 'x', document: 1})-[:PRESCRIBES]->(:LabResult {test: 'TSH', value: 6.8})")
            run(m, "DISPENSED_BY to a non-entity (should be refused)", "MATCH (p:Prescription) CREATE (p)-[:DISPENSED_BY]->(:Medicine {name: 'y'})")
            run(m, "a second user with the same id (relate-memory's rule, should be refused)", "CREATE (:User {id: 'u'}) CREATE (:User {id: 'u'})")
            run(m, "what is stored", "MATCH (p:Prescription)-[:PRESCRIBES]->(x:Medicine) OPTIONAL MATCH (p)-[:DISPENSED_BY]->(e:Entity) " +
                "RETURN x.name AS medicine, p.directions AS directions, e.name AS pharmacy")
        } finally {
            runCatching { memory.close() }; runCatching { blank.close() }
            clean()
            log("done")
        }
    }

    private fun log(s: String) = Log.i(TAG, s)
}
