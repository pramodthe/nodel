package app.brain2.memory.sources

import android.util.Log
import app.brain2.core.ai.AiFailure
import app.brain2.core.privacy.NameSpotter
import app.brain2.memory.Brain2ChatModel
import app.brain2.memory.Brain2Memory
import app.brain2.memory.NameBook
import app.brain2.memory.OnDeviceOnly
import io.github.pramodthe.relatememory.memory.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Keeps memory's sources in step with the user's own things (notes, documents, the calendar, starred contacts), and
 * learns from them a part at a time.
 *
 * Saving is immediate and costs no model call: a source is searchable as soon as it is saved. Learning (people,
 * places, facts and preferences, each fact quoting the words that state it) happens later in [step], one part per
 * call, with memory's own model: the cloud model with every name hidden, or the phone's model (Qwen). A source about
 * health is only ever learned on the phone.
 *
 * Every call uses [Brain2Memory.USER], the same memory user the ADK agent reads (its service shares one memory across
 * apps), so the agent sees every source.
 *
 * @param memory The memory file.
 * @param model Memory's model, to know why a learning call failed.
 * @param names The name book: names found in a source are hidden in every later cloud request.
 * @param connectors Where the sources come from, e.g. the notes connector.
 * @param enabled Read on every sync: whether a connector is switched on. A connector that is off has its sources
 *     forgotten.
 */
class SourceSync(
    private val memory: Brain2Memory,
    private val model: Brain2ChatModel,
    private val names: NameBook,
    private val connectors: List<Connector>,
    private val enabled: (Connector) -> Boolean = { true },
) {
    private val learning = Mutex()
    // A busy or rate-limited model fails every source alike: then nothing is tried until this time (epoch ms).
    @Volatile private var restUntil = 0L
    private var rests = 0
    // Per source: failed tries, when to try again, and the ones given up (a refusal would repeat). Brain2 per run.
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
        // Every capitalised word inside a sentence is a name to hide in any later cloud request, from now on.
        names.add(NameSpotter.capitalised(item.text))
        val result = memory.use { m ->
            m.addSource(item.id, item.text, Brain2Memory.USER, kind = item.kind, title = item.title, author = item.author,
                createdAt = item.createdAt, metadata = if (item.onPhoneOnly) mapOf(ON_PHONE to "true") else emptyMap(), extract = false)
        }
        if (result.changed) {
            givenUp -= item.id; attempts -= item.id; retryAt -= item.id
            Log.i(TAG, "source ${item.id} (${item.kind}): ${result.parts.size} part(s) saved" +
                (result.removed?.let { r -> "; forgot ${r.factsRemoved} fact(s) of the old text" } ?: "") +
                if (item.onPhoneOnly) ", learned on the phone (health)" else "")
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
        val r = memory.use { m -> m.deleteSource(id, Brain2Memory.USER) }
        Log.i(TAG, "source $id forgotten: ${r.factsRemoved} fact(s) removed, ${r.factsRestored} current again, " +
            "${r.preferencesRemoved} preference(s), ${r.entitiesRemoved.size} name(s)")
    }

    /**
     * Brings every connector's sources up to date: saves each item (unchanged ones cost nothing) and forgets the
     * sources of items that are gone, or of a connector that is switched off. A connector that can't be read right now
     * (no permission) is left as it is.
     *
     * @return How many sources were saved new or changed, and how many were forgotten.
     */
    suspend fun sync(): Pair<Int, Int> {
        var saved = 0; var forgotten = 0
        val have = sources()
        for (c in connectors) {
            val mine = have.filter { it.id.startsWith(c.prefix) }.map { it.id }.toSet()
            val items = if (enabled(c)) c.items() ?: continue else emptyList()
            for (item in items) if (put(item)) saved++
            for (gone in mine - items.map { it.id }.toSet()) { remove(gone); forgotten++ }
        }
        Log.i(TAG, "sync: $saved source(s) saved, $forgotten forgotten")
        return saved to forgotten
    }

    /**
     * Learns one waiting part of one source, if one is due.
     *
     * Call it again and again from one place: the background job ([SourceLearnWorker]) and, while Brain2 is open, the
     * foreground drainer; a lock keeps them to one part at a time. Cloud learning first checks the part's names with
     * the phone's model. A failed part waits and
     * is tried again (minutes for a busy or rate-limited model); after [MAX_ATTEMPTS] tries, or a refusal that would
     * repeat, its source is skipped until the app starts again or its text changes.
     *
     * @param now The current time, epoch milliseconds.
     * @return 0 if a part was handled (call again), otherwise when the next one is due (epoch milliseconds), or
     *     [Long.MAX_VALUE] if nothing waits.
     */
    suspend fun step(now: Long = System.currentTimeMillis()): Long = learning.withLock {
        if (now < restUntil) return@withLock restUntil
        // What the user wrote comes first, then the calendar and contacts.
        val waiting = sources().filter { it.pending > 0 && it.id !in givenUp }
            .sortedBy { s -> if (s.id.startsWith(app.brain2.memory.sources.NotesConnector.PREFIX)) 0 else 1 }
        val source = waiting.firstOrNull { (retryAt[it.id] ?: 0L) <= now }
            ?: return@withLock waiting.mapNotNull { retryAt[it.id] }.minOrNull() ?: Long.MAX_VALUE
        val onPhone = source.metadata[ON_PHONE] == "true"
        val errors = try {
            withContext(if (onPhone) OnDeviceOnly() else EmptyCoroutineContext) {
                memory.use { m -> m.learnSource(source.id, Brain2Memory.USER, limit = 1) }
            }.also { u ->
                if (u.errors.isEmpty()) Log.i(TAG, "source ${source.id}: ${u.relations.size} fact(s), ${u.endedFacts.size} ended, " +
                    "${u.preferenceChanges.size} preference(s) by ${model.lastModel}" +
                    (if (u.dropped.isEmpty() && u.unsupported.isEmpty()) "" else "; not stored: ${u.dropped.size} not allowed, ${u.unsupported.size} unquoted"))
            }.errors
        } catch (e: CancellationException) {
            throw e   // the app left the foreground mid-call: the part stays waiting, untouched
        } catch (e: Exception) {
            listOf("${e.javaClass.simpleName}: ${e.message}")
        }
        if (errors.isEmpty()) { rests = 0; attempts -= source.id; retryAt -= source.id; return@withLock 0 }
        val failure = model.lastFailure ?: AiFailure.OTHER
        if (failure in RESTING) {
            // Nothing wrong with this part: leave it waiting and rest the queue.
            val rest = (60_000L shl rests.coerceAtMost(4)).coerceAtMost(15 * 60_000L); rests++
            restUntil = now + rest
            Log.w(TAG, "learning resting ${rest / 1000} s: ${failure.name.lowercase().replace('_', ' ')}")
            return@withLock restUntil
        }
        val tries = (attempts[source.id] ?: 0) + 1
        attempts[source.id] = tries
        val error = errors.joinToString("; ").take(300)
        // A safety refusal comes back the same every time (the model runs at temperature 0): don't retry it.
        if (failure == AiFailure.POLICY || tries >= MAX_ATTEMPTS) {
            givenUp += source.id
            Log.w(TAG, "source ${source.id}: learning given up after $tries tries: $error")
        } else {
            retryAt[source.id] = now + backoff(failure, tries)
            Log.w(TAG, "source ${source.id}: $error; trying again in ${backoff(failure, tries) / 1000} s")
        }
        0
    }

    /** Every source in memory, newest first, with how many parts wait to be learned. */
    suspend fun sources(): List<Source> = memory.use { m -> m.sources(Brain2Memory.USER) }

    /** How many parts of all sources wait to be learned (0 when memory has learned everything). */
    suspend fun pending(): Int = sources().sumOf { it.pending }

    /** The memory conversations of the sources about health, whose words must never reach the cloud (see HealthGuard). */
    suspend fun healthSessions(): List<String> = sources().filter { it.metadata[ON_PHONE] == "true" }.map { it.sessionId }

    companion object {
        const val TAG = "Brain2Memory"
        const val MAX_ATTEMPTS = 6
        /** Metadata on a source that must be learned on the phone only (health). */
        const val ON_PHONE = "onPhone"
        /** Failures of the model's availability, not of a part. */
        private val RESTING = setOf(AiFailure.BUSY, AiFailure.QUOTA, AiFailure.MODEL_UNAVAILABLE, AiFailure.CLOUD_UNAVAILABLE, AiFailure.BACKGROUND_BLOCKED)

        /**
         * How long to wait before trying a failed part again, in milliseconds.
         *
         * @param attempts How many tries have failed so far, e.g. 1 after the first failure.
         */
        fun backoff(failure: AiFailure, attempts: Int): Long = when (failure) {
            AiFailure.BUSY, AiFailure.QUOTA -> (120_000L shl (attempts - 1).coerceIn(0, 3)).coerceAtMost(15 * 60_000L)
            AiFailure.BACKGROUND_BLOCKED -> 5_000L
            AiFailure.MODEL_UNAVAILABLE -> 5 * 60_000L
            AiFailure.CLOUD_UNAVAILABLE -> 10 * 60_000L
            AiFailure.POLICY, AiFailure.OTHER -> 30_000L * attempts
        }
    }
}
