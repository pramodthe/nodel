package app.nodel.memory

import android.util.Log
import io.github.pramodthe.relatememory.Memory
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The app's one memory: a single Relate graph file, opened when first needed and closed when the app is not in use.
 *
 * Relate allows one writer per file, even inside one process, so there must be exactly one of these (it lives in
 * AppGraph). Android can kill the app without warning, so the file is closed whenever the app goes to the background
 * and nothing is using it; it reopens on the next use (about 150 ms).
 *
 * @param file The memory file, e.g. `File(filesDir, "memory.rl")`; created on first use.
 * @param llm Extracts facts from messages.
 * @param embedder Turns text into vectors; the file is tied to it. Opened with another one, the old file is kept as
 *     `memory-before-<time>.rl` and a new memory starts.
 */
class NodelMemory(
    private val file: File, private val llm: ChatModel, private val embedder: Embedder,
    /** What memory may store; the library's "personal" ontology if null. Nodel's adds the user's work and goals. */
    val ontology: io.github.pramodthe.relatememory.ontology.Ontology? = null,
    /** Read when the file opens: also store times, dates, amounts and counts as facts (see MemoryPrefs.valueFacts). */
    private val valueFacts: () -> Boolean = { false },
) {
    private val gate = Mutex()
    private var memory: Memory? = null
    private var users = 0
    @Volatile private var background = false

    /**
     * Runs [block] with the open memory, opening the file first if needed.
     *
     * The file stays open at least until [block] returns, so do all the reads and writes of one task inside it.
     * Safe to cancel at any point, also while the file is being opened.
     *
     * @return What [block] returns. A file made with a different embedder is kept beside a new, empty one.
     */
    suspend fun <T> use(block: suspend (Memory) -> T): T {
        val m = gate.withLock {
            // Opening must not be cancelled half way: a cancelled caller (a screen that went away) would drop the
            // opened memory without closing it, and the file would stay locked for the rest of the process, so every
            // later open would fail ("internal error").
            val opened = memory ?: withContext(NonCancellable) {
                try {
                    open()
                } catch (e: IllegalArgumentException) {
                    if (!file.exists() || e.message?.startsWith(OTHER_EMBEDDER) != true) throw e
                    // Made with another embedding model, whose vectors can't be compared with this one's: the file is
                    // kept beside the new one, and memory starts again (notes are its sources: they are learned again).
                    val kept = File(file.parentFile, file.nameWithoutExtension + "-before-${System.currentTimeMillis()}.rl")
                    check(file.renameTo(kept)) { "couldn't move ${file.name} aside" }
                    Log.w(TAG, "${file.name} was made with another embedder: kept as ${kept.name}, starting a new memory")
                    open()
                }
            }.also { memory = it }
            users++
            opened
        }
        try {
            // The library's database calls block until done: never on the main thread.
            return withContext(Dispatchers.IO) { block(m) }
        } finally {
            withContext(NonCancellable) { gate.withLock { users--; closeIfIdle() } }
        }
    }

    // Opens the file, trying again for about 3 s while it is locked: a process of Nodel's that is ending (a restart
    // right after a crash or a force-stop) can still hold it for a moment ("storage locked").
    private suspend fun open(): Memory {
        var wait = 200L
        while (true) {
            try {
                return openOnce()
            } catch (e: Exception) {
                if (e.message?.contains("storage locked") != true || wait > 1_600) throw e
                Log.w(TAG, "${file.name} is locked (a process ending?): trying again in $wait ms")
                kotlinx.coroutines.delay(wait); wait *= 2
            }
        }
    }

    private suspend fun openOnce(): Memory {
        val config = io.github.pramodthe.relatememory.MemoryConfig(databasePath = file.path, valueFacts = valueFacts())
        return if (ontology != null) Memory.open(file.path, llm = llm, embedder = embedder, config = config, ontology = ontology)
        else Memory.open(file.path, llm = llm, embedder = embedder, config = config)
    }

    /**
     * Learn long-term memory from chat messages already saved, as relate-memory's agent does after every turn.
     *
     * Uses relate-memory's MemoryWriter with this memory's model and ontology (the same as `Memory.add`): one model call
     * per message; each fact links to the message that stated it, and preferences come only from the user's messages.
     *
     * @param m The open memory, from [use].
     * @param session The chat session the messages are in, e.g. "chat-1764501234567".
     * @param messages The turn's saved messages, e.g. [question, reply].
     * @return What was stored. A message whose model call failed is skipped, with the reason in its errors.
     */
    suspend fun learn(m: Memory, session: String, messages: List<io.github.pramodthe.relatememory.memory.Message>) =
        io.github.pramodthe.relatememory.ingestion.MemoryWriter(m.client, llm, USER, ontology = ontology).write(session, messages)

    /** The app came to the foreground: keep the file open between uses. */
    fun onForeground() { background = false }

    /** The app went to the background: close the file now, or as soon as the task using it finishes. */
    suspend fun onBackground() {
        background = true
        gate.withLock { closeIfIdle() }
    }

    /**
     * Runs [block] with the memory file closed, so it can be copied whole (closing writes everything into the file).
     *
     * Waits until no task is using the memory (learning finishes its current part), then holds new uses back until
     * [block] returns; the next use reopens the file (about 150 ms).
     *
     * @param block Gets the memory file, e.g. to copy it.
     * @return What [block] returns.
     * @throws IllegalStateException If the memory stayed busy for [waitMs].
     */
    suspend fun <T> withFileClosed(waitMs: Long = 120_000, block: suspend (File) -> T): T {
        val until = System.currentTimeMillis() + waitMs
        while (true) {
            gate.lock()
            try {
                if (users == 0) {
                    memory?.close(); memory = null
                    return withContext(Dispatchers.IO) { block(file) }
                }
            } finally { gate.unlock() }
            check(System.currentTimeMillis() < until) { "memory stayed busy" }
            kotlinx.coroutines.delay(250)
        }
    }

    /** True while the file is open (for tests and diagnostics). */
    val isOpen: Boolean get() = memory != null

    // Call with the gate held.
    private fun closeIfIdle() {
        if (!background || users > 0) return
        memory?.close()
        memory = null
    }

    companion object {
        /** Nodel has one user; the library keeps each user's memory apart by this id. */
        const val USER = "me"
        /** Ask's conversation in memory: the questions the memory agent answered, and its answers. */
        const val CHAT = "chat"
        /** The log tag for memory's work. */
        const val TAG = "NodelMemory"
        // How relate-memory's refusal of a file made with another embedder begins.
        private const val OTHER_EMBEDDER = "This memory file was made with the embedder"
    }
}
