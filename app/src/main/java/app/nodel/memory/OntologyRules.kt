package app.nodel.memory

import android.content.Context
import android.util.Log
import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import java.io.File

/**
 * An agent's own ontology (Neo4j Ontology Graph Spec, in `assets/memory/`) enforced in the memory file by Relate,
 * without touching relate-memory's own rules.
 *
 * Relate's `db.ontology.apply` replaces a database's whole graph type: on the memory file it dropped relate-memory's 8
 * uniqueness constraints. So the ontology is applied in an empty scratch file only, letting Relate translate it into a
 * graph type, and that graph type is *added* to the memory file (`ALTER CURRENT GRAPH TYPE ADD`), once: adding it twice
 * is an error ("duplicate identifying label"), so it is added only when the [marker] label has no rules yet.
 */
object OntologyRules {
    private const val TAG = "NodelOntology"

    /**
     * Adds the rules of the ontology in [asset] to [memory]'s file unless they are there already.
     *
     * @param asset E.g. "memory/finance-ontology.yaml".
     * @param marker A label the ontology defines, e.g. "Spending": its rules being present means the ontology was added.
     * @param llm, [embedder] For opening the scratch file with relate-memory (nothing is written with them).
     * @return True when the rules are in the memory file (already, or added now).
     */
    suspend fun ensure(context: Context, memory: NodelMemory, asset: String, marker: String, llm: ChatModel, embedder: Embedder): Boolean {
        val present = memory.use { m ->
            m.client.db.runRaw("SHOW CONSTRAINTS YIELD labelsOrTypes WHERE \$label IN labelsOrTypes RETURN count(*) AS n", mapOf("label" to marker))
        }.firstOrNull()?.get("n").let { (it as? Number)?.toInt() ?: 0 } > 0
        if (present) return true
        val spec = translate(context, asset, llm, embedder) ?: return false
        memory.use { m -> m.client.db.runRaw("ALTER CURRENT GRAPH TYPE ADD $spec", emptyMap()) }
        Log.i(TAG, "$asset: rules added to the memory file")
        return true
    }

    // Relate's own translation of the ontology into a graph type, made in an empty scratch file.
    private suspend fun translate(context: Context, asset: String, llm: ChatModel, embedder: Embedder): String? {
        // The ontology procedures are a Relate preview, read from the environment.
        runCatching { android.system.Os.setenv("RELATE_PREVIEW", "ontology", true) }
        val name = "ontology-translate-" + asset.substringAfterLast('/').substringBefore('.')
        val dir = context.cacheDir
        fun clean() = dir.listFiles { f -> f.name.startsWith(name) }?.forEach { it.deleteRecursively() }
        clean()
        val scratch = Memory.open(File(dir, "$name.rl").path, llm = llm, embedder = embedder)
        return try {
            val db = scratch.client.db
            db.runRaw("CALL db.ontology.set(\$o)", mapOf("o" to context.assets.open(asset).bufferedReader().readText()))
            db.runRaw("CALL db.ontology.apply() YIELD constraintsCreated RETURN constraintsCreated", emptyMap())
            db.runRaw("SHOW CURRENT GRAPH TYPE", emptyMap()).firstOrNull()?.values?.firstOrNull()?.toString()
        } finally {
            runCatching { scratch.close() }
            clean()
        }
    }
}
