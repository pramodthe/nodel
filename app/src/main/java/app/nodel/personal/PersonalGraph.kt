package app.nodel.personal

import android.content.Context
import android.util.Log
import app.nodel.core.data.NodelDatabase
import app.nodel.memory.NodelMemory
import app.nodel.memory.SourceLinks
import app.nodel.memory.OntologyRules
import app.nodel.personal.PersonalText.Kind
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Personal's part of the memory graph: the details the user looks up word for word (ID and reference numbers,
 * passwords and codes, phone numbers and emails, addresses, expiry dates, blood group and allergies) as typed nodes
 * (`assets/memory/personal-ontology.yaml`, enforced by Relate), each linked to the person or organization memory knows
 * it belongs to or came from.
 *
 * Every value is copied by code from the note or document ([PersonalText]); no model writes it, so a number can't lose
 * a digit or gain a character. Rebuilt from the notes and documents on each [sync]: they stay the source. Limits: only
 * details written with their label nearby are found, and chat messages aren't read.
 */
class PersonalGraph(
    private val context: Context,
    private val memory: NodelMemory,
    private val db: NodelDatabase,
    private val llm: ChatModel,
    private val embedder: Embedder,
) {
    /** What one [sync] wrote. */
    data class Synced(val details: Int, val linked: Int, val refused: Int, val sourced: Int = 0)

    private data class Rec(val d: PersonalText.Detail, val whose: String, val on: LocalDate, val source: Long, val context: String,
                           val document: String?, val issuer: String?)

    /** Held while the nodes are rebuilt, so answers ([PersonalAsk]) never read them half written. */
    internal val lock = Mutex()
    // The inputs of the last full sync and what it wrote: the same notes and documents rebuild nothing.
    private var last: Pair<Int, Synced>? = null

    /**
     * Rebuild Personal's nodes from the notes and documents on the phone.
     *
     * @return The counts written (the last sync's, when nothing changed since); null if memory or Personal's rules
     *   couldn't be set up.
     */
    suspend fun sync(): Synced? = lock.withLock {
        try {
            if (!OntologyRules.ensure(context, memory, ONTOLOGY, "Identifier", llm, embedder)) return@withLock null
            val docs = db.docs().stored()
            val docIds = docs.map { it.noteId }.toSet()
            val notes = db.notes().timeline().first().filter { it.id !in docIds }
            val inputs = listOf(notes.map { it.id to it.text.hashCode() }, docs.map { it.noteId to it.text.hashCode() }).hashCode()
            last?.takeIf { it.first == inputs }?.let { return@withLock it.second.also { Log.i(TAG, "Personal's graph is up to date") } }
            val records = notes.flatMap { n ->
                val on = date(n.noteDate) ?: return@flatMap emptyList()
                PersonalText.details(n.text).map { Rec(it, it.whose, on, n.id, n.text.take(400), null, null) }
            } + docs.flatMap { d ->
                val on = date(d.docDate ?: d.noteDate) ?: return@flatMap emptyList()
                val issuer = d.merchant?.let(::shown)
                // A document's title and first lines say what it is ("Contents insurance: renewal confirmation").
                val head = listOfNotNull(d.title, issuer, d.text.lines().filter { it.isNotBlank() }.take(3).joinToString(" · ")).joinToString(" — ")
                PersonalText.details(d.text, document = true).map { x ->
                    Rec(x, if (x.whose == PersonalText.ISSUER) issuer ?: "the sender" else x.whose, on, d.noteId, head.take(400), d.title, issuer)
                }
            }
            write(records).also { last = inputs to it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sync Personal's graph", e)
            null
        }
    }

    private suspend fun write(records: List<Rec>): Synced = memory.use { m ->
        val g = m.client.db
        var refused = 0; var linked = 0
        g.runRaw("MATCH (n) WHERE n:Identifier OR n:Secret OR n:ContactPoint OR n:Address OR n:Expiry OR n:MedicalDetail DETACH DELETE n", emptyMap())
        for (r in records) {
            val label = when (r.d.kind) {
                Kind.NUMBER -> "Identifier"; Kind.SECRET -> "Secret"; Kind.CONTACT -> "ContactPoint"
                Kind.ADDRESS -> "Address"; Kind.EXPIRY -> "Expiry"; Kind.MEDICAL -> "MedicalDetail"
            }
            // Who it belongs to (a contact's person) or came from (a number's or a renewal's issuer), when memory knows them.
            val (rel, to) = when (r.d.kind) {
                Kind.CONTACT -> "CONTACT_OF" to r.whose.takeIf { it != PersonalText.ME }
                Kind.NUMBER -> "ISSUED_BY" to r.issuer
                Kind.EXPIRY -> "RENEWS_WITH" to r.issuer
                else -> null to null
            }
            val cypher = "CREATE (x:$label {label: \$label, value: \$value, whose: \$whose, sentence: \$sentence, on: date(\$on), source: \$source}) " +
                "SET x.context = \$context, x.document = \$document, x.issuer = \$issuer" +
                (if (r.d.kind == Kind.CONTACT) ", x.medium = \$medium" else "") +
                (if (r.d.kind == Kind.EXPIRY) ", x.until = date(\$until), x.trigger = \$trigger" else "") + " " +
                (if (rel != null && to != null) "WITH x OPTIONAL MATCH (e:Entity {user_id: \$user}) WHERE e.key = \$key OR \$key IN coalesce(e.alias_keys, []) " +
                    "WITH x, head(collect(e)) AS e FOREACH (_ IN CASE WHEN e IS NULL THEN [] ELSE [1] END | CREATE (x)-[:$rel]->(e)) RETURN e IS NOT NULL AS linked"
                else "RETURN false AS linked")
            val rows = runCatching {
                g.runRaw(cypher, mapOf("label" to r.d.label, "value" to r.d.value, "whose" to r.whose, "sentence" to r.d.sentence, "on" to r.on.toString(),
                    "source" to r.source, "context" to r.context, "document" to r.document, "medium" to r.d.medium, "until" to r.d.until?.toString(),
                    "trigger" to r.d.trigger, "issuer" to r.issuer, "user" to NodelMemory.USER, "key" to to?.trim()?.lowercase()))
            }.onFailure { refused++; Log.w(TAG, "refused by Personal's rules: ${it.message?.lineSequence()?.firstOrNull()}") }.getOrNull()
            if (rows?.firstOrNull()?.get("linked") == true) linked++
        }
        // Each detail joined to the note or document it was read from.
        val sourced = SourceLinks.link(g, listOf("Identifier", "Secret", "ContactPoint", "Address", "Expiry", "MedicalDetail"), "source")
        Synced(records.size - refused, linked, refused, sourced).also { Log.i(TAG, "Personal's graph: $it") }
    }

    companion object {
        const val TAG = "NodelPersonal"
        const val ONTOLOGY = "memory/personal-ontology.yaml"

        private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()

        /** "SEAFRONT DENTAL PRACTICE", as a card prints it, shown as "Seafront Dental Practice". */
        internal fun shown(name: String): String = if (name.length > 3 && name == name.uppercase() && name.any(Char::isLetter))
            name.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else name
    }
}
