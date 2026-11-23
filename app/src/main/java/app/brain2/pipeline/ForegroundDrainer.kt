package app.brain2.pipeline

import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.brain2.ai.AiException
import app.brain2.ai.AiFailure
import app.brain2.data.Job
import app.brain2.data.Brain2Database
import app.brain2.data.Note
import app.brain2.extract.ExtractionWriter
import app.brain2.extract.Extractor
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
 * Runs the on-device model's extraction jobs while the app is in the foreground (design.md §5.3), one at a time.
 * Heat-aware: the NPU is the phone's hardest-working part during extraction, so before each job the drainer reads
 * Android's thermal status and headroom; when the phone is warm it pauses (and says so) until it has cooled, and
 * when it is only slightly warm it leaves a short gap between notes. Exponential backoff on BUSY.
 */
class ForegroundDrainer(
    private val ai: app.brain2.ai.AiClient,
    private val photoNoteChanged: suspend (Long, String) -> Unit,
    private val db: Brain2Database,
    private val queue: JobQueue,
    private val extractor: Extractor,
    private val writer: ExtractionWriter,
    private val embedModelId: () -> String,
    private val scope: CoroutineScope,
    /** Mirrors a freshly written note into the context graph. */
    private val onNoteWritten: suspend (Long) -> Unit = {},
    /** The phone's thermal state, read before each job (null when unavailable, e.g. in tests). */
    private val thermal: () -> Thermal? = { null },
) : DefaultLifecycleObserver {

    /** [status] is PowerManager.THERMAL_STATUS_*; [headroom] is the forecast fraction of the throttling limit (1.0 = throttling). */
    data class Thermal(val status: Int, val headroom: Float)

    private val _status = MutableStateFlow(DrainerStatus())
    val status: StateFlow<DrainerStatus> = _status
    private var loop: kotlinx.coroutines.Job? = null
    /** BUSY several times in a row across jobs is treated as a longer pause. */
    private var consecutiveBusy = 0
    @Volatile private var pausedUntil = 0L
    private var pauses = 0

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
            val pause = pausedUntil - JobQueue.now()
            if (pause > 0) { kotlinx.coroutines.delay(pause); consecutiveBusy = 0; _status.value = DrainerStatus(); continue }
            val t = thermal()
            if (t != null && (t.status >= HOT_STATUS || t.headroom >= HOT_HEADROOM)) {
                Log.i(TAG, "phone is warm (status ${t.status}, headroom ${"%.2f".format(t.headroom)}) — pausing ${COOL_DOWN_MS / 1000} s")
                _status.value = DrainerStatus(pausedUntil = JobQueue.now() + COOL_DOWN_MS, lastError = "Phone is warm — Brain2 pauses organising until it cools")
                kotlinx.coroutines.delay(COOL_DOWN_MS)
                _status.value = DrainerStatus()
                continue   // re-check before the next job
            }
            if (t != null && (t.status >= WARM_STATUS || t.headroom >= WARM_HEADROOM)) kotlinx.coroutines.delay(BREATHER_MS)
            val job = queue.next(Job.Kind.EXTRACT)
            if (job == null) {
                _status.value = _status.value.copy(running = false, currentNoteId = null)
                val wait = queue.earliestPending(Job.Kind.EXTRACT)?.let { (it - JobQueue.now()).coerceIn(500, 60_000) } ?: 60_000
                withTimeoutOrNull(wait) { queue.wake.filter { it == Job.Kind.EXTRACT }.first() }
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
            val out = extractor.run(note.noteDate, note.text)
            val s = writer.write(note.id, note.noteDate, out, note.text) {
                queue.done(job)
                queue.enqueueEmbed(note.id, note.text, embedModelId())
                db.notes().setStatus(note.id, Note.Status.PROCESSED)
            }
            queue.notifyEmbed()
            onNoteWritten(note.id)
            consecutiveBusy = 0; pauses = 0
            Log.i(TAG, "note ${note.id}: ${s.facts} facts (${s.review} review), +${s.newEntities} entities, ${out.latencyMs} ms ${out.source}")
            _status.value = DrainerStatus()
        } catch (e: CancellationException) {
            // App went to background mid-call: put the job back untouched (no attempt penalty).
            withContext(NonCancellable) {
                db.jobs().finish(job.id, Job.State.PENDING, "interrupted", 0, JobQueue.now())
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
     * guess the type (receipt, medical, ticket…); the on-device model sees the text *and* the image (first page of a PDF) and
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
        val guess = app.brain2.extract.DocReader.guess(note.text)
        // the model can fail on a harmless document: the rules still give a type, a date and any appointment.
        val r = try { ai.docFields(note.text, bmp).value } catch (e: app.brain2.ai.AiException) {
            if (e.failure == AiFailure.POLICY || e.failure == AiFailure.OTHER) null else throw e
        }
        fun ok(v: String?) = v?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
        val type = app.brain2.extract.DocReader.decide(guess, r?.type, ok(r?.caption))
        val docDate = ok(r?.date)?.takeIf { runCatching { java.time.LocalDate.parse(it) }.isSuccess } ?: app.brain2.extract.DocReader.printedDate(note.text)
        val base = docDate?.let { java.time.LocalDate.parse(it) } ?: java.time.LocalDate.parse(note.noteDate)
        val appt = app.brain2.extract.DocReader.appointment(note.text, base) ?: ok(r?.appointment)?.let { app.brain2.extract.DocReader.appointment(it, base) }
        val title = app.brain2.extract.DocReader.title(type, ok(r?.caption), ok(r?.merchant), note.text)
        db.docs().upsert(app.brain2.data.NoteDoc(note.id, type, title, docDate, ok(r?.merchant), ok(r?.total),
            appt?.at?.toString(), appt?.what, pages, System.currentTimeMillis()))
        val line = buildString {
            append(if (isDoc) DOC_MARK else PHOTO_MARK).append(title.trimEnd('.'))
            listOfNotNull(ok(r?.merchant)?.takeIf { !title.contains(it, true) }, ok(r?.total), docDate).takeIf { it.isNotEmpty() }
                ?.let { append(" — ").append(it.joinToString(", ")) }
            append('.')
        }
        Log.i(TAG, "note ${note.id} ${note.kind}: type=$type (rules ${guess.type}/${guess.score}${if (guess.confident) "!" else ""}, model ${r?.type}) " +
            "date=$docDate appt=${appt?.at} title=\"$title\"")
        queue.done(job)
        photoNoteChanged(note.id, note.text.trimEnd() + "\n\n" + line)
        return Unit
    }

    private fun receiptLog(id: Long, r: app.brain2.ai.ReceiptFields) = Log.i(TAG, "note $id receipt: $r")

    private suspend fun handleFailure(job: Job, note: Note, failure: AiFailure, msg: String) {
        val now = JobQueue.now()
        Log.w(TAG, "note ${note.id} attempt ${job.attempts}: $failure $msg")
        when (failure) {
            AiFailure.BUSY, AiFailure.POLICY -> {
                if (failure == AiFailure.BUSY && ++consecutiveBusy >= BUSY_AS_QUOTA) {
                    // Repeated BUSY: back off, escalating 2 → 4 → 8 → 15 min.
                    val pauseMs = (BUSY_PAUSE_MS shl pauses.coerceAtMost(3)).coerceAtMost(QUOTA_PAUSE_MS); pauses++
                    pausedUntil = now + pauseMs
                    queue.retryAt(job, pausedUntil, msg); db.notes().setStatus(note.id, Note.Status.QUEUED)
                    _status.value = DrainerStatus(pausedUntil = pausedUntil, lastError = "On-device AI is resting — Brain2 will continue automatically")
                    Log.w(TAG, "$consecutiveBusy consecutive BUSY → pausing model jobs for ${pauseMs / 60_000} min")
                    return
                }
                val backoff = (2_000L shl (job.attempts - 1).coerceIn(0, 5)).coerceAtMost(60_000)
                if (failure == AiFailure.POLICY && job.attempts >= MAX_ATTEMPTS) {
                    // A photo or document the model won't extract facts from (it can refuse medical wording) is still saved, typed and
                    // findable: mark it organised, not failed — retrying a policy refusal doesn't change it.
                    if (note.kind in setOf(Note.Kind.PHOTO, Note.Kind.DOCUMENT) && db.docs().get(note.id) != null) {
                        queue.fail(job, msg); db.notes().setStatus(note.id, Note.Status.PROCESSED)
                        queue.enqueueEmbed(note.id, note.text, embedModelId())
                        Log.w(TAG, "note ${note.id}: the model declined fact extraction; the document stays typed and findable")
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
            AiFailure.OTHER, AiFailure.CLOUD_UNAVAILABLE -> if (job.attempts >= MAX_ATTEMPTS) fail(job, note, msg) else {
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
        const val PHOTO_MARK = "📷 "
        const val DOC_MARK = "📄 "
        const val MAX_ATTEMPTS = 3
        const val QUOTA_PAUSE_MS = 15 * 60_000L
        const val BUSY_AS_QUOTA = 3
        const val BUSY_PAUSE_MS = 2 * 60_000L
        /** PowerManager.THERMAL_STATUS_MODERATE / _LIGHT, and forecast headroom (1.0 = the device starts throttling). */
        const val HOT_STATUS = 2
        const val WARM_STATUS = 1
        const val HOT_HEADROOM = 0.9f
        const val WARM_HEADROOM = 0.75f
        const val COOL_DOWN_MS = 60_000L
        const val BREATHER_MS = 8_000L
    }
}
