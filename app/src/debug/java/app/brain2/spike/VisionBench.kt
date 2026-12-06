package app.brain2.spike

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import app.brain2.AppGraph
import app.brain2.core.ai.AiException
import app.brain2.health.foodPhoto
import java.io.File

/**
 * Debug builds only: meal photos read by the meal-photo model (LFM3-VL-2B), with the language model loaded beside it, as
 * when Nodel is open.
 *
 * Reads every `*.jpg` in the app's external `files/vision/` folder (push them first; the file name, minus `food-` and
 * the extension, is the dish it shows, e.g. `food-Sushi_platter.jpg`), plus two pictures drawn here that are not food
 * (a shop receipt and a blank wall). For each it logs the dish the model names, its kcal and items, whether it called
 * the picture food, and how long it took; then how many dishes it named right (a word of the file name in its answer)
 * and how many non-food pictures it called food. Started with `--es spike vision`; results in logcat, tag Brain2. The
 * kcal are logged, not scored: there is no right number for a stock photo.
 */
class VisionBench(private val context: Context, private val log: (String) -> Unit) {
    /** Words that count as naming a photo's dish, when the file name's own words aren't what a person would say. */
    private val alsoRight = mapOf(
        "Oatmeal" to listOf("oat", "porridge", "grain", "cereal", "muesli", "granola"),
        "Eq_it_na_pizza_margherita_sep2005_sml" to listOf("pizza"),
        "Hamburger__black_bg_" to listOf("burger"),
        "Spaghetti_bolognese__hozinja_" to listOf("spaghetti", "pasta", "bolognese"),
        "Fried_egg__sunny_side_up" to listOf("egg"),
        "Salad_platter" to listOf("salad"),
        "Sushi_platter" to listOf("sushi"),
    )

    suspend fun run() {
        val graph = AppGraph.get(context)
        val ai = graph.ai
        if (!ai.vision.isInstalled()) { log("[vision] the meal-photo model isn't in files/models/ (${ai.vision.modelFile.name})"); return }
        ai.warmUp()
        val dir = context.getExternalFilesDir("vision")
        val photos = dir?.listFiles { f -> f.name.endsWith(".jpg") }?.sortedBy { it.name }.orEmpty()
        log("[vision] ${photos.size} photos in ${dir?.path}")
        var named = 0; var food = 0; var calledFood = 0; var failed = 0; val times = mutableListOf<Long>()
        val load0 = SystemClock.elapsedRealtime()
        for ((i, f) in photos.withIndex()) {
            val key = f.name.removePrefix("food-").removeSuffix(".jpg")
            val bmp = BitmapFactory.decodeFile(f.path) ?: continue
            val words = alsoRight[key] ?: key.lowercase().split('_').filter { it.length > 3 }
            food++
            val t0 = SystemClock.elapsedRealtime()
            try {
                val r = ai.foodPhoto(bmp, null).value
                val ms = SystemClock.elapsedRealtime() - t0
                if (i == 0) log("  [vision] first photo, engine start included: ${SystemClock.elapsedRealtime() - load0} ms") else times += ms
                val said = (r.dish + " " + r.items.joinToString(" ") { it.name }).lowercase()
                val ok = r.isFood && words.any { it in said }
                if (ok) named++
                log("  [vision] ${if (ok) "✓" else "✗"} $key → \"${r.dish}\" ${r.kcal} kcal (${r.kcalLow}-${r.kcalHigh}) · " +
                    "${r.items.joinToString { "${it.name} ${it.portion}" }.take(160)} · food=${r.isFood} · $ms ms")
            } catch (e: AiException) {
                failed++
                log("  [vision] FAILED $key: ${e.failure} ${e.cause?.message?.take(160)}")
            }
        }
        for ((name, bmp) in listOf("receipt" to receipt(), "wall" to wall())) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val r = ai.foodPhoto(bmp, null).value
                if (r.isFood) calledFood++
                log("  [vision] not food: $name → food=${r.isFood} \"${r.dish}\" ${r.kcal} kcal · ${SystemClock.elapsedRealtime() - t0} ms")
            } catch (e: AiException) {
                failed++
                log("  [vision] FAILED $name: ${e.failure} ${e.cause?.message?.take(160)}")
            }
        }
        val p50 = times.sorted().getOrNull(times.size / 2) ?: 0
        log("[vision] dishes named $named/$food · non-food called food $calledFood/2 · failed $failed · per photo p50 $p50 ms (engine warm)")
    }

    private fun receipt(): Bitmap {
        val b = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(Color.WHITE)
        val p = Paint().apply { color = Color.BLACK; textSize = 30f; isAntiAlias = true }
        listOf("CORNER SHOP", "12 Market St", "", "Milk 1L        1.15", "Bread          1.40", "Batteries AA   4.99",
            "", "TOTAL          7.54", "CARD           7.54", "Thank you").forEachIndexed { i, s -> c.drawText(s, 60f, 90f + i * 55f, p) }
        return b
    }

    private fun wall(): Bitmap {
        val b = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        Canvas(b).drawColor(Color.rgb(205, 200, 190))
        return b
    }
}
