package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.nodel.demo.DemoNotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Debug builds only: the embedding model's speed and how well it finds Maya's notes by meaning (the model lab's Search
 * button, or `--es spike embed`). Results go to the lab's log and logcat (tag NodelBench).
 */
class SearchBench(private val context: Context, private val log: (String) -> Unit) {
    /** Latency and retrieval on Maya's 10 notes: 8 questions, each with the note that answers it. */
    suspend fun run() = withContext(Dispatchers.Default) {
        val embedder = app.nodel.AppGraph.get(context).embedder
        if (!embedder.isAvailable()) return@withContext log("Embedder: ${embedder.modelId} is not on this phone")
        val notes = DemoNotes.load(context)
        val sample = notes.first().text
        val times = (1..20).map { val s = SystemClock.elapsedRealtime(); embedder.embedDocument(sample); SystemClock.elapsedRealtime() - s }
        log("Embedder ${embedder.modelId}: cold=${times.first()} ms (with loading), warm p50=${p(times.drop(1), 50)} ms p95=${p(times.drop(1), 95)} ms")
        val docs = embedder.embedDocuments(notes.map { it.text })
        val probes = listOf(
            "Why did I turn down the Leeds job?" to "n01",
            "When did I last have a seizure?" to "n02",
            "What did the neurologist tell me about my dose?" to "n04",
            "What do I owe Priya or need to give back?" to "n09",
            "How much was the desk lamp?" to "n08",
            "Where is Daniel's sister's flat?" to "n07",
            "What does Tom need from me and by when?" to "n10",
            "Why was I so tired at work in September?" to "n05",
        )
        var hit1 = 0; var hit3 = 0
        for ((q, want) in probes) {
            val qv = embedder.embedQuery(q)
            val ranked = docs.indices.sortedByDescending { dot(qv, docs[it]) }.map { notes[it].id }
            if (ranked.first() == want) hit1++
            if (want in ranked.take(3)) hit3++
        }
        log("Embedder retrieval @${embedder.dims}d: top1 $hit1/${probes.size}, top3 $hit3/${probes.size}")
        Log.i(BENCH, "embed model=${embedder.modelId} cold=${times.first()} p50=${p(times.drop(1), 50)} p95=${p(times.drop(1), 95)} top1=$hit1 top3=$hit3 n=${probes.size}")
    }

    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }
    private fun p(xs: List<Long>, pct: Int): Long = xs.sorted().let { it[((it.size - 1) * pct) / 100] }

    private companion object { const val BENCH = "NodelBench" }
}
