package app.nodel

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.withTransaction
import app.nodel.capture.Transcriber
import app.nodel.capture.VoiceRecorder
import app.nodel.core.ai.AiClient
import app.nodel.core.data.NodelDatabase
import app.nodel.core.data.Note
import app.nodel.pipeline.EmbedWorker
import app.nodel.pipeline.ForegroundDrainer
import app.nodel.pipeline.ProcessingQueue
import app.nodel.retrieval.AskEngine
import app.nodel.core.ai.LfmEmbedder
import app.nodel.retrieval.HybridRanker
import app.nodel.retrieval.VectorIndex
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Manual dependency graph (Hilt was dropped to save build time). */
class AppGraph private constructor(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = NodelDatabase.create(context)
    val policy = app.nodel.config.PolicyRepository()
    /** The language model: LFM3-1.7B on the phone. */
    val ai = AiClient(context)
    val queue = ProcessingQueue(db)
    val embedder = LfmEmbedder(context)
    val recorder = VoiceRecorder(context)
    val transcriber = Transcriber(ai.omni)
    val drainer: ForegroundDrainer by lazy {
        ForegroundDrainer(ai, { id, text -> notes.updateText(id, text) }, db, queue, { embedder.modelId }, scope, memoryStep = { sources.step() })
    }
    val notes = NoteRepository(this)
    val vectorIndex = VectorIndex(db, embedder.modelId, embedder.dims)
    val ranker = HybridRanker(db, embedder, vectorIndex)
    val ask: AskEngine by lazy {
        AskEngine(db, ai, ranker, contextChars = { policy.current.askContextChars },
            linkedPeople = { q -> noteMemory.linkedPeople(q) }, toldInChat = { q -> noteMemory.toldInChat(q) })
    }
    val reminders = app.nodel.agent.ReminderScheduler(context)
    val agent = app.nodel.agent.tasks.Agent(db, ai, ranker, reminders) { id ->
        db.notes().get(id)?.let { queue.enqueueExtract(it); queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture"); queue.notifyEmbed() }
    }
    /** One front door, separate agents: the router picks device, Nodel action, memory or general. */
    val router = app.nodel.agent.Router(ai, precedent = { q -> routes.precedent(q) }) { app.nodel.memory.KnownNames.read(memory) }
    val general = app.nodel.agent.general.GeneralAgent(ai)
    val textTask = app.nodel.agent.tasks.TextTaskAgent(ai)
    val labs = app.nodel.health.LabReports(db)
    val medicines = app.nodel.health.Medicines(db)
    val memoryIndex = app.nodel.memory.MemoryIndexDatabase.create(context).index()
    /** The phone's model as memory's LLM: for learning, summaries and the memory agent's answers. */
    val memoryModel = app.nodel.memory.NodelChatModel(app.nodel.memory.AiMemoryModels(ai))
    /** The one memory file (relate-memory on Relate). Exactly one per process: Relate allows a single writer. */
    val memory = app.nodel.memory.NodelMemory(java.io.File(context.filesDir, "memory.rl"), memoryModel, app.nodel.memory.MemoryEmbedder(embedder),
        ontology = app.nodel.memory.NodelOntology.load(context), valueFacts = { app.nodel.memory.MemoryPrefs.valueFacts(context) })
    /** The router's memory: each message's route, and the routes the user corrected, in memory's graph. */
    val routes = app.nodel.agent.RouteMemory(memory, context)
    /** The user's verdicts on answers (thumbs up or down), so a wrong answer isn't given again as it was. */
    val answers = app.nodel.memory.AnswerMemory(memory, context)
    /** The user's notes and documents, as memory's sources. */
    val notesConnector = app.nodel.memory.sources.NotesConnector(db)
    /**
     * Keeps memory's sources in step with the user's own things and learns from them, a part at a time (see
     * SourceSync). The context graph: one memory that learns from the chat and from these sources.
     */
    val sources = app.nodel.memory.sources.SourceSync(memory, memoryModel,
        connectors = listOf(notesConnector, app.nodel.memory.sources.CalendarConnector(context), app.nodel.memory.sources.ContactsConnector(context)),
        // Notes always; the calendar and starred contacts only when the user switched them on in Settings.
        enabled = { c ->
            when (c) {
                is app.nodel.memory.sources.CalendarConnector -> app.nodel.memory.MemoryPrefs.calendar(context)
                is app.nodel.memory.sources.ContactsConnector -> app.nodel.memory.MemoryPrefs.contacts(context)
                else -> true
            }
        },
        // A captured note or document is read and sorted before memory learns: sorting needs the phone's model, and a long part
        // took 15 s or more, so eight documents took nearly ten minutes to sort while learning ran between them. Sorting
        // runs only in the foreground drainer, so learning gives way to it only while that runs: in the background, waiting
        // for it stalled learning until Nodel was opened again. Text recognition (OCR) runs in the background too.
        othersFirst = {
            // Reading a photo waits for LFM3-Omni; without it, those jobs wait and learning mustn't wait behind them.
            val ocr = if (ai.omni.isInstalled()) listOf(app.nodel.core.data.Job.Kind.OCR) else emptyList()
            val kinds = if (drainer.running) ocr + app.nodel.core.data.Job.Kind.EXTRACT else ocr
            // Learning also waits while a Live conversation is on (see LiveActivity), and while the phone is hot: at
            // about 44 °C ColorOS slows Nodel or freezes it (core/Heat).
            app.nodel.live.LiveActivity.on.value || app.nodel.core.Heat.tooHot(context) ||
                db.jobs().earliestPending(kinds)?.let { it <= app.nodel.pipeline.ProcessingQueue.now() } == true
        },
        // A document addressed to the user ("Ms Maya Hart") teaches a person of that name: fold it into the user.
        afterLearned = { app.nodel.memory.YourName.foldSaved(context, memory) })

    /** What memory learned from each note, for the note page. */
    val noteMemory = app.nodel.memory.NoteMemory(memory, sources)
    /** Ask's memory agent: relate-memory's own agent with the phone's model. */
    val memoryAgent = app.nodel.memory.MemoryAgent(memory, phone = memoryModel, session = { app.nodel.memory.MemoryPrefs.chatSession(context) })

    /**
     * Saves a note to memory as a source (searchable at once), or forgets it if it has no words or is in the trash, and
     * starts learning from it. Runs in the background: saving embeds the text (about a second); failures are logged.
     */
    fun noteToMemory(noteId: Long) {
        scope.launch {
            runCatching {
                val item = db.notes().get(noteId)?.let { notesConnector.item(it) }
                if (item != null) sources.put(item) else sources.remove(app.nodel.memory.sources.NotesConnector.idOf(noteId))
                learnSoon()
            }.onFailure { android.util.Log.w(app.nodel.memory.sources.SourceSync.TAG, "memory for note $noteId failed", it) }
        }
    }

    /** Starts learning what waits: in the background job and, while Nodel is open, the foreground drainer. */
    fun learnSoon() {
        app.nodel.memory.sources.SourceLearnWorker.kick(context)
        queue.notify(ForegroundDrainer.MEMORY_WAKE)
    }

    /** Brings memory's sources up to date (e.g. after a source was switched on or off in Settings), then learns. */
    fun syncSources() {
        scope.launch {
            runCatching { sources.sync(); learnSoon() }.onFailure { android.util.Log.w(app.nodel.memory.sources.SourceSync.TAG, "source sync failed", it) }
        }
    }

    /** Empties memory and Nodel's bookkeeping for it ("Delete everything"). */
    suspend fun forgetMemory() {
        memory.use { it.forget(app.nodel.memory.NodelMemory.USER) }
        memoryIndex.clearMessages(); memoryIndex.clearNames()
    }
    /** Health: profile, food, weight and movement, on the phone. */
    val health = app.nodel.health.Health(context, db, ai)
    /** Health's part of the memory graph (medicines, prescriptions, lab results), rebuilt when the documents change. */
    val healthGraph = app.nodel.health.HealthGraph(context, memory, labs, medicines, memoryModel, app.nodel.memory.MemoryEmbedder(embedder))
    /** Health's questions answered from that graph: d1 picks a graph function, code fills it in and writes the answer. */
    val healthAsk = app.nodel.health.HealthAsk(memory, ai.decider)
    /** Finance's part of the memory graph (spending, bills, income, loans…), from the notes and documents. */
    val financeGraph = app.nodel.finance.FinanceGraph(context, memory, db, ai.decider, memoryModel, app.nodel.memory.MemoryEmbedder(embedder))
    /** Finance's questions answered from that graph. */
    val financeAsk = app.nodel.finance.FinanceAsk(memory, ai.decider, financeGraph)
    /** Health, Finance and Personal write their reply for the question from what their query found, with LFM3. */
    val agentReply = app.nodel.agent.AgentReplyModel(ai.local)
    /** Personal's part of the memory graph (ID numbers, codes, contact details, addresses, expiry dates), from the notes and documents. */
    val personalGraph = app.nodel.personal.PersonalGraph(context, memory, db, memoryModel, app.nodel.memory.MemoryEmbedder(embedder))
    /** Personal's questions answered from that graph; "Daniel's sister" is found through memory's links. */
    val personalAsk = app.nodel.personal.PersonalAsk(memory, ai.decider, personalGraph) { q -> noteMemory.linkedPeople(q) }
    /** Plans' part of the memory graph (plans, promises, deadlines), from the notes and documents. */
    val plansGraph = app.nodel.plans.PlansGraph(context, memory, db, ai.decider, memoryModel, app.nodel.memory.MemoryEmbedder(embedder))
    /** Plans' questions answered from that graph: when, what's on, who promised what, what to do. */
    /** The phone's calendar for answers, read only when a question needs it (a debug stand-in replaces it in tests). */
    val phoneCalendar = app.nodel.core.time.PhoneCalendar(context)
    val plansAsk = app.nodel.plans.PlansAsk(memory, ai.decider, plansGraph, phoneCalendar)
    /** Actions' part of the graph: what the user asked Nodel to do on the phone, from the Activity log. */
    val actionsGraph = app.nodel.actions.ActionsGraph(context, memory, db, memoryModel, app.nodel.memory.MemoryEmbedder(embedder))
    val actionsAsk = app.nodel.actions.ActionsAsk(memory, actionsGraph)
    /** Follow-ups' part of the graph: the user's promises and deadlines check-ins follow up, and what became of them. */
    val outcomesGraph = app.nodel.agent.loop.OutcomesGraph(context, memory, db, memoryModel, app.nodel.memory.MemoryEmbedder(embedder))
    /** "Did I keep my promises?" answered from that graph. */
    val keptAsk = app.nodel.agent.loop.KeptAsk(memory, outcomesGraph)
    val historyAsk = app.nodel.history.HistoryAsk(memory, db)
    /** Nodel's own map: an OpenStreetMap region downloaded and built into a street graph on the phone. */
    val maps by lazy { app.nodel.maps.Maps(context, db) }

    /** "Near" questions in Ask ("Restaurants near me"), answered from the user's map on the phone. */
    val nearbyAsk by lazy { app.nodel.maps.NearbyAsk(this) }

    /** Walking questions in Ask ("How far is my dentist from home?"), answered on the user's map. */
    val walkAsk by lazy { app.nodel.maps.WalkAsk(this) }

    /** Where a place the user names is, from what Nodel knows: map and directions requests use it. */
    val placeFinder by lazy { app.nodel.places.PlaceFinder(this) }
    val device = app.nodel.agent.device.DeviceAgent(context, db, ai, agent).also { d ->
        agent.deviceUndo = { d.undo(it) }
        d.places = { placeFinder.find(it) }
    }

    private fun start() {
        // The opt-in morning brief survives "Delete everything" (which cancels all scheduled work) and app updates.
        if (app.nodel.genui.MorningBrief.enabled(context)) runCatching { app.nodel.genui.MorningBrief.schedule(context) }
        // Allergies, diets and dislikes the user told Nodel reach the health agent (which answers on the phone).
        health.aboutUser = { noteMemory.aboutMe() }
        queue.onNoteReady = { note ->
            noteToMemory(note.id)
            // Check-ins: a new or changed note may hold an appointment or a prescription.
            app.nodel.agent.loop.Loop.offer(context, "note", "ready:${note.id}:${note.text.hashCode()}", app.nodel.agent.loop.Loop.PLAN)
        }
        // Health's graph follows the documents: a new one, a finished sort, an edit or a deletion rebuilds it, once the
        // changes have settled.
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        scope.launch {
            db.docs().observeDocuments().map { docs -> docs.map { Triple(it.noteId, it.type, it.text.hashCode()) } }
                .distinctUntilChanged().debounce(5_000).collect { healthGraph.sync() }
        }
        // Finance's graph follows the notes and documents that mention money, the same way.
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        scope.launch {
            kotlinx.coroutines.flow.combine(db.notes().timeline(), db.docs().observeDocuments()) { notes, docs ->
                notes.filter { "£" in it.text }.map { it.id to it.text.hashCode() } to docs.map { Triple(it.noteId, it.type, it.total) }
            }.distinctUntilChanged().debounce(8_000).collect {
                personalGraph.sync()
                // A sync that couldn't read every amount changed nothing: try again (see syncUntilDone).
                syncUntilDone { financeGraph.sync() }
            }
        }
        // Actions' graph follows the Activity log.
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        scope.launch {
            db.audit().observe().map { log -> log.map { it.id to it.state } }.distinctUntilChanged().debounce(5_000).collect {
                syncUntilDone { actionsGraph.sync() }
            }
        }
        // Follow-ups' graph follows the outcomes check-ins keep (answers, and notes that showed something done).
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        scope.launch {
            db.outcomes().observe().distinctUntilChanged().debounce(5_000).collect { syncUntilDone { outcomesGraph.sync() } }
        }
        // Plans' graph follows every note and document: a plan or a promise needs no £.
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        scope.launch {
            kotlinx.coroutines.flow.combine(db.notes().timeline(), db.docs().observeDocuments()) { notes, docs ->
                notes.map { it.id to it.text.hashCode() } to docs.map { it.noteId to it.text.hashCode() }
            }.distinctUntilChanged().debounce(10_000).collect {
                syncUntilDone { plansGraph.sync() }
            }
        }
        scope.launch {
            // Memory's sources: move from the first design once, then bring every source up to date and learn.
            launch {
                runCatching {
                    app.nodel.memory.sources.SourceMigration.run(memory, memoryIndex, app.nodel.memory.MemoryPrefs.sourcesMigrated(context)) {
                        app.nodel.memory.MemoryPrefs.setSourcesMigrated(context)
                    }
                    sources.sync()
                    learnSoon()
                }.onFailure { android.util.Log.w(app.nodel.memory.sources.SourceSync.TAG, "source sync failed", it) }
            }
            queue.recover()
            // Place reminders: Play Services forgets geofences when the phone restarts or Nodel is updated.
            launch { runCatching { app.nodel.places.PlaceFences.sync(context) }.onFailure { android.util.Log.w(app.nodel.places.PlaceFences.TAG, "places not watched", it) } }
            launch { runCatching { app.nodel.agent.loop.Loop.start(context) }.onFailure { android.util.Log.w(app.nodel.agent.loop.Loop.TAG, "start failed", it) } }
            launch { policy.policy.collect { ranker.weights = it.ranker } }
            reembedIfModelChanged()
            // The old embedding model's file, from before Nodel's models were Liquid's: nothing reads it any more.
            java.io.File(context.filesDir, "models/embedding_gemma.task").delete()
            launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.addObserver(drainer) }
            // The memory file is closed while the app is in the background: Android can kill the process without warning.
            launch(Dispatchers.Main) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                    override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                        memory.onForeground()
                        // Check-in work that needs the phone's model waits for the foreground: this is it.
                        if (app.nodel.agent.loop.Loop.enabled(context)) app.nodel.agent.loop.Loop.kick(context)
                        // So do pages and pieces Android wouldn't start a model for in the background.
                        EmbedWorker.kick(context)
                        app.nodel.pipeline.OcrWorker.kick(context)
                        // A change the user announced for later ("From 9 January my address will be ...") ends the old fact on
                        // that day: memory settles the ones due (a day can pass with nothing learned).
                        scope.launch {
                            runCatching { memory.use { it.settleEndings(app.nodel.memory.NodelMemory.USER) } }
                                .onSuccess { if (it > 0) android.util.Log.i("NodelMemory", "endings settled: $it") }
                                .onFailure { android.util.Log.w("NodelMemory", "couldn't settle endings", it) }
                        }
                        // The map of the user's places grows only while Nodel is open (see Maps); it does nothing when off.
                        scope.launch {
                            runCatching { maps.growToPlaces() }.onSuccess { android.util.Log.i(app.nodel.maps.Maps.TAG, "map: $it") }
                                .onFailure { android.util.Log.w(app.nodel.maps.Maps.TAG, "map didn't grow", it) }
                        }
                    }
                    override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                        scope.launch {
                            memory.onBackground()
                            // The memory tidy, once a day, as the user leaves (no model: see MemoryTidy).
                            runCatching { app.nodel.memory.MemoryTidy(this@AppGraph, context).runIfDue() }
                                .onFailure { android.util.Log.w(app.nodel.memory.MemoryTidy.TAG, "tidy failed", it) }
                        }
                    }
                })
            }
            EmbedWorker.kick(context)
            app.nodel.pipeline.OcrWorker.kick(context)
            queue.wake.filter { it == "embed" }.collect { EmbedWorker.kick(context) }
        }
    }

    /**
     * Runs [sync] (an agent graph's rebuild) until it finishes: one that couldn't (it returned null, e.g. d1 couldn't
     * read every sentence) is tried again a minute later, up to 6 times. With Nodel in the background, Android won't
     * start the models, so it waits for Nodel to be opened instead of using up its tries.
     */
    private suspend fun syncUntilDone(sync: suspend () -> Any?) {
        val state = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
        var tries = 0
        while (sync() == null) {
            if (!state.value.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                state.first { it.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }
                continue
            }
            if (++tries >= 6) return
            kotlinx.coroutines.delay(60_000)
        }
    }

    /** Task 10.3: embeddings from another model id are stale — queue every live note for re-embedding. */
    private suspend fun reembedIfModelChanged() {
        if (db.retrieval().staleEmbeddingCount(embedder.modelId) > 0)
            db.retrieval().liveNotes().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId) }
        // Self-heal: any live note without chunks (e.g. queued while the model was unavailable) gets embedded now.
        db.retrieval().notesWithoutChunks().forEach { queue.enqueueEmbed(it.id, it.text, embedder.modelId + ":capture") }
    }

    companion object {
        @Volatile private var instance: AppGraph? = null
        fun get(context: Context): AppGraph = instance ?: synchronized(this) {
            instance ?: AppGraph(context.applicationContext).also { instance = it; it.start() }
        }
    }
}

/** Capture use-cases. Every new note is persisted first, then queued — nothing is lost if the app dies. */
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

    /** User edits (e.g. a corrected transcript) re-run extraction for that note only. */
    suspend fun updateText(id: Long, text: String) {
        g.db.notes().setText(id, text)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
        embedNow(id, text)
    }

    /**
     * Chunks are embedded immediately (the embedding model has an engine of its own), so a note is searchable by
     * meaning even while the language model is busy; fact vectors follow when extraction finishes.
     */
    private suspend fun embedNow(id: Long, text: String) {
        g.queue.enqueueEmbed(id, text, g.embedder.modelId + ":capture")
        g.queue.notifyEmbed()
    }

    /** Photo note: the image is copied into private storage, then OCR → extraction run in the background. */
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
        g.db.jobs().insert(app.nodel.core.data.Job(noteId = id, kind = app.nodel.core.data.Job.Kind.OCR,
            dedupeKey = "ocr:$id:${file.name}", updatedAt = System.currentTimeMillis()))
        app.nodel.pipeline.OcrWorker.kick(g.context)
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
        g.db.jobs().insert(app.nodel.core.data.Job(noteId = id, kind = app.nodel.core.data.Job.Kind.OCR,
            dedupeKey = "ocr:$id:${file.name}", updatedAt = System.currentTimeMillis()))
        app.nodel.pipeline.OcrWorker.kick(g.context)
        return id
    }

    /** Anything shared or picked: a PDF becomes a document note, an image a photo note. */
    suspend fun addFile(source: android.net.Uri, mime: String?, noteDate: LocalDate): Long =
        if (mime == "application/pdf" || source.toString().lowercase().endsWith(".pdf")) addDocument(source, noteDate) else addPhoto(source, noteDate)

    suspend fun retry(id: Long) {
        g.db.jobs().retryFailed(id)
        g.db.notes().get(id)?.let { g.queue.enqueueExtract(it) }
    }

    suspend fun trash(id: Long) { g.db.notes().trash(id, System.currentTimeMillis()); g.noteToMemory(id) }

    /** Bring a trashed note back (Undo straight after "Move to trash"), with what Nodel learned from it. */
    suspend fun restore(id: Long) {
        g.db.noteEdits().restore(id)
        g.noteToMemory(id)
    }

    /**
     * Undo straight after keeping something: the note goes for good, with everything learned only from it (facts,
     * people and things no other note mentions, vectors, its photo), as if it was never told. Trash is for older notes.
     */
    suspend fun discard(id: Long) {
        val media = g.db.notes().get(id)?.mediaPath
        g.db.withTransaction {
            g.db.notes().deleteHard(id)
            g.db.embeddings().deleteOrphans()
        }
        media?.let { kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { java.io.File(it).delete() } } }
        g.noteToMemory(id)
    }
}
