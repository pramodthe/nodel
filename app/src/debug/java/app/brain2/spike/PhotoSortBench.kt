package app.brain2.spike

import android.content.Context
import android.os.SystemClock
import app.brain2.AppGraph
import app.brain2.capture.PhotoKinds
import app.brain2.pipeline.OcrWorker

/**
 * Debug builds only: how d1, with its image part, sorts a photo taken in Ask, at two sizes (512 and 384 pixels). ML
 * Kit's image labels were compared on the same photos before they were removed (bench/results/vision/photo-sort.md). Push them to the app's external `files/photo-sort/`, named by what they show: `food-…` (a meal),
 * `doc-…` (a receipt, a letter, a ticket…) or `other-…`. Started with `--es spike photo-sort`; results in logcat, tag
 * Brain2. What counts in the app is meal or not: a document and anything else are both kept as a note.
 */
class PhotoSortBench(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        for (side in listOf(512, 384)) run(side)
        // The app's own path, as Ask's camera calls it.
        val files = context.getExternalFilesDir("photo-sort")?.listFiles()?.filter { it.extension in setOf("jpg", "png") }.orEmpty()
        val ok = files.count { f ->
            val want = when { f.name.startsWith("food") -> app.brain2.capture.PhotoSort.Kind.MEAL; f.name.startsWith("doc") -> app.brain2.capture.PhotoSort.Kind.DOCUMENT
                else -> app.brain2.capture.PhotoSort.Kind.OTHER }
            app.brain2.capture.PhotoSort.kind(context, f) == want
        }
        log("[photos] PhotoSort.kind, as Ask's camera calls it: $ok/${files.size}")
        log("[photos] done")
    }

    private suspend fun run(side: Int) {
        val d1 = AppGraph.get(context).ai.decider
        val files = context.getExternalFilesDir("photo-sort")?.listFiles()?.filter { it.extension in setOf("jpg", "png") }?.sortedBy { it.name }.orEmpty()
        log("[photos] ${files.size} photos · d1 sees pictures: ${d1.seesPictures()} · photos sent at $side px")
        var d1Meal = 0; var d1Kind = 0; val d1Ms = mutableListOf<Long>()
        for (f in files) {
            val want = when { f.name.startsWith("food") -> "meal"; f.name.startsWith("doc") -> "document"; else -> "other" }
            val bmp = OcrWorker.loadBitmap(f, 768)
            val t = SystemClock.elapsedRealtime()
            val probs = runCatching { d1.chooseAbout(bmp, PhotoKinds.D1_QUESTION, PhotoKinds.D1_OPTIONS, side) }.getOrElse { log("  [photos] d1 failed: ${it.message}"); emptyMap() }
            d1Ms += SystemClock.elapsedRealtime() - t
            val byD1 = probs.maxByOrNull { it.value }?.key ?: "-"
            if ((byD1 == "meal") == (want == "meal")) d1Meal++
            if (byD1 == want) d1Kind++
            log("  [photos] ${f.name}: want $want · d1 $byD1 ${probs.entries.joinToString { "${it.key} %.2f".format(it.value) }} · ${d1Ms.last()} ms")
        }
        val n = files.size
        log("[photos] $side px · meal or not: d1 $d1Meal/$n · meal/document/other $d1Kind/$n · median ${d1Ms.sorted().getOrNull(n / 2)} ms")
    }
}
