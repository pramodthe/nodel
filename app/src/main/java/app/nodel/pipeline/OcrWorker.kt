package app.nodel.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.nodel.AppGraph
import app.nodel.core.ai.AiException
import app.nodel.core.ai.AiFailure
import app.nodel.core.data.Job
import app.nodel.core.data.Note
import java.io.File

/**
 * Photo and document notes (R13): LFM3-Omni reads the text in each photo or PDF page on the phone, in WorkManager. The
 * text becomes the note text, then the note joins the normal queue (the language model then reads that text to sort
 * receipts, letters and tickets). Without LFM3-Omni on the phone the notes wait, unread, until it arrives. If its
 * engine isn't running, Android won't start it with Nodel in the background: the notes then wait, untried, and are
 * read when Nodel is next opened (AppGraph starts this worker then).
 */
class OcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val g = AppGraph.get(applicationContext)
        if (!g.ai.omni.isInstalled()) { Log.i(TAG, "LFM3-Omni isn't on the phone: photos and documents wait to be read"); return Result.success() }
        while (true) {
            val job = g.queue.next(Job.Kind.OCR) ?: break
            val note = g.db.notes().get(job.noteId)
            if (note?.mediaPath == null) { g.queue.done(job); continue }
            try {
                val file = File(note.mediaPath)
                // Tables come back with their cells on one line, joined with " | ", which lab reports and medicines are read from.
                val text = (if (note.kind == Note.Kind.DOCUMENT) recognizePdf(applicationContext, file) else recognize(applicationContext, file)).trim()
                g.notes.updateText(note.id, text.ifBlank { "(photo with no readable text)" })
                g.queue.done(job)
                Log.i(TAG, "note ${note.id}: OCR ${text.length} chars")
            } catch (e: AiException) {
                if (e.failure != AiFailure.BACKGROUND_BLOCKED) { retryOrFail(g, job, note, e); continue }
                g.queue.putBack(job, e.message)
                Log.i(TAG, "reading waits for Nodel to be opened: the phone won't start LFM3-Omni in the background")
                break
            } catch (e: Exception) {
                retryOrFail(g, job, note, e)
            }
        }
        return Result.success()
    }

    private suspend fun retryOrFail(g: AppGraph, job: Job, note: Note, e: Exception) {
        Log.e(TAG, "OCR failed for note ${note.id}", e)
        if (job.attempts >= 3) { g.queue.fail(job, e.message ?: "ocr failed"); g.db.notes().setStatus(note.id, Note.Status.FAILED) }
        else g.queue.retryAt(job, ProcessingQueue.now() + 10_000L * job.attempts, e.message)
    }

    companion object {
        const val TAG = "NodelOcr"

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

        /** A PDF, page by page (at most [maxPages]): rendered on the phone, then read by LFM3-Omni. */
        suspend fun recognizePdf(context: Context, file: File, maxPages: Int = 12): String {
            val n = app.nodel.capture.PdfPages.count(file).coerceAtMost(maxPages)
            val pages = mutableListOf<String>()
            for (i in 0 until n) {
                val t = recognize(context, app.nodel.capture.PdfPages.render(file, i)).trim()
                pages += if (n > 1) "Page ${i + 1}\n$t" else t
            }
            return pages.joinToString("\n\n")
        }

        suspend fun recognize(context: Context, file: File): String = recognize(context, loadBitmap(file))

        /**
         * The text in [bitmap], read by LFM3-Omni on the phone: line by line, a table's cells on one line joined with " | ".
         *
         * @return The text; empty if there is none.
         * @throws app.nodel.core.ai.AiException MODEL_UNAVAILABLE if LFM3-Omni isn't on the phone or won't load.
         */
        suspend fun recognize(context: Context, bitmap: Bitmap): String = AppGraph.get(context).ai.omni.readText(bitmap)
    }
}
