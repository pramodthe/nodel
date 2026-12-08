package app.nodel.finance

import android.content.Context
import android.util.Log
import app.nodel.core.ai.Decider
import app.nodel.core.data.NodelDatabase
import app.nodel.memory.NodelMemory
import app.nodel.memory.SourceLinks
import app.nodel.memory.OntologyRules
import io.github.pramodthe.relatememory.providers.ChatModel
import io.github.pramodthe.relatememory.providers.Embedder
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Finance's part of the memory graph: the user's spending, bills, income, payments, loans, regular payments, savings and
 * warranties as typed nodes (`assets/memory/finance-ontology.yaml`, enforced by Relate), each linked to the person or
 * organization memory knows it is with, and each repayment to the loan or invoice it settles.
 *
 * From notes: every amount ("£60") is found by rule ([MoneyText]) and d1 says what it is to the user (bought, a bill,
 * income, received, lent, owed, paid back, a payment, a regular payment, savings) in one pass: d1 chooses, it never
 * writes, so an amount can't be invented and "Lent Jonah £60" can't come out as the user owing him. Who it is with is a
 * name memory knows, found in the sentence (then the one before, then the note); dates and invoice numbers are read by
 * rule. From documents: receipts, bills and warranty cards, from the fields Nodel already read.
 *
 * Rebuilt from the notes and documents on each [sync]: they stay the source; a sync during which d1 can't read every
 * amount (its engine can't start while Nodel is in the background) changes nothing. Limits: chat messages aren't read (only
 * notes and documents), and a repayment settles a loan only when the person and the amount match.
 */
class FinanceGraph(
    private val context: Context,
    private val memory: NodelMemory,
    private val db: NodelDatabase,
    private val decider: Decider,
    private val llm: ChatModel,
    private val embedder: Embedder,
) {
    /** What d1 can say an amount is, each with what it means (d1 reads the words). */
    enum class Kind(val means: String) {
        PURCHASE("The user bought something and paid this amount for it (a receipt, a shop, something they bought)."),
        PRICE("A price or cost someone mentions, which the user did not pay themselves."),
        REGULAR("A regular payment that repeats, per month or per week: rent, a membership, a subscription, a share of rent."),
        INCOME("Money the user charges or will earn for their work: a fee agreed, an invoice they sent to a client."),
        RECEIVED("Money the user was paid or received from someone."),
        LENT("Money the user lent to someone else, who now owes it back to the user."),
        OWES("Money the user owes to someone else and has not paid back yet."),
        REPAID("Money the user paid back to someone they owed."),
        PAYMENT("A one-off payment the user makes or must make to someone: a deposit, a fee, a share of a cost."),
        SAVED("Money the user put into savings."),
    }

    /** What one [sync] wrote. */
    data class Synced(val records: Int, val linked: Int, val settled: Int, val refused: Int, val sourced: Int = 0)

    private data class Who(val name: String, val type: String)
    private data class Rec(val kind: Kind, val amount: Double, val on: LocalDate, val what: String, val source: Long,
                           val due: LocalDate? = null, val invoice: String? = null, val per: String? = null, val cancelled: Boolean = false,
                           var who: String? = null, val purpose: String? = null)

    /** Held while the nodes are rebuilt, so answers ([FinanceAsk]) never read them half written. */
    internal val lock = Mutex()
    // The inputs of the last full sync and what it wrote: the same notes, documents and names rebuild nothing.
    private var last: Pair<Int, Synced>? = null
    // d1's answer for each amount in its sentence, so a re-sync asks only about new sentences.
    private val kinds = HashMap<String, Kind>()
    private var unread = 0

    /**
     * Rebuilds Finance's nodes from the notes and documents on the phone.
     *
     * @return The counts written (the last sync's, when nothing changed since); null if memory or Finance's rules couldn't
     *   be set up, or d1 couldn't read every amount (then nothing was changed).
     */
    suspend fun sync(): Synced? = lock.withLock {
        try {
            if (!OntologyRules.ensure(context, memory, ONTOLOGY, "Spending", llm, embedder)) return@withLock null
            val docs = db.docs().stored()
            val docIds = docs.map { it.noteId }.toSet()
            val allNotes = db.notes().timeline().first().filter { it.id !in docIds }
            val notes = allNotes.filter { MoneyText.hasAmount(it.text) }
            val known = memory.use { m ->
                m.client.db.runRaw("MATCH (e:Entity {user_id: \$u}) WHERE e.type IN ['PERSON', 'ORGANIZATION'] AND e.name <> 'user' " +
                    "RETURN e.name AS name, e.type AS type", mapOf("u" to NodelMemory.USER))
            }.mapNotNull { r -> (r["name"] as? String)?.takeIf { it.length >= 3 }?.let { Who(it, r["type"] as? String ?: "") } }
            val inputs = listOf(allNotes.map { it.id to it.text.hashCode() }, docs.map { Triple(it.noteId, it.type, it.total) }, known).hashCode()
            last?.takeIf { it.first == inputs }?.let { return@withLock it.second.also { Log.i(TAG, "Finance's graph is up to date") } }
            val records = notes.flatMap { n -> fromNote(n.id, n.text, date(n.noteDate) ?: return@flatMap emptyList(), known) }
            // d1 couldn't read some amount (its engine can't start while Nodel is in the background): keep the graph as it
            // is rather than replace it with a part of it, and try again later.
            if (unread > 0) {
                Log.i(TAG, "d1 couldn't read $unread amount(s); Finance's graph left as it was")
                unread = 0
                return@withLock null
            }
            // An invoice that names a person ("Sent Gemma… invoice #017") is the client's that a note with its number names.
            // A sentence that says the number and the client ("Halcyon still haven't paid invoice #017") wins over a guess
            // from the whole note; notes without an amount count too.
            val sentences = allNotes.flatMap { n -> n.text.split(Regex("(?<=[.!?])\\s+|\\n+")) }
            val bySentence = sentences.mapNotNull { s -> MoneyText.invoiceNumber(s)?.let { num -> named(listOf(s), known, ORG_ONLY)?.let { num to it.name } } }.toMap()
            val byNote = allNotes.mapNotNull { n ->
                Regex("#(\\d{2,6})").find(n.text)?.let { m -> named(listOf(n.text), known, ORG_ONLY)?.let { m.groupValues[1] to it.name } }
            }.toMap()
            val clients = byNote + bySentence
            records.filter { it.kind == Kind.INCOME && it.invoice != null }.forEach { r -> clients[r.invoice]?.let { r.who = it } }
            write(records, docs, known).also { last = inputs to it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't sync Finance's graph", e)
            null
        }
    }

    // A note's amounts, each as d1 reads it, with who it is with and when it is due.
    private suspend fun fromNote(id: Long, text: String, on: LocalDate, known: List<Who>): List<Rec> {
        // The same kind and amount twice in a note ("Desk lamp £24.00 … TOTAL £24.00") is one record; "£40 each" (a price)
        // and "I owe her £40" are two.
        val seen = HashSet<Pair<Kind, Double>>()
        return MoneyText.amounts(text).mapNotNull { a ->
            val kind = kind(a) ?: return@mapNotNull null
            if (!seen.add(kind to a.value)) return@mapNotNull null
            // The note's own words around it: the sentence before for what it is about, the one after for when it is due
            // ("Lent Jonah £60… He says he'll pay me back on payday, the 28th.").
            val after = a.after?.takeIf { it.length < 160 && "£" !in it }
            val what = listOfNotNull(a.before?.takeIf { it.length < 140 }, a.sentence, after).joinToString(" ").take(360)
            val order = if (kind in setOf(Kind.INCOME, Kind.RECEIVED, Kind.PURCHASE)) ORG_FIRST else PERSON_FIRST
            val who = named(listOfNotNull(a.sentence, a.before, text), known, order)?.name
            Rec(kind, a.value, on, what, id, due = MoneyText.due(a.sentence, on) ?: after?.let { MoneyText.due(it, on) }, invoice = MoneyText.invoiceNumber(a.sentence),
                per = MoneyText.period(a.sentence), cancelled = MoneyText.cancelled(text), who = who, purpose = MoneyText.purpose(a))
        }
    }

    private suspend fun kind(a: MoneyText.Amount): Kind? {
        val key = a.sentence + "|" + a.written
        kinds[key]?.let { return it }
        val p = runCatching {
            decider.choose("In the user's diary: \"${a.sentence.replace('\n', ' ')}\"\nThe amount: ${a.written.trimEnd(',')}",
                QUESTION, Kind.entries.associate { it.name to it.means })
        }.onFailure { Log.w(TAG, "d1 couldn't read an amount: ${it.message}") }.getOrNull() ?: run { unread++; return null }
        val best = p.maxByOrNull { it.value }?.key?.let { k -> Kind.entries.firstOrNull { it.name == k } } ?: return null
        kinds[key] = best
        return best
    }

    private suspend fun write(records: List<Rec>, docs: List<app.nodel.core.data.DocRow>, known: List<Who>): Synced = memory.use { m ->
        val g = m.client.db
        var refused = 0; var linked = 0
        fun run(cypher: String, params: Map<String, Any?>): List<Map<String, Any?>>? =
            runCatching { g.runRaw(cypher, params) }.onFailure {
                refused++; Log.w(TAG, "refused by Finance's rules: ${it.message?.lineSequence()?.firstOrNull()}")
            }.getOrNull()
        g.runRaw("MATCH (n) WHERE n:Spending OR n:Bill OR n:Income OR n:Payment OR n:Loan OR n:Regular OR n:Saving OR n:Warranty DETACH DELETE n", emptyMap())
        fun link(rel: String, who: String?): String = if (who == null) "" else
            "WITH x OPTIONAL MATCH (e:Entity {user_id: \$user, name: \$who}) FOREACH (_ IN CASE WHEN e IS NULL THEN [] ELSE [1] END | CREATE (x)-[:$rel]->(e)) " +
                "RETURN e IS NOT NULL AS linked"
        for (r in records) {
            val base = mapOf("amount" to r.amount, "on" to r.on.toString(), "what" to r.what, "source" to r.source, "user" to NodelMemory.USER,
                "who" to r.who, "due" to r.due?.toString())
            val (create, rel) = when (r.kind) {
                Kind.PURCHASE, Kind.PRICE -> "CREATE (x:Spending {amount: \$amount, on: date(\$on), what: \$what, source: \$source, price_only: ${r.kind == Kind.PRICE}})" to "AT"
                Kind.INCOME -> "CREATE (x:Income {amount: \$amount, on: date(\$on), what: \$what, source: \$source}) " +
                    "SET x.invoice = \$invoice, x.due = CASE WHEN \$due IS NULL THEN null ELSE date(\$due) END" to "FOR_CLIENT"
                Kind.RECEIVED, Kind.REPAID, Kind.PAYMENT -> "CREATE (x:Payment {amount: \$amount, on: date(\$on), what: \$what, source: \$source, " +
                    "received: ${r.kind == Kind.RECEIVED}, repayment: ${r.kind == Kind.REPAID}})" to "WITH"
                Kind.LENT, Kind.OWES -> "CREATE (x:Loan {amount: \$amount, on: date(\$on), what: \$what, source: \$source, lent: ${r.kind == Kind.LENT}}) " +
                    "SET x.due = CASE WHEN \$due IS NULL THEN null ELSE date(\$due) END" to "BETWEEN"
                Kind.REGULAR -> "CREATE (x:Regular {amount: \$amount, on: date(\$on), what: \$what, source: \$source, cancelled: ${r.cancelled}}) SET x.per = \$per" to null
                Kind.SAVED -> "CREATE (x:Saving {amount: \$amount, on: date(\$on), what: \$what, source: \$source})" to null
            }
            val rows = run(create + " SET x.purpose = \$purpose " + (rel?.let { link(it, r.who) }?.ifEmpty { null } ?: "RETURN false AS linked"),
                base + mapOf("invoice" to r.invoice, "per" to r.per, "purpose" to r.purpose))
            if (rows?.firstOrNull()?.get("linked") == true) linked++
        }
        // Documents: receipts are spending, bills are bills, warranty cards are warranties, each with its shop or sender.
        for (d in docs) {
            val on = date(d.docDate ?: d.noteDate) ?: continue
            val who = d.merchant?.let { merchant(it, known) }
            val what = listOfNotNull(d.title, d.merchant).joinToString(" — ")
            val amount = d.total?.replace(Regex("[^0-9.]"), "")?.toDoubleOrNull()
            // What a receipt was for: its item, from the title Nodel read ("Receipt for a kettle from Argos" → "a kettle").
            val item = d.title?.takeIf { it.startsWith("Receipt for ", ignoreCase = true) }?.substring("Receipt for ".length)?.substringBefore(" from ")
            val p = mapOf("amount" to amount, "on" to on.toString(), "what" to what, "source" to d.noteId, "user" to NodelMemory.USER, "who" to who, "item" to item)
            val rows = when (d.type) {
                "receipt" -> amount?.let { run("CREATE (x:Spending {amount: \$amount, on: date(\$on), what: \$what, source: \$source, price_only: false}) " +
                    "SET x.purpose = \$item " +
                    (link("AT", who).ifEmpty { "RETURN false AS linked" }), p) }
                "invoice", "bill" -> amount?.let { run("CREATE (x:Bill {amount: \$amount, on: date(\$on), what: \$what, source: \$source}) " +
                    "SET x.due = CASE WHEN \$due IS NULL THEN null ELSE date(\$due) END " +
                    (link("BILLED_BY", who).ifEmpty { "RETURN false AS linked" }), p + mapOf("due" to MoneyText.due(d.text, on)?.toString())) }
                "warranty" -> {
                    val product = Regex("(?im)^\\s*product:\\s*(.+)$").find(d.text)?.groupValues?.get(1)?.trim() ?: d.title ?: "a product"
                    val bought = Regex("(?i)date of purchase:\\s*(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(d.text)?.let { mm ->
                        runCatching { LocalDate.of(mm.groupValues[3].toInt(), mm.groupValues[2].toInt(), mm.groupValues[1].toInt()) }.getOrNull()
                    } ?: on
                    val until = MoneyText.warrantyYears(d.text)?.let { bought.plusYears(it.toLong()) }
                    run("CREATE (x:Warranty {product: \$product, purchased: date(\$bought), source: \$source}) " +
                        "SET x.until = CASE WHEN \$until IS NULL THEN null ELSE date(\$until) END " + (link("SOLD_BY", who).ifEmpty { "RETURN false AS linked" }),
                        p + mapOf("product" to product, "bought" to bought.toString(), "until" to until?.toString()))
                }
                else -> null
            }
            if (rows?.firstOrNull()?.get("linked") == true) linked++
        }
        // A repayment settles the loan it pays back (same person and amount, made before it); money received settles the
        // client's invoice of that amount (an invoice first, then a fee agreed).
        val settled = (g.runRaw("""
            MATCH (p:Payment {repayment: true})-[:WITH]->(e:Entity)<-[:BETWEEN]-(l:Loan {lent: false})
            WHERE l.amount = p.amount AND l.on <= p.on AND NOT EXISTS { MATCH (:Payment)-[:REPAYS]->(l) }
            WITH p, l ORDER BY l.on LIMIT 50
            CREATE (p)-[:REPAYS]->(l) RETURN count(*) AS n
        """.trimIndent(), emptyMap()).firstOrNull()?.get("n") as? Number)?.toInt() ?: 0
        val paid = g.runRaw("""
            MATCH (p:Payment {received: true})-[:WITH]->(e:Entity)<-[:FOR_CLIENT]-(i:Income)
            WHERE i.amount = p.amount AND i.on <= p.on AND NOT EXISTS { MATCH (:Payment)-[:PAYS]->(i) } AND NOT EXISTS { MATCH (p)-[:PAYS]->(:Income) }
            WITH p, i ORDER BY CASE WHEN i.invoice IS NULL THEN 1 ELSE 0 END, i.on
            WITH p, head(collect(i)) AS i
            CREATE (p)-[:PAYS]->(i) RETURN count(*) AS n
        """.trimIndent(), emptyMap()).firstOrNull()?.get("n") as? Number
        // Each record joined to the note or document it was read from.
        val sourced = SourceLinks.link(g, listOf("Spending", "Bill", "Income", "Payment", "Loan", "Regular", "Saving", "Warranty"), "source")
        Synced(records.size + docs.count { it.type in setOf("receipt", "invoice", "bill", "warranty") }, linked, settled + (paid?.toInt() ?: 0), refused, sourced)
            .also { Log.i(TAG, "Finance's graph: $it") }
    }

    companion object {
        const val TAG = "NodelFinance"
        const val ONTOLOGY = "memory/finance-ontology.yaml"
        private const val QUESTION = "What is this amount to the user?"
        private val ORG_FIRST = listOf("ORGANIZATION", "PERSON")
        private val PERSON_FIRST = listOf("PERSON", "ORGANIZATION")
        private val ORG_ONLY = listOf("ORGANIZATION")

        private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()

        // A name memory knows in [texts] (the sentence, the one before, the note): of the first type in [order] found
        // anywhere in them, the one in the nearest text, mentioned first ("Sent Halcyon invoice #014…" is Halcyon's,
        // though the note also names "the tea range team").
        private fun named(texts: List<String>, known: List<Who>, order: List<String>): Who? {
            for (t in order) for (text in texts) {
                val hits = known.filter { it.type == t }.mapNotNull { w ->
                    Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(w.name) + "(?![\\p{L}\\p{N}])").find(text)?.let { w to it.range.first }
                }
                hits.minWithOrNull(compareBy({ it.second }, { -it.first.name.length }))?.let { return it.first }
            }
            return null
        }

        // The entity a document's printed merchant is ("WAITROSE & PARTNERS" → Waitrose), if memory knows it.
        private fun merchant(printed: String, known: List<Who>): String? {
            val m = printed.lowercase().replace("&", " ").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            return known.filter { it.type == "ORGANIZATION" }.firstOrNull { w ->
                val k = w.name.lowercase()
                m == k || (k.length >= 4 && Regex("(?<![a-z])" + Regex.escape(k) + "(?![a-z])").containsMatchIn(m)) || (m.length >= 4 && k.startsWith(m))
            }?.name
        }
    }
}
