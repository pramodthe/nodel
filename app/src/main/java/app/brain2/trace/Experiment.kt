package app.brain2.trace

import android.util.Log

/**
 * One bench run as an Opik experiment (debug builds, Opik reachable): each test case is a dataset item with a stable
 * id, each run of a case is a trace linked to that item, and the case's scores are attached to the trace. Opik then
 * compares runs row by row (e.g. Needle threshold 0.7 vs 0.6, a prompt change, rules on vs off).
 *
 * Usage:
 * ```
 * val exp = Experiment.start("b14-device", "pipeline", mapOf("rules" to true), cases.map { it.key to it.data })
 * exp.case(key, input) { span -> ...; span.score("exact", 1.0) }
 * ```
 * When Opik isn't reachable [start] returns an experiment that only runs the blocks.
 */
class Experiment private constructor(private val id: String?, private val dataset: String) {

    /** Runs one case as its own trace (named `<dataset>`), linked to the dataset item for [key]. */
    suspend fun <T> case(key: String, input: Map<String, Any?>, block: suspend (Span) -> T): T =
        Tracing.span(dataset, input = input, tags = setOf("bench", dataset), newTrace = true) { s ->
            if (id != null && s !== Span.NOOP) Tracing.submit("exp_item", Tracing.obj("id" to UUID7.next(), "experiment_id" to id,
                "dataset_item_id" to UUID7.stable("$dataset|$key"), "trace_id" to s.traceId, "project_name" to Tracing.PROJECT))
            block(s)
        }

    /**
     * Scores for the run as a whole (e.g. micro precision/recall, Recall@5, MRR), shown on the experiment next to the
     * per-case averages Opik computes itself.
     */
    suspend fun summary(scores: Map<String, Double>) {
        if (id == null || scores.isEmpty()) return
        val code = Tracing.call("PATCH", "/experiments/$id", Tracing.obj("experiment_scores" to scores.map { (k, v) -> mapOf("name" to k, "value" to v) }))
        if (code !in 200..299) Log.w(TAG, "experiment scores → HTTP $code")
    }

    companion object {
        private const val TAG = "Brain2Trace"

        /**
         * Creates (or reuses) the dataset [dataset] with [items] (key → data shown in Opik), then a new experiment on
         * it called "[name] · <time>" with [metadata] (configuration, thresholds, models).
         */
        suspend fun start(dataset: String, name: String, metadata: Map<String, Any?>, items: List<Pair<String, Map<String, Any?>>>): Experiment {
            if (!Tracing.active()) return Experiment(null, dataset)
            val created = Tracing.call("POST", "/datasets", Tracing.obj("name" to dataset, "project_name" to Tracing.PROJECT))
            if (created != 201 && created != 409) { Log.w(TAG, "dataset $dataset → HTTP $created"); return Experiment(null, dataset) }
            for (chunk in items.chunked(500)) {
                val body = Tracing.obj("dataset_name" to dataset, "items" to chunk.map { (k, data) ->
                    mapOf("id" to UUID7.stable("$dataset|$k"), "source" to "sdk", "data" to data) })
                val code = Tracing.call("PUT", "/datasets/items", body)
                if (code !in 200..299) { Log.w(TAG, "dataset items → HTTP $code"); return Experiment(null, dataset) }
            }
            val id = UUID7.next()
            val stamp = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ')
            val code = Tracing.call("POST", "/experiments", Tracing.obj("id" to id, "dataset_name" to dataset, "name" to "$name · $stamp",
                "project_name" to Tracing.PROJECT, "metadata" to metadata))
            if (code !in 200..299) { Log.w(TAG, "experiment → HTTP $code"); return Experiment(null, dataset) }
            Log.i(TAG, "experiment \"$name\" on $dataset (${items.size} items)")
            return Experiment(id, dataset)
        }
    }
}
