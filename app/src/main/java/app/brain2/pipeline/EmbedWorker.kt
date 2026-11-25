package app.brain2.pipeline

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.brain2.AppGraph
import app.brain2.data.Chunk
import app.brain2.data.Embedding
import app.brain2.data.Job
import app.brain2.extract.Chunker
import app.brain2.retrieval.GemmaEmbedder

/**
 * Embeds note chunks and fact summaries (design.md §5.2). Runs in WorkManager — MediaPipe is
 * in-process, so it has no foreground restriction. Without a model the app stays in
 * keyword + graph mode (R6.5) and jobs wait until the model is installed.
 */
class EmbedWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val g = AppGraph.get(applicationContext)
        val db = g.db
        if (!g.embedder.isAvailable()) {
            // Chunks are plain text and keyword search scores them, so they shouldn't wait for a model: without chunks a
            // note is only findable through its fact summaries ("Bought a desk lamp" hides the shop the note names).
            val n = chunkWithoutModel(db)
            Log.i(TAG, "no embedding model; keyword + graph mode ($n notes chunked, embed jobs wait for a model)")
            return Result.success()
        }
        while (true) {
            val job = g.queue.next(Job.Kind.EMBED) ?: break
            try {
                val note = db.notes().get(job.noteId)
                if (note == null || note.trashedAt != null) { g.queue.done(job); continue }
                val pieces = Chunker.chunk(note.text, maxChars = 1_200)
                val chunkVecs = pieces.map { g.embedder.embedDocument(it.text) }
                val facts = db.graph().factsForNoteOnce(note.id)
                val factVecs = facts.map { it.id to g.embedder.embedDocument(it.summary) }
                db.withTransaction {
                    db.chunks().deleteForNote(note.id)
                    val ids = db.chunks().insertAll(pieces.map { Chunk(noteId = note.id, idx = it.idx, text = it.text, start = it.start, end = it.end) })
                    ids.zip(chunkVecs).forEach { (id, v) -> db.embeddings().upsert(emb(Embedding.Owner.CHUNK, id, g.embedder.modelId, v)) }
                    factVecs.forEach { (id, v) -> db.embeddings().upsert(emb(Embedding.Owner.FACT, id, g.embedder.modelId, v)) }
                    db.graph().deleteOrphanEmbeddings()
                    g.queue.done(job)
                }
                Log.i(TAG, "note ${note.id}: ${pieces.size} chunks + ${facts.size} facts embedded")
            } catch (e: Exception) {
                Log.e(TAG, "embed failed for note ${job.noteId}", e)
                if (job.attempts >= 3) g.queue.fail(job, "${e.javaClass.simpleName}: ${e.message}")
                else g.queue.retryAt(job, JobQueue.now() + 30_000L * job.attempts, e.message)
            }
        }
        return Result.success()
    }

    /** (Re)writes the chunks of every live note whose chunks don't match its text; returns how many changed. */
    private suspend fun chunkWithoutModel(db: app.brain2.data.Brain2Database): Int {
        var changed = 0
        for (note in db.retrieval().liveNotes()) {
            val pieces = Chunker.chunk(note.text, maxChars = 1_200)
            if (db.chunks().forNote(note.id).map { it.text } == pieces.map { it.text }) continue
            db.withTransaction {
                db.chunks().deleteForNote(note.id)
                db.chunks().insertAll(pieces.map { Chunk(noteId = note.id, idx = it.idx, text = it.text, start = it.start, end = it.end) })
                db.graph().deleteOrphanEmbeddings()
            }
            changed++
        }
        return changed
    }

    private fun emb(kind: String, id: Long, model: String, v: FloatArray) =
        Embedding(ownerKind = kind, ownerId = id, modelId = model, dims = v.size, vector = GemmaEmbedder.toBytes(v))

    companion object {
        const val TAG = "Brain2Embed"
        fun kick(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "embed", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<EmbedWorker>().build())
        }
    }
}
