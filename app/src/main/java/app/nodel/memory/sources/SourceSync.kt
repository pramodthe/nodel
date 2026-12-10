package app.nodel.memory.sources

import android.util.Log
import app.nodel.core.ai.AiFailure
import app.nodel.memory.NodelChatModel
import app.nodel.memory.NodelMemory
import io.github.pramodthe.relatememory.memory.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps memory's sources in step with the user's own things (notes, documents, the calendar, starred contacts), and
 * learns from them a part at a time.
 *
 * Saving is immediate and costs no model call: a source is searchable as soon as it is saved. Learning (people,
 * places, facts and preferences, each fact quoting the words that state it) happens later in [step], one part per
 * call, with memory's own model, the phone's model.
 *
 * Every call uses [NodelMemory.USER], the same memory user the memory agent reads, so the agent sees every source.
 *
 * @param memory The memory file.
 * @param model Memory's model, to know why a learning call failed.
 * @param connectors Where the sources come from, e.g. the notes connector.
 * @param enabled Read on every sync: whether a connector is switched on. A connector that is off has its sources
 *     forgotten.
 */
class SourceSync(
    private val memory: NodelMemory,
    private val model: NodelChatModel,
    private val connectors: List<Connector>,
    private val enabled: (Connector) -> Boolean = { true },
    /**
     * True while something captured waits to be sorted (its type, title and dates), which needs the same model:
     * learning waits for it, so a new note or document is organised first. Read before each part.
     */
    private val othersFirst: suspend () -> Boolean = { false },
    /** Runs after each part is learned, e.g. to fold the people learned under the user's own name into the user. */
    private val afterLearned: suspend () -> Unit = {},
) {
    private val learning = Mutex()
    // A busy or rate-limited model fails every source alike: then nothing is tried until this time (epoch ms).
    @Volatile private var restUntil = 0L
    private var rests = 0
    // Per source: failed tries, when to try again, and the ones given up (a refusal would repeat). Nodel per run.
    private val attempts = HashMap<String, Int>()
    private val retryAt = HashMap<String, Long>()
    private val givenUp = HashSet<String>()

    /**
     * Saves one item as a source, so it is searchable at once; learning waits for [step]. The same text again costs
     * nothing; new text first forgets what the old text taught.
     *
     * @param item e.g. a note just saved or edited.
     * @return True if its text was new or changed.
     */
    suspend fun put(item: SourceItem): Boolean {
        val result = memory.use { m ->
            m.addSource(item.id, item.text, NodelMemory.USER, kind = item.kind, title = item.title, author = item.author,
                createdAt = item.createdAt, extract = false).also {
                // A document's type ("receipt", "lab_report") on its source, so the graph says what each document is.
                if (item.docType != null) m.client.db.runRaw("MATCH (s:Source {source_id: \$id}) SET s.doc_type = \$type",
                    mapOf("id" to item.id, "type" to item.docType))
            }
        }
        if (result.changed) {
            givenUp -= item.id; attempts -= item.id; retryAt -= item.id
            Log.i(TAG, "source ${item.id} (${item.kind}): ${result.parts.size} part(s) saved" +
                (result.removed?.let { r -> "; forgot ${r.factsRemoved} fact(s) of the old text" } ?: ""))
        }
        return result.changed
    }

    /**
     * Forgets a source: the facts and preferences only it taught, and the people and places nothing else mentions. A
     * fact it had ended is current again; facts something else also said stay.
     *
     * @param id e.g. "note-42". Nothing happens if memory has no such source.
     */
    suspend fun remove(id: String) {
        val r = memory.use { m -> m.deleteSource(id, NodelMemory.USER) }
        Log.i(TAG, "source $id forgotten: ${r.factsRemoved} fact(s) removed, ${r.factsRestored} current again, " +
            "${r.preferencesRemoved} preference(s), ${r.entitiesRemoved.size} name(s)")
    }

    /**
     * Brings every connector's sources up to date: saves each item (unchanged ones cost nothing) and forgets the
     * sources of items that are gone, or of a connector that is switched off. A connector that can't be read right now
     * (no permission) is left as it is. A source saved only in part, because Nodel was stopped while saving it, is
     * saved again from scratch ([halfSaved]).
     *
     * @return How many sources were saved new or changed, and how many were forgotten.
     */
    suspend fun sync(): Pair<Int, Int> {
        var saved = 0; var forgotten = 0
        val have = sources()
        val half = runCatching { halfSaved() }.onFailure { Log.w(TAG, "couldn't look for half-saved sources", it) }.getOrDefault(emptySet())
        for (c in connectors) {
            val mine = have.filter { it.id.startsWith(c.prefix) }.map { it.id }.toSet()
            val items = if (enabled(c)) c.items() ?: continue else emptyList()
            for (item in items) {
                if (item.id in half) {
                    Log.w(TAG, "source ${item.id} was saved only in part (Nodel was stopped while saving it): saving it again")
                    remove(item.id)
                }
                if (put(item)) saved++
            }
            for (gone in mine - items.map { it.id }.toSet()) { remove(gone); forgotten++ }
        }
        Log.i(TAG, "sync: $saved source(s) saved, $forgotten forgotten")
        return saved to forgotten
    }

    /**
     * Learns one waiting part of one source, if one is due.
     *
     * Call it again and again from one place: the background job ([SourceLearnWorker]) and, while Nodel is open, the
     * foreground drainer; a lock keeps them to one part at a time. A failed part waits and is tried again (minutes for a busy or rate-limited model); after [MAX_ATTEMPTS] tries, or a refusal that would
     * repeat, its source is skipped until the app starts again or its text changes. A part Android won't let the model
     * start for (Nodel in the background) isn't a failed try: it waits for Nodel to be opened.
     *
     * @param now The current time, epoch milliseconds.
     * @return 0 if a part was handled (call again), otherwise when the next one is due (epoch milliseconds), or
     *     [Long.MAX_VALUE] if nothing waits or the model can't start until Nodel is opened.
     */
    suspend fun step(now: Long = System.currentTimeMillis()): Long = learning.withLock {
        if (now < restUntil) return@withLock restUntil
        if (othersFirst()) return@withLock now + YIELD_MS
        // What the user wrote comes first, then the calendar and contacts.
        val waiting = sources().filter { it.pending > 0 && it.id !in givenUp }
            .sortedBy { s -> if (s.id.startsWith(app.nodel.memory.sources.NotesConnector.PREFIX)) 0 else 1 }
        val source = waiting.firstOrNull { (retryAt[it.id] ?: 0L) <= now }
            ?: return@withLock waiting.mapNotNull { retryAt[it.id] }.minOrNull() ?: Long.MAX_VALUE
        val errors = try {
            memory.use { m -> m.learnSource(source.id, NodelMemory.USER, limit = 1) }.also { u ->
                if (u.errors.isEmpty()) Log.i(TAG, "source ${source.id}: ${u.relations.size} fact(s), ${u.endedFacts.size} ended, " +
                    "${u.preferenceChanges.size} preference(s) by ${model.lastModel}" +
                    (if (u.dropped.isEmpty() && u.unsupported.isEmpty()) "" else "; not stored: ${u.dropped.size} not allowed, ${u.unsupported.size} unquoted"))
            }.errors
        } catch (e: CancellationException) {
            throw e   // the app left the foreground mid-call: the part stays waiting, untouched
        } catch (e: Exception) {
            listOf("${e.javaClass.simpleName}: ${e.message}")
        }
        if (errors.isEmpty()) { rests = 0; attempts -= source.id; retryAt -= source.id; afterLearned(); return@withLock 0 }
        val failure = model.lastFailure ?: AiFailure.OTHER
        val tries = (attempts[source.id] ?: 0) + 1
        val error = errors.joinToString("; ").take(300)
        when (afterFailure(failure, tries)) {
            AfterFailure.WAIT_FOR_NODEL -> {
                Log.i(TAG, "learning waits for Nodel to be opened: the phone won't start the model in the background")
                return@withLock Long.MAX_VALUE
            }
            AfterFailure.REST -> {
                val rest = (60_000L shl rests.coerceAtMost(4)).coerceAtMost(15 * 60_000L); rests++
                restUntil = now + rest
                Log.w(TAG, "learning resting ${rest / 1000} s: ${failure.name.lowercase().replace('_', ' ')}")
                return@withLock restUntil
            }
            AfterFailure.GIVE_UP -> {
                attempts[source.id] = tries
                givenUp += source.id
                Log.w(TAG, "source ${source.id}: learning given up after $tries tries: $error")
            }
            AfterFailure.TRY_AGAIN -> {
                attempts[source.id] = tries
                retryAt[source.id] = now + backoff(failure, tries)
                Log.w(TAG, "source ${source.id}: $error; trying again in ${backoff(failure, tries) / 1000} s")
            }
        }
        0
    }

    /** What learning does after a part failed (see [afterFailure]). */
    enum class AfterFailure {
        /** Android won't start the model with Nodel in the background: no try counted, no rest; the background job stops. */
        WAIT_FOR_NODEL,
        /** The model is busy, rate-limited or not ready: nothing wrong with this part; the whole queue rests. */
        REST,
        /** The part failed: try it again later. */
        TRY_AGAIN,
        /** Skip its source until the app starts again or its text changes. */
        GIVE_UP,
    }

    /**
     * The sources saved only in part. Memory saves a source in steps (the source with its text's fingerprint, then each
     * part, then marks the parts as waiting to be learned), not at once; stopped in between, a source has no part, or
     * parts marked neither waiting nor learned. Either way the same text saved again counts as unchanged, so it would
     * never be learned. Nothing was learned from such a source, so saving it again from scratch loses nothing.
     *
     * @return Their ids, e.g. "note-42"; empty if every source is whole.
     */
    private suspend fun halfSaved(): Set<String> = memory.use { m ->
        m.client.db.runRaw(HALF_SAVED, mapOf("user" to NodelMemory.USER)).mapNotNull { it["id"] as? String }.toSet()
    }

    /** Every source in memory, newest first, with how many parts wait to be learned. */
    suspend fun sources(): List<Source> = memory.use { m -> m.sources(NodelMemory.USER) }

    /** How many parts of all sources wait to be learned (0 when memory has learned everything). */
    suspend fun pending(): Int = sources().sumOf { it.pending }

    companion object {
        const val TAG = "NodelMemory"
        // A source with no part, or with a part neither waiting (extracted = false) nor learned (true).
        private val HALF_SAVED = """
            MATCH (:User {id: ${'$'}user})-[:HAS_CONVERSATION]->(c:Source)
            OPTIONAL MATCH (c)-[:HAS_MESSAGE]->(m:Message)
            WITH c, count(m) AS parts, sum(CASE WHEN m IS NOT NULL AND m.extracted IS NULL THEN 1 ELSE 0 END) AS unmarked
            WHERE parts = 0 OR unmarked > 0
            RETURN c.source_id AS id
        """.trimIndent()
        const val MAX_ATTEMPTS = 6
        /** How long learning waits before looking again while captured notes are being sorted. */
        private const val YIELD_MS = 2_000L
        /** Failures of the model's availability, not of a part. */
        private val RESTING = setOf(AiFailure.BUSY, AiFailure.QUOTA, AiFailure.MODEL_UNAVAILABLE)

        /**
         * What learning does after a part failed.
         *
         * @param tries How many times this part has failed, counting this one, e.g. 1.
         */
        fun afterFailure(failure: AiFailure, tries: Int): AfterFailure = when {
            failure == AiFailure.BACKGROUND_BLOCKED -> AfterFailure.WAIT_FOR_NODEL
            failure in RESTING -> AfterFailure.REST
            // A safety refusal comes back the same every time (the model runs at temperature 0): don't retry it.
            failure == AiFailure.POLICY || tries >= MAX_ATTEMPTS -> AfterFailure.GIVE_UP
            else -> AfterFailure.TRY_AGAIN
        }

        /**
         * How long to wait before trying a failed part again, in milliseconds.
         *
         * @param attempts How many tries have failed so far, e.g. 1 after the first failure.
         */
        fun backoff(failure: AiFailure, attempts: Int): Long = when (failure) {
            AiFailure.BUSY, AiFailure.QUOTA -> (120_000L shl (attempts - 1).coerceIn(0, 3)).coerceAtMost(15 * 60_000L)
            AiFailure.BACKGROUND_BLOCKED -> 5_000L
            AiFailure.MODEL_UNAVAILABLE -> 5 * 60_000L
            AiFailure.POLICY, AiFailure.OTHER -> 30_000L * attempts
        }
    }
}
