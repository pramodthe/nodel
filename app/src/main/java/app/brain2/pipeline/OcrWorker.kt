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
import app.brain2.data.Job
import app.brain2.data.Note
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Photo notes (R13): ML Kit Text Recognition v2 (bundled, in-process) runs in WorkManager. The OCR text becomes the
 * note text, then the note joins the normal extraction queue (where the on-device model structures receipts from it).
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
                val text = (if (note.kind == Note.Kind.DOCUMENT) recognizePdf(applicationContext, file) else recognize(applicationContext, file)).trim()
                g.notes.updateText(note.id, text.ifBlank { "(photo with no readable text)" })
                g.queue.done(job)
                Log.i(TAG, "note ${note.id}: OCR ${text.length} chars")
            } catch (e: Exception) {
                Log.e(TAG, "OCR failed for note ${note.id}", e)
                if (job.attempts >= 3) { g.queue.fail(job, e.message ?: "ocr failed"); g.db.notes().setStatus(note.id, Note.Status.FAILED) }
                else g.queue.retryAt(job, JobQueue.now() + 10_000L * job.attempts, e.message)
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
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("cannot decode ${file.name}")
        }

        /** A PDF, page by page (at most [maxPages]): rendered on the phone, then read with the same on-device OCR. */
        suspend fun recognizePdf(context: Context, file: File, maxPages: Int = 12): String {
            val n = app.brain2.capture.PdfPages.count(file).coerceAtMost(maxPages)
            val pages = mutableListOf<String>()
            for (i in 0 until n) {
                val t = recognize(context, app.brain2.capture.PdfPages.render(file, i)).trim()
                pages += if (n > 1) "Page ${i + 1}\n$t" else t
            }
            return pages.joinToString("\n\n")
        }

        suspend fun recognize(context: Context, file: File): String = recognize(context, loadBitmap(file))

        suspend fun recognize(context: Context, bitmap: Bitmap): String {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                return suspendCancellableCoroutine { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { cont.resume(it.text) }
                        .addOnFailureListener { cont.resumeWithException(it) }
                }
            } finally { recognizer.close() }
        }
    }
}
