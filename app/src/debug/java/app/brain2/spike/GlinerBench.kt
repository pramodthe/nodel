package app.brain2.spike

import android.content.Context
import android.os.SystemClock
import app.brain2.AppGraph
import app.brain2.demo.DemoNotes
import app.brain2.memory.LfmExtraction

/**
 * Debug builds only: GLiNER2.5 base on the phone's CPU over Maya's 40 demo notes, sentence by sentence, as memory reads
 * them: the time to load, the time per piece, and the people, organizations and places found (the same labels and rules
 * as `LfmExtraction`). Started with `--es spike gliner`; results in logcat, tag Brain2.
 */
class GlinerBench(private val context: Context, private val log: (String) -> Unit) {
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
            pieces += app.brain2.core.ai.Gliner.pieces(n.text).size
            for (e in LfmExtraction.fromSpans(g.entities(n.text, LfmExtraction.LABELS), n.text))
                found.getOrPut(e.type) { linkedMapOf() }.merge(e.name, 1, Int::plus)
        }
        val ms = SystemClock.elapsedRealtime() - t1
        log("[gliner] ${notes.size} notes, $pieces pieces in $ms ms (${ms / pieces} ms a piece)")
        for ((type, names) in found) log("  [gliner] $type (${names.size}): " + names.entries.sortedByDescending { it.value }.joinToString { (k, v) -> if (v > 1) "$k×$v" else k })
        log("[gliner] done")
    }
}
