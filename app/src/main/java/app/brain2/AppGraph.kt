package app.brain2

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import app.brain2.ai.AiClient
import app.brain2.capture.Transcriber
import app.brain2.capture.VoiceRecorder
import app.brain2.data.Brain2Database
import app.brain2.data.Note
import app.brain2.extract.ExtractionWriter
import app.brain2.extract.Extractor
import app.brain2.pipeline.EmbedWorker
import app.brain2.pipeline.ForegroundDrainer
import app.brain2.pipeline.JobQueue
import app.brain2.retrieval.AskEngine
import app.brain2.retrieval.GemmaEmbedder
import app.brain2.retrieval.HybridRanker
import app.brain2.retrieval.VectorIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Manual dependency graph (Hilt was dropped to save build time; see tasks.md 3.2). */
class AppGraph private constructor(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = Brain2Database.create(context)
    val policy = app.brain2.config.PolicyRepository()
    val ai = AiClient(context.applicationContext)
    /** True when the optional cloud tier (Fireworks, the user's own key) is set up. */
    val cloudConfigured get() = ai.isCloudConfigured
    val queue = JobQueue(db)
    val embedder = GemmaEmbedder(context)
    val recorder = VoiceRecorder(context)
    val transcriber = Transcriber(context)
    /** The context graph: embedded Relate by Neo4j (Cypher) — design.md §4.4. */
    val graphDb = app.brain2.graph.GraphDb(context)
    val contextGraph: app.brain2.graph.ContextGraph =
        app.brain2.graph.RelateContextGraph(graphDb, db, "${app.brain2.ai.Prompts.EXTRACT_VERSION}|${app.brain2.graph.Ontology.VERSION}")

    /** Keeps the graph in step with Room after any change to a note's facts (at-least-once; failures are logged). */
    /** Decision traces (task 41): recompute links, resync changed notes, close to-dos created from promises now fulfilled. */
    private suspend fun runTraces(skip: Long? = null) {
        val (changed, fulfilled) = app.brain2.extract.Traces.run(db)
        (changed - setOfNotNull(skip)).forEach { contextGraph.syncNote(it) }
        fulfilled.forEach { factId ->
            val a = db.actions().forFact(factId)?.takeIf { it.status == "open" } ?: return@forEach
            agent.execute(app.brain2.agent.AgentOutcome.Preview(java.util.UUID.randomUUID().toString(), app.brain2.agent.Tool.COMPLETE_ACTION,
                app.brain2.agent.PlanArgs(actionId = a.id), "Done: ${a.text}", "Done — a later note says it was done", "fulfils"))
        }
    }

    fun syncGraph(noteId: Long) {
        scope.launch {
            runCatching {
                contextGraph.syncNote(noteId)
                // A new note can replace earlier facts (R25.3): recompute supersession and resync what changed.
                (app.brain2.extract.Supersession.run(db) - noteId).forEach { contextGraph.syncNote(it) }
                runTraces(skip = noteId)
            }.onFailure { app.brain2.graph.GraphDb.warn("graph sync failed for note $noteId", it) }
        }
    }

    val drainer: ForegroundDrainer by lazy {
        ForegroundDrainer(ai, { id, text -> notes.updateText(id, text) }, db, queue, Extractor(ai), ExtractionWriter(db), { embedder.modelId }, scope,
            onNoteWritten = { syncGraph(it) }, thermal = { thermal() })
    }
    /** The phone's thermal status and headroom (Android 11+), read by the drainer before each NPU job. */
    private fun thermal(): ForegroundDrainer.Thermal? = runCatching {
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        ForegroundDrainer.Thermal(pm.currentThermalStatus, pm.getThermalHeadroom(10).takeIf { !it.isNaN() } ?: 0f)
    }.getOrNull()

    val notes = NoteRepository(this)
    val vectorIndex = VectorIndex(db, embedder.modelId, embedder.dims)
    val ranker = HybridRanker(db, embedder, vectorIndex, contextGraph = contextGraph)
    val ask = AskEngine(db, ai, ranker, contextChars = { policy.current.askContextChars }, graph = contextGraph)
    val cloud = app.brain2.privacy.CloudFeatures(db, ai)
    val reminders = app.brain2.agent.ReminderScheduler(context)
    val agent = app.brain2.agent.Agent(db, ai, ranker, reminders) { id ->
        db.notes().get(id)?.let { queue.enqueueExtract(it); queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture"); queue.notifyEmbed() }
    }
    /** One front door, separate agents (spec/agent-architecture.md): the router picks device, Brain2 action, memory or general. */
    val router = app.brain2.agent.Router(db, ai)
    val general = app.brain2.agent.GeneralAgent(db, ai)
    val device = app.brain2.agent.device.DeviceAgent(context, db, ai, agent).also { d -> agent.deviceUndo = { d.undo(it) } }

    private fun start() {
        scope.launch {
            queue.recover()
            launch(Dispatchers.Main) { policy.start() }
            launch { policy.policy.collect { ranker.weights = it.ranker } }
            reembedIfModelChanged()
            launch {
                runCatching {
                    // Entity cleanup changes many notes at once: rebuild the graph from Room (~2 s) instead of note by note.
                    if (app.brain2.extract.EntityMaintenance.runIfNeeded(context, db)) contextGraph.clear()
                    contextGraph.backfillIfNeeded()
                    app.brain2.extract.RelationMaintenance.runIfNeeded(context, db).forEach { contextGraph.syncNote(it) }
                    app.brain2.extract.SummaryRepair.run(db).forEach { contextGraph.syncNote(it) }
                    app.brain2.extract.Supersession.run(db).forEach { contextGraph.syncNote(it) }
                    runTraces()
                }.onFailure { app.brain2.graph.GraphDb.warn("graph backfill/maintenance failed", it) }
            }
            launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.addObserver(drainer) }
            EmbedWorker.kick(context)
            app.brain2.pipeline.OcrWorker.kick(context)
            queue.wake.filter { it == "embed" }.collect { EmbedWorker.kick(context) }
        }
    }

    /** Task 10.3: embeddings from another model id are stale — queue every live note for re-embedding. */
    private suspend fun reembedIfModelChanged() {
        if (db.retrieval().staleEmbeddingCount(embedder.modelId) > 0)
            db.retrieval().liveNotes().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId) }
        // Prompt upgrade: notes extracted with an older prompt version are queued again (dedupe key includes the version).
        db.retrieval().notesWithOldPrompt(app.brain2.ai.Prompts.EXTRACT_VERSION).forEach { queue.enqueueExtract(it) }
        // Self-heal: any live note with nothing embedded (e.g. queued while the model was unavailable) gets embedded now.
        db.retrieval().notesWithoutEmbeddings().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture") }
    }

    companion object {
        @Volatile private var instance: AppGraph? = null
        fun get(context: Context): AppGraph = instance ?: synchronized(this) {
            instance ?: AppGraph(context.applicationContext).also { instance = it; it.start() }
        }
    }
}

/** Capture use-cases (R1, R2). Every new note is persisted first, then queued — nothing is lost if the app dies. */
class NoteRepository(private val g: AppGraph) {

    suspend fun addText(text: String, noteDate: LocalDate, mood: String? = null, kind: String = Note.Kind.TEXT, sourceApp: String? = null): Long {
        val note = Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(), kind = kind,
            text = text.trim(), mood = mood, sourceApp = sourceApp)
        val id = g.db.notes().insert(note)
        g.queue.enqueueExtract(note.copy(id = id))
        embedNow(id, note.text)
        return id
    }

    /** Voice note: saved with its audio immediately, transcribed on-device, then queued for extraction. */
    suspend fun addVoice(wav: java.io.File, noteDate: LocalDate, mood: String? = null): Long {
        val id = g.db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(),
            kind = Note.Kind.VOICE, text = "", mood = mood, mediaPath = wav.absolutePath, status = Note.Status.PROCESSING))
        val text = try { g.transcriber.transcribe(wav) } catch (e: Exception) {
            g.db.notes().setStatus(id, Note.Status.FAILED); throw e
        }
        updateText(id, text.ifBlank { "(no speech detected)" })
        return id
    }

    /** User edits (e.g. a corrected transcript) re-run extraction for that note only (R2.5). */
    suspend fun updateText(id: Long, text: String) {
        g.db.notes().setText(id, text)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
        embedNow(id, text)
    }

    /**
     * Chunks are embedded immediately (EmbeddingGemma runs in-process), so a note is searchable by meaning
     * even while the on-device model is busy; fact vectors follow when extraction finishes.
     */
    private suspend fun embedNow(id: Long, text: String) {
        g.queue.enqueueEmbed(id, text, g.embedder.modelId + ":capture")
        g.queue.notifyEmbed()
    }

    /** Photo note (R13.1): the image is copied into private storage, then OCR → extraction run in the background. */
    suspend fun addPhoto(source: android.net.Uri, noteDate: LocalDate): Long {
        val dir = java.io.File(g.context.filesDir, "photos").apply { mkdirs() }
        val file = java.io.File(dir, "photo-${System.currentTimeMillis()}.jpg")
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            g.context.contentResolver.openInputStream(source)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
        }
        return addPhotoFile(file, noteDate)
    }

    suspend fun addPhotoFile(file: java.io.File, noteDate: LocalDate): Long {
        val id = g.db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(),
            kind = Note.Kind.PHOTO, text = "", mediaPath = file.absolutePath, status = Note.Status.PROCESSING))
        g.db.jobs().insert(app.brain2.data.Job(noteId = id, kind = app.brain2.data.Job.Kind.OCR,
            dedupeKey = "ocr:$id:${file.name}", updatedAt = System.currentTimeMillis()))
        app.brain2.pipeline.OcrWorker.kick(g.context)
        return id
    }

    /** Document (PDF) note: copied into private storage, then every page is read on the phone and organised like a photo. */
    suspend fun addDocument(source: android.net.Uri, noteDate: LocalDate): Long {
        val dir = java.io.File(g.context.filesDir, "docs").apply { mkdirs() }
        val file = java.io.File(dir, "doc-${System.currentTimeMillis()}.pdf")
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            g.context.contentResolver.openInputStream(source)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
        }
        return addDocumentFile(file, noteDate)
    }

    suspend fun addDocumentFile(file: java.io.File, noteDate: LocalDate): Long {
        val id = g.db.notes().insert(Note(createdAt = System.currentTimeMillis(), noteDate = noteDate.toString(),
            kind = Note.Kind.DOCUMENT, text = "", mediaPath = file.absolutePath, status = Note.Status.PROCESSING))
        g.db.jobs().insert(app.brain2.data.Job(noteId = id, kind = app.brain2.data.Job.Kind.OCR,
            dedupeKey = "ocr:$id:${file.name}", updatedAt = System.currentTimeMillis()))
        app.brain2.pipeline.OcrWorker.kick(g.context)
        return id
    }

    /** Anything shared or picked: a PDF becomes a document note, an image a photo note. */
    suspend fun addFile(source: android.net.Uri, mime: String?, noteDate: LocalDate): Long =
        if (mime == "application/pdf" || source.toString().lowercase().endsWith(".pdf")) addDocument(source, noteDate) else addPhoto(source, noteDate)

    suspend fun retry(id: Long) {
        g.db.jobs().retryFailed(id)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
    }

    suspend fun trash(id: Long) { g.db.notes().trash(id, System.currentTimeMillis()); g.syncGraph(id) }

    /** Keep / Forget on a fact under review (R5.4) — mirrored into the context graph. */
    suspend fun setFactState(factId: Long, state: String) {
        g.db.graph().setFactState(factId, state)
        g.db.retrieval().noteIdForFact(factId)?.let { g.syncGraph(it) }
    }
}
