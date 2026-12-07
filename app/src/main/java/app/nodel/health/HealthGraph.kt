package app.nodel.health

import android.content.Context
import android.util.Log
import app.nodel.memory.MemoryEmbedder
import app.nodel.memory.NodelChatModel
import app.nodel.memory.NodelMemory
import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.providers.Embedder
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Health's part of the memory graph: the user's medicines, prescriptions and lab results as typed nodes (Medicine,
 * Prescription, LabReport, LabResult), linked to the organizations memory already knows (the pharmacy, the surgery, the
 * lab), so a question can go from a place or a person to the user's health and back, in Cypher.
 *
 * Relate enforces Health's ontology (`assets/memory/health-ontology.yaml`, the Neo4j Ontology Graph Spec): a medicine
 * without a name, a result that isn't a number, or a PRESCRIBES that doesn't end at a medicine is refused. The ontology
 * is translated by Relate itself, in an empty scratch file (`db.ontology.apply`), and the resulting graph type is *added*
 * to the memory file once: applying it there would replace the file's whole graph type and drop relate-memory's own
 * rules (its uniqueness constraints).
 *
 * The nodes are rebuilt from the documents on each [sync] (a few dozen nodes): the documents stay the source, read by
 * the same parsers as the Health screen ([LabReports], [Medicines]), so the graph can't drift from them.
 *
 * @param llm For opening the scratch file with relate-memory (it writes nothing with it).
 */
class HealthGraph(
    private val context: Context,
    private val memory: NodelMemory,
    private val labs: LabReports,
    private val medicines: Medicines,
    private val llm: NodelChatModel,
    private val embedder: Embedder,
) {
    /** What one [sync] wrote. */
    data class Synced(val medicines: Int, val prescriptions: Int, val reports: Int, val results: Int, val linked: Int, val refused: Int)

    private val lock = Mutex()

    /**
     * Rebuilds Health's nodes from the documents on the phone: adds Health's rules to the memory file first if they
     * aren't there yet, deletes the old Health nodes, then writes each prescription and lab report.
     *
     * @return The counts written; null if memory couldn't be opened or Health's rules couldn't be added.
     */
    suspend fun sync(): Synced? = lock.withLock {
        try {
            if (!ensureRules()) return@withLock null
            val dispensings = medicines.dispensings()
            val reports = labs.all()
            memory.use { m ->
                val db = m.client.db
                var refused = 0
                var linked = 0
                fun write(cypher: String, params: Map<String, Any?>): List<Map<String, Any?>>? =
                    runCatching { db.runRaw(cypher, params) }.onFailure {
                        refused++
                        Log.w(TAG, "refused by Health's rules: ${it.message?.lineSequence()?.firstOrNull()}")
                    }.getOrNull()
                db.runRaw("MATCH (n) WHERE n:Prescription OR n:LabReport OR n:LabResult OR n:Medicine DETACH DELETE n", emptyMap())
                for (d in dispensings) {
                    val place = d.pharmacy?.trim()?.lowercase()
                    val rows = write("""
                        MERGE (x:Medicine {name: ${'$'}name, strength: ${'$'}strength}) ON CREATE SET x.form = ${'$'}form
                        CREATE (p:Prescription {document: ${'$'}doc})-[:PRESCRIBES]->(x)
                        SET p.directions = ${'$'}directions, p.quantity = ${'$'}quantity,
                            p.dispensed = CASE WHEN ${'$'}dispensed IS NULL THEN null ELSE date(${'$'}dispensed) END,
                            p.repeat_due = CASE WHEN ${'$'}repeat IS NULL THEN null ELSE date(${'$'}repeat) END
                        WITH p
                        OPTIONAL MATCH (e:Entity {user_id: ${'$'}user}) WHERE ${'$'}place IS NOT NULL AND (e.key = ${'$'}place OR ${'$'}place IN coalesce(e.alias_keys, []))
                        WITH p, head(collect(e)) AS e
                        FOREACH (_ IN CASE WHEN e IS NOT NULL AND ${'$'}pharmacy THEN [1] ELSE [] END | CREATE (p)-[:DISPENSED_BY]->(e))
                        FOREACH (_ IN CASE WHEN e IS NOT NULL AND NOT ${'$'}pharmacy THEN [1] ELSE [] END | CREATE (p)-[:PRESCRIBED_AT]->(e))
                        RETURN e IS NOT NULL AS linked
                    """.trimIndent(), mapOf("name" to d.med.name, "strength" to d.med.strength, "form" to d.med.form, "doc" to d.noteId,
                        "directions" to d.med.directions, "quantity" to d.med.quantity?.toLong(), "dispensed" to d.med.dispensed?.toString(),
                        "repeat" to d.med.repeatDue?.toString(), "user" to NodelMemory.USER, "place" to place,
                        "pharmacy" to (place != null && PHARMACY.containsMatchIn(place))))
                    if (rows?.firstOrNull()?.get("linked") == true) linked++
                }
                for (r in reports) {
                    val place = r.lab?.trim()?.lowercase()
                    val rows = write("""
                        CREATE (r:LabReport {taken: date(${'$'}taken), document: ${'$'}doc})
                        WITH r
                        UNWIND ${'$'}results AS res
                        CREATE (r)-[:HAS_RESULT]->(t:LabResult {test: res.test, value: res.value})
                        SET t.unit = res.unit, t.low = res.low, t.high = res.high
                        WITH DISTINCT r
                        OPTIONAL MATCH (e:Entity {user_id: ${'$'}user}) WHERE ${'$'}place IS NOT NULL AND (e.key = ${'$'}place OR ${'$'}place IN coalesce(e.alias_keys, []))
                        WITH r, head(collect(e)) AS e
                        FOREACH (_ IN CASE WHEN e IS NULL THEN [] ELSE [1] END | CREATE (r)-[:FROM_LAB]->(e))
                        RETURN e IS NOT NULL AS linked
                    """.trimIndent(), mapOf("taken" to r.date.toString(), "doc" to r.noteId, "user" to NodelMemory.USER, "place" to place,
                        "results" to r.results.map { mapOf("test" to it.name, "value" to it.number, "unit" to it.unit, "low" to it.low, "high" to it.high) }))
                    if (rows?.firstOrNull()?.get("linked") == true) linked++
                }
                val count = db.runRaw("""
                    OPTIONAL MATCH (x:Medicine) WITH count(x) AS medicines
                    OPTIONAL MATCH (p:Prescription) WITH medicines, count(p) AS prescriptions
                    OPTIONAL MATCH (r:LabReport) WITH medicines, prescriptions, count(r) AS reports
                    OPTIONAL MATCH (t:LabResult) RETURN medicines, prescriptions, reports, count(t) AS results
                """.trimIndent(), emptyMap()).first()
                fun n(k: String) = (count[k] as? Number)?.toInt() ?: 0
                Synced(n("medicines"), n("prescriptions"), n("reports"), n("results"), linked, refused)
                    .also { Log.i(TAG, "Health's graph: $it") }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sync Health's graph", e)
            null
        }
    }

    // Adds Health's rules to the memory file unless they are there already (adding them twice is an error).
    private suspend fun ensureRules(): Boolean {
        val present = memory.use { m ->
            m.client.db.runRaw("SHOW CONSTRAINTS YIELD labelsOrTypes WHERE 'Medicine' IN labelsOrTypes RETURN count(*) AS n", emptyMap())
        }.firstOrNull()?.get("n").let { (it as? Number)?.toInt() ?: 0 } > 0
        if (present) return true
        val spec = translate() ?: return false
        memory.use { m -> m.client.db.runRaw("ALTER CURRENT GRAPH TYPE ADD $spec", emptyMap()) }
        Log.i(TAG, "Health's rules added to the memory file")
        return true
    }

    // Relate's own translation of the ontology into a graph type, made in an empty scratch file.
    private suspend fun translate(): String? {
        // The ontology procedures are a Relate preview, read from the environment.
        runCatching { android.system.Os.setenv("RELATE_PREVIEW", "ontology", true) }
        val dir = context.cacheDir
        fun clean() = dir.listFiles { f -> f.name.startsWith(SCRATCH) }?.forEach { it.deleteRecursively() }
        clean()
        val scratch = Memory.open(File(dir, "$SCRATCH.rl").path, llm = llm, embedder = embedder)
        return try {
            val db = scratch.client.db
            db.runRaw("CALL db.ontology.set(\$o)", mapOf("o" to context.assets.open(ONTOLOGY).bufferedReader().readText()))
            db.runRaw("CALL db.ontology.apply() YIELD constraintsCreated RETURN constraintsCreated", emptyMap())
            db.runRaw("SHOW CURRENT GRAPH TYPE", emptyMap()).firstOrNull()?.values?.firstOrNull()?.toString()
        } finally {
            runCatching { scratch.close() }
            clean()
        }
    }

    companion object {
        const val TAG = "NodelHealthGraph"
        const val ONTOLOGY = "memory/health-ontology.yaml"
        private const val SCRATCH = "health-ontology-translate"
        // A place that dispenses rather than prescribes: "Boots Pharmacy", "Lloyds Chemist".
        private val PHARMACY = Regex("\\b(?:pharmacy|chemist|apothecary)\\b")
    }
}
