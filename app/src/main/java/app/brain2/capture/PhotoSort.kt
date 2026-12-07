package app.brain2.capture

import android.content.Context
import android.util.Log
import app.brain2.pipeline.OcrWorker
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One camera for everything. d1 looks at the photo on the phone first, with its image part ([PhotoKinds]): a meal goes to
 * the health agent; a receipt, a letter or anything else is kept as a note, and LFM3-Omni reads its text later. A photo
 * taken for a meal by mistake is caught there: LFM3-Omni says it isn't food, and it is kept as a photo instead. Nothing
 * leaves the phone to decide this.
 */
object PhotoSort {
    enum class Kind { MEAL, DOCUMENT, OTHER }

    /**
     * What [file] mainly shows, decided on the phone by d1 (its text is read later, by LFM3-Omni).
     *
     * @return The kind; null when the photo couldn't be read, d1's image part isn't on the phone or d1 failed, so the
     *   user picks instead.
     */
    suspend fun kind(context: Context, file: File): Kind? {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val bmp = withContext(Dispatchers.IO) { runCatching { OcrWorker.loadBitmap(file, 768) }.getOrNull() } ?: return null
        val decider = app.brain2.AppGraph.get(context).ai.decider
        if (!decider.seesPictures()) return null
        val kind = runCatching { decider.chooseAbout(bmp, PhotoKinds.D1_QUESTION, PhotoKinds.D1_OPTIONS) }
            .onFailure { Log.w("Brain2Photo", "d1 couldn't look: ${it.message}") }.getOrNull()?.maxByOrNull { it.value }?.key ?: return null
        Log.i("Brain2Photo", "${file.name} → $kind (${android.os.SystemClock.elapsedRealtime() - t0} ms, d1 on the phone)")
        return of(kind)
    }

    fun of(kind: String): Kind = when (kind.trim().lowercase()) { "meal", "food" -> Kind.MEAL; "document" -> Kind.DOCUMENT; else -> Kind.OTHER }

    /** Moves a photo into another private folder (photos/ ↔ food/), so "Delete everything" still finds it. */
    suspend fun moveTo(file: File, dest: File): File = withContext(Dispatchers.IO) {
        if (file.renameTo(dest)) dest else { file.copyTo(dest, overwrite = true); file.delete(); dest }
    }
}
