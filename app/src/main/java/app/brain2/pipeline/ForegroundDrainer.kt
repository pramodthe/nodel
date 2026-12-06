package app.brain2.pipeline

import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiFailure
import app.brain2.core.data.Job
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.Note
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DrainerStatus(
    val running: Boolean = false,
    val currentNoteId: Long? = null,
    val pausedUntil: Long? = null,
    val lastError: String? = null,
)

/**
 * Finishes each new note and drives memory's fact extraction, only while the app is in the foreground (background
 * learning is SourceLearnWorker's).
 * A photo or document is typed and captioned here; then the note is embedded and marked organised, and memory
 * extracts its facts one message at a time. One job at a time; backoff when the model is busy.
 */
class ForegroundDrainer(
    private val ai: app.brain2.core.ai.AiClient,
    private val photoNoteChanged: suspend (Long, String) -> Unit,
    private val db: Brain2Database,
    private val queue: ProcessingQueue,
    private val embedModelId: () -> String,
    private val scope: CoroutineScope,
    /**
     * Memory's extraction, one message per call, run when no note is waiting for Brain2's own extraction. Returns 0 if
     * it handled a message, else when the next one is due (epoch ms; Long.MAX_VALUE if none).
     */
    private val memoryStep: suspend () -> Long = { Long.MAX_VALUE },
) : DefaultLifecycleObserver {

    private val _status = MutableStateFlow(DrainerStatus())
    val status: StateFlow<DrainerStatus> = _status
    @Volatile private var loop: kotlinx.coroutines.Job? = null
    /** ErrorCode 9 means "busy" *or* "out of quota"; several in a row across jobs is treated as quota. */
    private var consecutiveBusy = 0
    @Volatile private var pausedUntil = 0L
    private var pauses = 0

    /** Whether the drainer is working through the queue now, i.e. Nodel is in the foreground. */
    val running: Boolean get() = loop?.isActive == true

    override fun onStart(owner: LifecycleOwner) {
        if (loop?.isActive == true) return
        loop = scope.launch { drain() }
    }

    override fun onStop(owner: LifecycleOwner) {
        loop?.cancel(); loop = null
        _status.value = _status.value.copy(running = false, currentNoteId = null)
    }

    private suspend fun drain() {
        while (scope.isActive) {
            val pause = pausedUntil - ProcessingQueue.now()
            if (pause > 0) { kotlinx.coroutines.delay(pause); consecutiveBusy = 0; _status.value = DrainerStatus(); continue }
            val job = queue.next(Job.Kind.EXTRACT)
            if (job == null) {
                val memoryDue = try { memoryStep() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    Log.w(TAG, "memory step failed", e); Long.MAX_VALUE
                }
                if (memoryDue == 0L) continue
                _status.value = _status.value.copy(running = false, currentNoteId = null)
                val extractWait = queue.earliestPending(Job.Kind.EXTRACT)?.let { it - ProcessingQueue.now() } ?: 60_000
                val wait = minOf(extractWait, memoryDue - ProcessingQueue.now()).coerceIn(500, 60_000)
                withTimeoutOrNull(wait) { queue.wake.filter { it == Job.Kind.EXTRACT || it == MEMORY_WAKE }.first() }
                continue
            }
            process(job)
        }
    }

    private suspend fun process(job: Job) {
        val note = db.notes().get(job.noteId)
        if (note == null || note.trashedAt != null) { queue.done(job); return }
        _status.value = DrainerStatus(running = true, currentNoteId = note.id)
        db.notes().setStatus(note.id, Note.Status.PROCESSING)
        try {
            structurePhoto(note, job)?.let { return }   // photo text changed → a new extract job was queued for it
            // Facts are no longer extracted here: memory extracts them from the saved note (see SourceSync), so this
            // job only has to finish the note: make it searchable by meaning and mark it organised.
            queue.done(job)
            queue.enqueueEmbed(note.id, note.text, embedModelId())
            db.notes().setStatus(note.id, Note.Status.PROCESSED)
            queue.notifyEmbed()
            consecutiveBusy = 0; pauses = 0
            _status.value = DrainerStatus()
        } catch (e: CancellationException) {
            // App went to background mid-call: put the job back untouched (no attempt penalty).
            withContext(NonCancellable) {
                db.jobs().finish(job.id, Job.State.PENDING, "interrupted", 0, ProcessingQueue.now())
                db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
            throw e
        } catch (e: AiException) {
            handleFailure(job, note, e.failure, e.message ?: e.failure.name)
        } catch (e: Exception) {
            Log.e(TAG, "extract failed for note ${note.id}", e)
            handleFailure(job, note, AiFailure.OTHER, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Photos and documents (R13.3): what it *is* and its key details, read on the phone. Rules on the recognised text
     * guess the type (receipt, medical, ticket…); the phone's model reads the text (first pages of a PDF) and
     * fills in the merchant, total, date, any appointment and a caption. The result is stored as a NoteDoc (typed
     * retrieval filters on it) and a caption line is appended so the item is findable by meaning and by keywords.
     * Returns non-null when the note text changed (a new extract job was queued).
     */
    private suspend fun structurePhoto(note: Note, job: Job): Unit? {
        val isDoc = note.kind == Note.Kind.DOCUMENT
        if ((note.kind != Note.Kind.PHOTO && !isDoc) || note.mediaPath == null) return null
        if (note.text.contains(PHOTO_MARK) || note.text.contains(DOC_MARK)) return null
        val file = java.io.File(note.mediaPath)
        val pages = if (isDoc) runCatching { app.brain2.capture.PdfPages.count(file) }.getOrDefault(1) else 1
        val bmp = if (isDoc) app.brain2.capture.PdfPages.render(file, 0, 1024) else OcrWorker.loadBitmap(file, maxSide = 1024)
        val guess = app.brain2.pipeline.DocReader.guess(note.text)
        // Nano can refuse a harmless document (ErrorCode 11): the rules still give a type, a date and any appointment.
        val r = try { ai.docFields(note.text, bmp).value } catch (e: app.brain2.core.ai.AiException) {
            if (e.failure == AiFailure.POLICY || e.failure == AiFailure.OTHER) null else throw e
        }
        fun ok(v: String?) = v?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
        val type = app.brain2.pipeline.DocReader.decide(guess, r?.type, ok(r?.caption))
        val docDate = ok(r?.date)?.takeIf { runCatching { java.time.LocalDate.parse(it) }.isSuccess } ?: app.brain2.pipeline.DocReader.printedDate(note.text)
        val base = docDate?.let { java.time.LocalDate.parse(it) } ?: java.time.LocalDate.parse(note.noteDate)
        val appt = app.brain2.pipeline.DocReader.appointment(note.text, base) ?: ok(r?.appointment)?.let { app.brain2.pipeline.DocReader.appointment(it, base) }
        val merchant = app.brain2.pipeline.DocReader.merchant(r?.merchant)
        val title = app.brain2.pipeline.DocReader.title(type, ok(r?.caption), merchant, note.text)
        val total = app.brain2.pipeline.DocReader.total(note.text) ?: ok(r?.total)
        db.docs().upsert(app.brain2.core.data.NoteDoc(note.id, type, title, docDate, merchant, total,
            appt?.at?.toString(), appt?.what, pages, System.currentTimeMillis()))
        val line = buildString {
            append(if (isDoc) DOC_MARK else PHOTO_MARK).append(title.trimEnd('.'))
            listOfNotNull(merchant?.takeIf { !title.contains(it, true) }, total, docDate).takeIf { it.isNotEmpty() }
                ?.let { append(" — ").append(it.joinToString(", ")) }
            append('.')
        }
        Log.i(TAG, "note ${note.id} ${note.kind}: type=$type (rules ${guess.type}/${guess.score}${if (guess.confident) "!" else ""}, nano ${r?.type}) " +
            "date=$docDate appt=${appt?.at} title=\"$title\"")
        queue.done(job)
        photoNoteChanged(note.id, note.text.trimEnd() + "\n\n" + line)
        return Unit
    }


    private suspend fun handleFailure(job: Job, note: Note, failure: AiFailure, msg: String) {
        val now = ProcessingQueue.now()
        Log.w(TAG, "note ${note.id} attempt ${job.attempts}: $failure $msg")
        when (failure) {
            AiFailure.BUSY, AiFailure.POLICY -> {
                if (failure == AiFailure.BUSY && ++consecutiveBusy >= BUSY_AS_QUOTA) {
                    // ErrorCode 9 behaves like a burst rate limit on the reference device: escalate 2 → 4 → 8 → 15 min.
                    val pauseMs = (BUSY_PAUSE_MS shl pauses.coerceAtMost(3)).coerceAtMost(QUOTA_PAUSE_MS); pauses++
                    pausedUntil = now + pauseMs
                    queue.retryAt(job, pausedUntil, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
                    _status.value = DrainerStatus(pausedUntil = pausedUntil, lastError = "On-device AI is resting — Nodel will continue automatically")
                    Log.w(TAG, "$consecutiveBusy consecutive BUSY → pausing model jobs for ${pauseMs / 60_000} min")
                    return
                }
                val backoff = (2_000L shl (job.attempts - 1).coerceIn(0, 5)).coerceAtMost(60_000)
                if (failure == AiFailure.POLICY && job.attempts >= MAX_ATTEMPTS) {
                    // A photo or document Nano won't extract facts from (it can refuse medical wording) is still kept, typed and
                    // findable: mark it organised, not failed — retrying a policy refusal doesn't change it.
                    if (note.kind in setOf(Note.Kind.PHOTO, Note.Kind.DOCUMENT) && db.docs().get(note.id) != null) {
                        queue.fail(job, msg); db.notes().setStatus(note.id, Note.Status.PROCESSED)
                        queue.enqueueEmbed(note.id, note.text, embedModelId())
                        Log.w(TAG, "note ${note.id}: the phone's model declined fact extraction; the document stays typed and findable")
                        return
                    }
                    return fail(job, note, msg)
                }
                queue.retryAt(job, now + backoff, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
            AiFailure.QUOTA -> {
                queue.retryAt(job, now + QUOTA_PAUSE_MS, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
                _status.value = DrainerStatus(pausedUntil = now + QUOTA_PAUSE_MS, lastError = "On-device AI is resting (battery quota)")
            }
            AiFailure.BACKGROUND_BLOCKED -> {
                db.jobs().finish(job.id, Job.State.PENDING, msg, now + 1_000, now); db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
            AiFailure.MODEL_UNAVAILABLE -> {
                queue.retryAt(job, now + 5 * 60_000, msg); db.notes().setStatus(note.id, Note.Status.PENDING_MODEL)
                _status.value = DrainerStatus(lastError = "On-device model not ready")
            }
            AiFailure.OTHER -> if (job.attempts >= MAX_ATTEMPTS) fail(job, note, msg) else {
                queue.retryAt(job, now + 5_000L * job.attempts, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
            }
        }
    }

    private suspend fun fail(job: Job, note: Note, msg: String) {
        queue.fail(job, msg); db.notes().setStatus(note.id, Note.Status.FAILED)
        _status.value = DrainerStatus(lastError = msg.take(120))
    }

    companion object {
        const val TAG = "Brain2Pipeline"
        /** The [ProcessingQueue.wake] kind for new memory extraction work. */
        const val MEMORY_WAKE = "memory"
        const val PHOTO_MARK = "📷 "
        const val DOC_MARK = "📄 "
        const val MAX_ATTEMPTS = 3
        const val QUOTA_PAUSE_MS = 15 * 60_000L
        const val BUSY_AS_QUOTA = 3
        const val BUSY_PAUSE_MS = 2 * 60_000L
    }
}
