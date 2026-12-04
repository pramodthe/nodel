package app.brain2.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.brain2.AppGraph
import app.brain2.core.data.Job
import app.brain2.core.data.Note
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Photo notes (R13): ML Kit Text Recognition v2 (bundled, in-process) runs in WorkManager — no AICore
 * restriction. The OCR text becomes the note text, then the note joins the normal extraction queue
 * (the phone's model then reads that text to structure receipts).
 */
class OcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val g = AppGraph.get(applicationContext)
        while (true) {
            val job = g.queue.next(Job.Kind.OCR) ?: break
            val note = g.db.notes().get(job.noteId)
            if (note?.mediaPath == null) { g.queue.done(job); continue }
            try {
                val file = File(note.mediaPath)
                val rows = StringBuilder()
                val text = (if (note.kind == Note.Kind.DOCUMENT) recognizePdf(applicationContext, file, rows = rows) else recognize(applicationContext, file, rows)).trim()
                // The same text rebuilt as table rows (left to right, top to bottom), beside the file: lab reports are read from it.
                runCatching { File(file.path + ".rows.txt").writeText(rows.toString()) }
                g.notes.updateText(note.id, text.ifBlank { "(photo with no readable text)" })
                g.queue.done(job)
                Log.i(TAG, "note ${note.id}: OCR ${text.length} chars")
            } catch (e: Exception) {
                Log.e(TAG, "OCR failed for note ${note.id}", e)
                if (job.attempts >= 3) { g.queue.fail(job, e.message ?: "ocr failed"); g.db.notes().setStatus(note.id, Note.Status.FAILED) }
                else g.queue.retryAt(job, ProcessingQueue.now() + 10_000L * job.attempts, e.message)
            }
        }
        return Result.success()
    }

    companion object {
        const val TAG = "Brain2Ocr"

        fun kick(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork(
            "ocr", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<OcrWorker>().build())

        /** Decodes with downsampling so the longest side is ≤ [maxSide] px. */
        fun loadBitmap(file: File, maxSide: Int = 1600): Bitmap {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            // Halve only while the result stays at least [maxSide]: small print on a lab report or receipt needs the pixels
            // (halving "until under 1,600" turned a 1,700 px page into 850 px and lost the text).
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("cannot decode ${file.name}")
            // A see-through image (a screenshot or a PNG from a patient portal) reads as black text on black: put it on white.
            if (!bmp.hasAlpha()) return bmp
            val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
            bmp.recycle()
            return flat
        }

        /** A PDF, page by page (at most [maxPages]): rendered on the phone, then read with the same on-device OCR. */
        suspend fun recognizePdf(context: Context, file: File, maxPages: Int = 12, rows: StringBuilder? = null): String {
            val n = app.brain2.capture.PdfPages.count(file).coerceAtMost(maxPages)
            val pages = mutableListOf<String>()
            for (i in 0 until n) {
                val t = recognize(context, app.brain2.capture.PdfPages.render(file, i), rows).trim()
                pages += if (n > 1) "Page ${i + 1}\n$t" else t
            }
            return pages.joinToString("\n\n")
        }

        suspend fun recognize(context: Context, file: File, rows: StringBuilder? = null): String = recognize(context, loadBitmap(file), rows)

        /**
         * The text in [bitmap], in ML Kit's block order. When [rows] is given, the same lines are also appended to it
         * regrouped into visual rows (lines whose middles sit on the same height, left to right, joined with " | "),
         * so a table's columns stay on one row: "TSH | 6.8 | mIU/L | 0.40 - 4.00".
         */
        suspend fun recognize(context: Context, bitmap: Bitmap, rows: StringBuilder? = null): String {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                return suspendCancellableCoroutine { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { r ->
                            if (rows != null) {
                                val lines = r.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { it to l.text } }
                                rows.append(app.brain2.health.LabParser.rows(lines.map { (b, t) -> app.brain2.health.LabParser.Box(b.left, b.top, b.right, b.bottom, t) }))
                                rows.append("\n")
                            }
                            cont.resume(r.text)
                        }
                        .addOnFailureListener { cont.resumeWithException(it) }
                }
            } finally { recognizer.close() }
        }
    }
}
