package app.brain2.pipeline

import app.brain2.ai.Prompts
import app.brain2.data.Job
import app.brain2.data.Brain2Database
import app.brain2.data.Note
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.security.MessageDigest

/**
 * Durable job queue over the Job table (R3, design.md §5.4). Jobs survive process death; a unique
 * dedupe key (kind + note + content hash + version) makes enqueueing idempotent.
 */
class JobQueue(private val db: Brain2Database) {

    private val _wake = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Emits a job kind whenever new work of that kind is enqueued. */
    val wake: SharedFlow<String> = _wake

    /** Queues extraction for a note whose text is ready (text/shared, or voice after transcription). */
    suspend fun enqueueExtract(note: Note) {
        val key = "${Job.Kind.EXTRACT}:${note.id}:${sha256(note.text)}:${Prompts.EXTRACT_VERSION}"
        db.jobs().insert(Job(noteId = note.id, kind = Job.Kind.EXTRACT, dedupeKey = key, updatedAt = now()))
        db.notes().setStatus(note.id, Note.Status.QUEUED)
        _wake.tryEmit(Job.Kind.EXTRACT)
    }

    /** Queued inside the extraction transaction so embedding can never be lost between the two steps. */
    suspend fun enqueueEmbed(noteId: Long, text: String, modelId: String) {
        val key = "${Job.Kind.EMBED}:$noteId:${sha256(text)}:$modelId"
        db.jobs().insert(Job(noteId = noteId, kind = Job.Kind.EMBED, dedupeKey = key, updatedAt = now()))
    }

    fun notifyEmbed() { _wake.tryEmit(Job.Kind.EMBED) }

    suspend fun next(kind: String): Job? {
        while (true) {
            val j = db.jobs().nextRunnable(listOf(kind), now()) ?: return null
            if (db.jobs().claim(j.id, now()) == 1) return j.copy(state = Job.State.RUNNING, attempts = j.attempts + 1)
        }
    }

    suspend fun earliestPending(kind: String): Long? = db.jobs().earliestPending(listOf(kind))
    suspend fun done(job: Job) = db.jobs().finish(job.id, Job.State.DONE, null, 0, now())
    suspend fun retryAt(job: Job, at: Long, error: String?) = db.jobs().finish(job.id, Job.State.PENDING, error, at, now())
    suspend fun fail(job: Job, error: String) = db.jobs().finish(job.id, Job.State.FAILED, error, 0, now())

    /** Called once at start-up (R3.2). */
    suspend fun recover(): Int = db.jobs().resetRunning()

    companion object {
        fun now() = System.currentTimeMillis()
        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }
}
