package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import app.nodel.AppGraph
import app.nodel.demo.DemoNotes
import app.nodel.memory.LfmExtraction

/**
 * Debug builds only: GLiNER2.5 base on the phone's CPU over Maya's 40 demo notes, sentence by sentence, as memory reads
 * them: the time to load, the time per piece, and the people, organizations and places found (the same labels and rules
 * as `LfmExtraction`). Started with `--es spike gliner`; results in logcat, tag Nodel.
 */
class GlinerBench(private val context: Context, private val log: (String) -> Unit) {
    /**
     * GLiNER's raw spans and the names memory would learn from them, for lines that name people by an initial and a
     * surname (`--es spike gliner-names`): where "Dr A. Okafor" became a person called "Dr A".
     */
    suspend fun names() {
        val g = AppGraph.get(context).ai.gliner
        if (!g.isInstalled()) { log("[gliner] not installed"); log("[gliner] done"); return }
        for (t in listOf("Requested by: Dr A. Okafor", "Thank you for attending your annual review with Dr A. Okafor.",
                "Dentist: Dr L. Mensah", "Neurologist appointment with Dr. Okafor.", "Mrs Okoye at number 39 has the spare key.",
                "Tom pulled me into the small meeting room after stand-up.")) {
            val spans = g.entities(t, LfmExtraction.LABELS)
            log("[gliner] \"$t\" → spans ${spans.joinToString { "\"${it.text}\"/${it.label} %.2f".format(it.confidence) }} → names " +
                LfmExtraction.fromSpans(spans, t).joinToString { it.name })
        }
        log("[gliner] done")
    }

    suspend fun run() {
        val g = AppGraph.get(context).ai.gliner
        log("[gliner] installed: ${g.isInstalled()}")
        if (!g.isInstalled()) { log("[gliner] done"); return }
        val notes = DemoNotes.load(context)
        val t0 = SystemClock.elapsedRealtime()
        g.entities("Warming up with Rosa in Hove.", LfmExtraction.LABELS)
        log("[gliner] first call (load + one sentence) in ${SystemClock.elapsedRealtime() - t0} ms")
        val found = LinkedHashMap<String, MutableMap<String, Int>>()
        var pieces = 0
        val t1 = SystemClock.elapsedRealtime()
        for (n in notes) {
            pieces += app.nodel.core.ai.Gliner.pieces(n.text).size
            for (e in LfmExtraction.fromSpans(g.entities(n.text, LfmExtraction.LABELS), n.text))
                found.getOrPut(e.type) { linkedMapOf() }.merge(e.name, 1, Int::plus)
        }
        val ms = SystemClock.elapsedRealtime() - t1
        log("[gliner] ${notes.size} notes, $pieces pieces in $ms ms (${ms / pieces} ms a piece)")
        for ((type, names) in found) log("  [gliner] $type (${names.size}): " + names.entries.sortedByDescending { it.value }.joinToString { (k, v) -> if (v > 1) "$k×$v" else k })
        log("[gliner] done")
    }
}
