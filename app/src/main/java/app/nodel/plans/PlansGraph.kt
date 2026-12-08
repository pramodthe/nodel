package app.nodel.plans

import android.content.Context
import android.util.Log
import app.nodel.core.ai.Decider
import app.nodel.core.data.NodelDatabase
import app.nodel.memory.NodelMemory
import app.nodel.memory.OntologyRules
import app.nodel.memory.SourceLinks
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * Plans' part of the memory graph: what the user has coming up and who promised what, as typed nodes
 * (`assets/memory/plans-ontology.yaml`, enforced by Relate): a [Kind.PLAN] with its day and time, a promise the user made
 * ([Kind.MY_PROMISE]) or was made ([Kind.THEIR_PROMISE]), and a [Kind.DEADLINE], each linked to the people memory knows
 * and to its note.
 *
 * [PlanText] finds each sentence with a day or a promise and reads the day against the note's date; d1 says what it is;
 * code reads who it is with, by or to from the names memory knows in it (or in the sentence before, for "He says he'll
 * pay me back"). The notes' answers had turned round who promised whom ("You promised Tom… to visit Mum"): here who
 * made a promise and to whom are fields. Rebuilt from the notes and documents on each [sync]. Limits: English; a
 * promise's "what" is the note's own clause, trimmed by rule.
 */
class PlansGraph(
    private val context: Context,
    private val memory: NodelMemory,
    private val db: NodelDatabase,
    private val decider: Decider,
    private val llm: ChatModel,
    private val embedder: Embedder,
) {
    /** What each sentence with a day or a promise is, as d1 chooses it, with what each choice means. */
    enum class Kind(val means: String) {
        PLAN("Something happening on that day that the user goes to or takes part in: a lunch, a meeting, an appointment, a viewing, an opening, a visit."),
        MY_PROMISE("Something the user promised, agreed or said they would do for someone, e.g. send something, visit, design something, give an answer."),
        THEIR_PROMISE("Something another person or organization said they would do for the user, e.g. pay the user back, hold something for them."),
        DEADLINE("Something the user needs to do by that day, e.g. send money, get something done."),
        PAST("Something that already happened before the note was written."),
        NONE("None of these: the day or the promise is only background."),
    }

    /** What one [sync] wrote. */
    data class Synced(val plans: Int, val promises: Int, val deadlines: Int, val linked: Int, val refused: Int, val sourced: Int = 0)

    internal data class Rec(val kind: Kind, val what: String, val on: LocalDate?, val at: String?, val month: Boolean, val said: String?,
                            val sentence: String, val written: LocalDate, val source: Long, val people: List<String>, val by: String?, val to: String?,
                            val context: String? = null)

    /** Held while the nodes are rebuilt, so answers ([PlansAsk]) never read them half written. */
    internal val lock = Mutex()
    private var last: Pair<Int, Synced>? = null
    // d1's answer for each sentence and its day, so a re-sync asks only about new ones.
    private val kinds = HashMap<String, Kind>()
    private var unread = 0

    /**
     * Rebuilds Plans' nodes from the notes and documents on the phone.
     *
     * @return The counts written (the last sync's, when nothing changed since); null if memory or Plans' rules couldn't
     *   be set up, or d1 couldn't read every sentence (then nothing was changed).
     */
    suspend fun sync(): Synced? = lock.withLock {
        try {
            if (!OntologyRules.ensure(context, memory, ONTOLOGY, "Promise", llm, embedder)) return@withLock null
            val notes = db.notes().timeline().first()
            val docs = db.docs().stored().associateBy { it.noteId }
            val known = memory.use { m ->
                m.client.db.runRaw("MATCH (e:Entity {user_id: \$u}) WHERE e.type IN ['PERSON', 'ORGANIZATION', 'LOCATION'] AND e.name <> 'user' " +
                    "RETURN e.name AS name, e.type AS type", mapOf("u" to NodelMemory.USER))
            }.mapNotNull { r -> (r["name"] as? String)?.takeIf { n -> n.length >= 3 }?.let { Known(it, r["type"] as? String == "LOCATION") } }
            val inputs = listOf(notes.map { it.id to it.text.hashCode() }, known).hashCode()
            last?.takeIf { it.first == inputs }?.let { return@withLock it.second.also { Log.i(TAG, "Plans' graph is up to date") } }
            val records = notes.flatMap { n ->
                val written = date(docs[n.id]?.docDate ?: n.noteDate) ?: return@flatMap emptyList()
                // A document's title says what its lines are about ("Appointment card… Seafront Dental Practice").
                fromNote(n.id, n.text, written, known).map { r -> docs[n.id]?.let { d -> r.copy(context = listOfNotNull(d.title, d.merchant).joinToString(" — ")) } ?: r }
            }
            if (unread > 0) {
                Log.i(TAG, "d1 couldn't read $unread sentence(s); Plans' graph left as it was")
                unread = 0
                return@withLock null
            }
            write(records).also { last = inputs to it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sync Plans' graph", e)
            null
        }
    }

    /** The records d1 and the rules make of one note, for a debug probe. */
    internal suspend fun fromNote(id: Long, text: String, written: LocalDate, known: List<Known>): List<Rec> {
        val sentences = PlanText.items(text, written)
        val all = text.split(Regex("(?<!\\b(?:Dr|Mr|Mrs|Ms|Miss|Prof|[A-Z]))(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        return sentences.mapNotNull { item ->
            val kind = kind(item, written) ?: return@mapNotNull null
            if (kind == Kind.NONE || kind == Kind.PAST) return@mapNotNull null
            val before = all.indexOfFirst { item.sentence in it || it in item.sentence }.takeIf { it > 0 }?.let { all[it - 1] }
            val here = names(item.sentence, known)
            val near = here.ifEmpty { before?.let { names(it, known) }.orEmpty() }
            // Only people and organizations make or get promises; a place says where ("she'll hold it" isn't the flat's).
            val persons = near.filterNot { it.place }.map { it.name }.ifEmpty { before?.let { names(it, known) }.orEmpty().filterNot { it.place }.map { it.name } }
            val (by, to) = when (kind) {
                Kind.MY_PROMISE -> PlanWords.ME to (PlanWords.promisedTo(item.sentence, persons) ?: persons.firstOrNull())
                Kind.THEIR_PROMISE -> (persons.firstOrNull() ?: "someone") to PlanWords.ME
                else -> null to null
            }
            val people = near.map { it.name }
            val what = PlanWords.what(item, text) ?: return@mapNotNull null
            Rec(kind, what, item.on, item.at?.toString(), item.month, item.said, item.sentence, written, id, people, by, to)
        }.distinctBy { listOf(it.kind, it.what, it.on) }
    }

    private suspend fun kind(item: PlanText.Item, written: LocalDate): Kind? {
        val key = item.sentence + "|" + item.said
        kinds[key]?.let { return it }
        val state = "In the user's diary, written on $written: \"${item.sentence.replace('\n', ' ').take(400)}\"" +
            (item.said?.let { "\nThe day: $it (${item.on})" } ?: "\nNo day is given.")
        val p = runCatching { decider.choose(state, QUESTION, Kind.entries.associate { it.name to it.means }) }
            .onFailure { Log.w(TAG, "d1 couldn't read a sentence: ${it.message}") }.getOrNull() ?: run { unread++; return null }
        val best = p.maxByOrNull { it.value }?.key?.let { k -> Kind.entries.firstOrNull { it.name == k } } ?: return null
        val low = item.sentence.lowercase().replace('’', '\'')
        val kind = when {
            // "made me promise to finish it", "I promised I'd", "I said I'd": the user's promise, whatever else it reads as.
            STRONG_PROMISE.containsMatchIn(low) && best in setOf(Kind.PLAN, Kind.DEADLINE, Kind.MY_PROMISE) -> Kind.MY_PROMISE
            // No promise without promise words ("my address will be…" isn't one): with a day it is a plan.
            (best == Kind.MY_PROMISE || best == Kind.THEIR_PROMISE) && !item.promise -> if (item.on != null) Kind.PLAN else Kind.NONE
            // A plan or a deadline needs its day; without one it is a promise or nothing.
            item.on == null && (best == Kind.PLAN || best == Kind.DEADLINE) -> Kind.MY_PROMISE.takeIf { item.promise } ?: Kind.NONE
            else -> best
        }
        kinds[key] = kind
        return kind
    }

    /** A name memory knows, and whether it is a place. */
    internal data class Known(val name: String, val place: Boolean)

    // The people and places memory knows that [text] names, in the order written; "Mum" and "Dad" count.
    private fun names(text: String, known: List<Known>): List<Known> {
        val low = text.lowercase().replace('’', '\'')
        val found = known.mapNotNull { k -> Regex("(?<![\\p{L}])" + Regex.escape(k.name.lowercase()) + "(?:'s)?(?![\\p{L}])").find(low)?.let { it.range.first to k } } +
            FAMILY.findAll(low).map { it.range.first to Known(it.groupValues[1].replaceFirstChar(Char::uppercaseChar), false) }
        return found.sortedBy { it.first }.map { it.second }.distinctBy { it.name.lowercase() }
    }

    private suspend fun write(records: List<Rec>): Synced = memory.use { m ->
        val g = m.client.db
        var refused = 0; var linked = 0
        g.runRaw("MATCH (n) WHERE n:Plan OR n:Promise OR n:Deadline DETACH DELETE n", emptyMap())
        for (r in records) {
            val (create, links) = when (r.kind) {
                Kind.PLAN -> "CREATE (x:Plan {what: \$what, on: date(\$on), said: \$said, sentence: \$sentence, written: date(\$written), source: \$source}) " +
                    "SET x.at = \$at, x.month = \$month, x.context = \$context" to r.people.map { "WITH_PERSON" to it }
                Kind.MY_PROMISE, Kind.THEIR_PROMISE -> "CREATE (x:Promise {what: \$what, by: \$by, sentence: \$sentence, written: date(\$written), source: \$source}) " +
                    "SET x.to = \$to, x.said = \$said, x.context = \$context, x.due = CASE WHEN \$on IS NULL THEN null ELSE date(\$on) END" to
                    listOfNotNull(r.to?.takeIf { it != PlanWords.ME }?.let { "PROMISED_TO" to it }, r.by?.takeIf { it != PlanWords.ME }?.let { "PROMISED_BY" to it })
                Kind.DEADLINE -> "CREATE (x:Deadline {what: \$what, due: date(\$on), said: \$said, sentence: \$sentence, written: date(\$written), source: \$source}) SET x.context = \$context" to
                    r.people.take(1).map { "FOR_PERSON" to it }
                else -> continue
            }
            val params = mapOf("context" to r.context, "what" to r.what, "on" to r.on?.toString(), "at" to r.at, "month" to r.month, "said" to r.said, "sentence" to r.sentence,
                "written" to r.written.toString(), "source" to r.source, "by" to r.by, "to" to r.to, "user" to NodelMemory.USER)
            val rows = runCatching {
                g.runRaw("$create WITH x " + links.withIndex().joinToString(" ") { (i, l) ->
                    "OPTIONAL MATCH (e$i:Entity {user_id: \$user}) WHERE e$i.key = \$k$i OR \$k$i IN coalesce(e$i.alias_keys, []) " +
                        "WITH x, head(collect(e$i)) AS e$i FOREACH (_ IN CASE WHEN e$i IS NULL THEN [] ELSE [1] END | CREATE (x)-[:${l.first}]->(e$i)) WITH x"
                } + " RETURN count { (x)-->(:Entity) } AS linked", params + links.withIndex().associate { (i, l) -> "k$i" to l.second.lowercase() })
            }.onFailure { refused++; Log.w(TAG, "refused by Plans' rules: ${it.message?.lineSequence()?.firstOrNull()}") }.getOrNull()
            linked += (rows?.firstOrNull()?.get("linked") as? Number)?.toInt() ?: 0
        }
        val sourced = SourceLinks.link(g, listOf("Plan", "Promise", "Deadline"), "source")
        Synced(records.count { it.kind == Kind.PLAN }, records.count { it.kind == Kind.MY_PROMISE || it.kind == Kind.THEIR_PROMISE },
            records.count { it.kind == Kind.DEADLINE } , linked, refused, sourced).also { Log.i(TAG, "Plans' graph: $it") }
    }

    companion object {
        const val TAG = "NodelPlans"
        const val ONTOLOGY = "memory/plans-ontology.yaml"
        private const val QUESTION = "What is this sentence of the user's diary, at this day?"
        private val FAMILY = Regex("\\b(mum|mom|dad|mother|father|nan|gran|grandma|grandad)\\b")
        private val STRONG_PROMISE = Regex("\\b(?:i promised|promised (?:\\w+ )?(?:i'd|i would|to)|made me promise|i said i'd|i said i would|i agreed|said yes to)\\b")
        private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
    }
}
