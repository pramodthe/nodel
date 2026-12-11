package app.nodel.pipeline

import app.nodel.core.data.Job
import app.nodel.core.data.NodelDatabase
import app.nodel.core.data.Note
import java.security.MessageDigest
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Durable job queue over the Job table. Jobs survive process death; a unique
 * dedupe key (kind + note + content hash + version) makes enqueueing idempotent.
 */
class ProcessingQueue(private val db: NodelDatabase) {

    private val _wake = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Emits a job kind whenever new work of that kind is enqueued. */
    val wake: SharedFlow<String> = _wake

    /** Called with every note whose text is ready, after it is queued: memory saves it too. Failures are the callee's to handle. */
    @Volatile var onNoteReady: (suspend (Note) -> Unit)? = null

    /** Wakes whoever waits on [wake] for [kind], e.g. "memory". */
    fun notify(kind: String) { _wake.tryEmit(kind) }

    /** Queues extraction for a note whose text is ready (text/shared, or voice after transcription). */
    suspend fun enqueueExtract(note: Note) {
        val key = "${Job.Kind.EXTRACT}:${note.id}:${sha256(note.text)}"
        // The status first: the drainer can claim and finish the job the moment it is inserted, and a "queued" written
        // after that left an edited note "Organising" for good.
        db.notes().setStatus(note.id, Note.Status.QUEUED)
        val inserted = db.jobs().insert(Job(noteId = note.id, kind = Job.Kind.EXTRACT, dedupeKey = key, updatedAt = now()))
        if (inserted == -1L && doneBefore(note.id, key)) db.notes().setStatus(note.id, Note.Status.PROCESSED)
        _wake.tryEmit(Job.Kind.EXTRACT)
        onNoteReady?.invoke(note)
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
    /** Puts [job] back as if it hadn't been tried, e.g. when Android wouldn't start the model it needs. */
    suspend fun putBack(job: Job, error: String?) = db.jobs().release(job.id, error, now())

    /**
     * Called once at start-up: jobs cut off mid-run run again, and a note left "queued" though its text was processed
     * (by the race [enqueueExtract] now avoids) is marked processed.
     *
     * @return How many jobs run again.
     */
    suspend fun recover(): Int {
        db.notes().withStatus(Note.Status.QUEUED).forEach { n ->
            if (doneBefore(n.id, "${Job.Kind.EXTRACT}:${n.id}:${sha256(n.text)}")) db.notes().setStatus(n.id, Note.Status.PROCESSED)
        }
        return db.jobs().resetRunning()
    }

    // True if this note's extraction job with this key (its text's) is done.
    private suspend fun doneBefore(noteId: Long, key: String) =
        db.jobs().forNote(noteId).any { it.dedupeKey == key && it.state == Job.State.DONE }

    companion object {
        fun now() = System.currentTimeMillis()
        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }
}
