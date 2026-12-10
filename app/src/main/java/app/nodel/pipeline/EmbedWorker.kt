package app.nodel.pipeline

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.nodel.AppGraph
import app.nodel.core.ai.AiException
import app.nodel.core.ai.AiFailure
import app.nodel.core.data.Chunk
import app.nodel.core.data.Embedding
import app.nodel.core.data.Job
import app.nodel.pipeline.Chunker
import app.nodel.core.ai.Vectors

/**
 * Embeds note pieces with LFM2.5-Embedding, in WorkManager. Without the model the app stays in keyword + graph mode
 * and jobs wait until it is installed. If the model's engine isn't running, Android won't start it with Nodel in the
 * background: the jobs then wait, untried, and run when Nodel is next opened (AppGraph starts this worker then).
 */
class EmbedWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val g = AppGraph.get(applicationContext)
        val db = g.db
        if (!g.embedder.isAvailable()) { Log.i(TAG, "no embedding model; keyword + graph mode"); return Result.success() }
        while (true) {
            val job = g.queue.next(Job.Kind.EMBED) ?: break
            try {
                val note = db.notes().get(job.noteId)
                if (note == null || note.trashedAt != null) { g.queue.done(job); continue }
                val pieces = Chunker.chunk(note.text, maxChars = 1_200)
                val chunkVecs = pieces.map { g.embedder.embedDocument(it.text) }
                db.withTransaction {
                    db.chunks().deleteForNote(note.id)
                    val ids = db.chunks().insertAll(pieces.map { Chunk(noteId = note.id, idx = it.idx, text = it.text, start = it.start, end = it.end) })
                    ids.zip(chunkVecs).forEach { (id, v) -> db.embeddings().upsert(emb(Embedding.Owner.CHUNK, id, g.embedder.modelId, v)) }
                    db.embeddings().deleteOrphans()
                    g.queue.done(job)
                }
                Log.i(TAG, "note ${note.id}: ${pieces.size} pieces embedded")
            } catch (e: AiException) {
                if (e.failure != AiFailure.BACKGROUND_BLOCKED) { retryOrFail(g, job, e); continue }
                g.queue.putBack(job, e.message)
                Log.i(TAG, "embedding waits for Nodel to be opened: the phone won't start the model in the background")
                break
            } catch (e: Exception) {
                retryOrFail(g, job, e)
            }
        }
        return Result.success()
    }

    private suspend fun retryOrFail(g: AppGraph, job: Job, e: Exception) {
        Log.e(TAG, "embed failed for note ${job.noteId}", e)
        if (job.attempts >= 3) g.queue.fail(job, "${e.javaClass.simpleName}: ${e.message}")
        else g.queue.retryAt(job, ProcessingQueue.now() + 30_000L * job.attempts, e.message)
    }

    private fun emb(kind: String, id: Long, model: String, v: FloatArray) =
        Embedding(ownerKind = kind, ownerId = id, modelId = model, dims = v.size, vector = Vectors.toBytes(v))

    companion object {
        const val TAG = "NodelEmbed"
        fun kick(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "embed", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<EmbedWorker>().build())
        }
    }
}
