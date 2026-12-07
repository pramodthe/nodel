package app.nodel.finance

import android.util.Log
import app.nodel.core.ai.Decider
import app.nodel.memory.NodelMemory
import java.time.LocalDate
import kotlinx.coroutines.sync.withLock
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Questions about the user's money, answered from Finance's part of the memory graph ([FinanceGraph]): "Who owes me
 * money?", "Which invoice hasn't Halcyon paid?", "How much did I spend at Argos?", "What will my share of the rent be?".
 *
 * Each answer is one of a few graph functions ([Fn]) over the typed records and their links (who a loan is with, which
 * payment settled it). d1 chooses the function among those that apply to what the question names; code fills in the
 * person, place, month, invoice number or topic from the graph's own names and the question's words, and writes the
 * answer from the records, so every amount is copied from a note or a document. When nothing matches, it says so ("I
 * don't have any spending at Tesco") instead of answering from something else.
 */
class FinanceAsk(private val memory: NodelMemory, private val decider: Decider, private val graph: FinanceGraph) {
    enum class Fn { SPENT_AT, SPENT_IN, COST_OF, BILL, OWED_TO_ME, OWED_BY_ME, INCOME, INVOICE, REGULAR, PAYMENT, SAVINGS, WARRANTY }

    /** An answer, and the function that made it. */
    data class Answer(val text: String, val fn: Fn)

    /** What a question names: a person or organization in the graph, an unknown place ("at Tesco"), a month, an invoice number, and its topic words. */
    internal data class Args(val who: String?, val placeAsked: String?, val month: Int?, val invoice: String?, val topic: List<String>)

    internal data class Rec(val kind: String, val amount: Double, val on: LocalDate, val due: LocalDate?, val what: String, val who: String?,
                            val invoice: String?, val lent: Boolean?, val received: Boolean?, val repayment: Boolean?, val cancelled: Boolean?,
                            val per: String?, val priceOnly: Boolean?, val settledOn: LocalDate?)

    private data class Warranty(val product: String, val purchased: LocalDate?, val until: LocalDate?, val shop: String?)

    /**
     * The answer to [question] from Finance's graph.
     *
     * @return The answer; null when the question isn't about the user's money or the graph holds none.
     */
    suspend fun answer(question: String): Answer? {
        val q = question.lowercase().replace('’', '\'')
        val (recs, warranties) = load()
        if (recs.isEmpty() && warranties.isEmpty()) return null
        val args = args(q, recs.mapNotNull { it.who }.distinct() + warranties.mapNotNull { it.shop })
        val aboutRecords = args.topic.isNotEmpty() && HOW_MUCH.containsMatchIn(q) && recs.any { r -> args.topic.any { it in r.what.lowercase() } }
        if (!MONEY.containsMatchIn(q) && !aboutRecords) return null
        // A membership, account or card number, a PIN or a password is a personal detail, not money (personal/PersonalAsk).
        if (ID_ASKED.containsMatchIn(q)) return null
        // A reason ("Why did I cancel the gym?") is in the notes' words, not in the records.
        if (q.trimStart().startsWith("why")) return null
        if (app.nodel.agent.device.DeviceRules.isRetrieval(question)) return null
        // Who pays the user: "How much did Halcyon pay for…" is income when Halcyon is a client.
        val clients = recs.filter { it.kind == "Income" || it.received == true }.mapNotNull { it.who }.toSet()
        val fn = choose(question, args, args.who in clients) ?: return null
        Log.i(TAG, "\"$question\" → $fn $args")
        return run(fn, args, q, recs, warranties)
    }

    // Read under the graph's lock: a rebuild deletes and rewrites the nodes.
    private suspend fun load(): Pair<List<Rec>, List<Warranty>> = graph.lock.withLock { memory.use { m ->
        val db = m.client.db
        val recs = db.runRaw("""
            MATCH (r) WHERE r:Spending OR r:Bill OR r:Income OR r:Payment OR r:Loan OR r:Regular OR r:Saving
            OPTIONAL MATCH (r)-[:AT|BILLED_BY|FOR_CLIENT|WITH|BETWEEN]->(e:Entity)
            OPTIONAL MATCH (s:Payment)-[:REPAYS|PAYS]->(r)
            RETURN labels(r)[0] AS kind, r.amount AS amount, toString(r.on) AS on, toString(r.due) AS due, r.what AS what, e.name AS who,
                   r.invoice AS invoice, r.lent AS lent, r.received AS received, r.repayment AS repayment, r.cancelled AS cancelled,
                   r.per AS per, r.price_only AS price, toString(s.on) AS settled
        """.trimIndent(), emptyMap()).mapNotNull { r ->
            Rec(r["kind"] as? String ?: return@mapNotNull null, (r["amount"] as? Number)?.toDouble() ?: return@mapNotNull null,
                d(r["on"]) ?: return@mapNotNull null, d(r["due"]), r["what"] as? String ?: "", (r["who"] as? String)?.let(::shown), r["invoice"] as? String,
                r["lent"] as? Boolean, r["received"] as? Boolean, r["repayment"] as? Boolean, r["cancelled"] as? Boolean, r["per"] as? String,
                r["price"] as? Boolean, d(r["settled"]))
        }.sortedBy { it.on }
        val warranties = db.runRaw("MATCH (w:Warranty) OPTIONAL MATCH (w)-[:SOLD_BY]->(e:Entity) " +
            "RETURN w.product AS product, toString(w.purchased) AS purchased, toString(w.until) AS until, e.name AS shop", emptyMap())
            .mapNotNull { r -> Warranty(r["product"] as? String ?: return@mapNotNull null, d(r["purchased"]), d(r["until"]), (r["shop"] as? String)?.let(::shown)) }
        recs to warranties
    } }

    // d1 chooses among the functions that apply; each option says what it answers.
    private suspend fun choose(question: String, a: Args, client: Boolean): Fn? {
        val who = a.who ?: a.placeAsked
        val q = question.lowercase().replace('’', '\'')
        // Debts and income are offered only when the question has words for them: "Which invoice hasn't Halcyon paid?"
        // is about income, not money the user owes.
        val owing = OWING.containsMatchIn(q)
        val earning = EARNING.containsMatchIn(q) || a.invoice != null || (client && PAY.containsMatchIn(q))
        // Which way a debt runs, when the words say: "pay me back" is owed to the user, "pay Priya back" by the user.
        val toMe = TO_ME.containsMatchIn(q)
        val byMe = BY_ME.containsMatchIn(q)
        val options = buildMap {
            val spending = SPENDING.containsMatchIn(q) || a.placeAsked != null
            if (spending) put(Fn.SPENT_AT, "What the user spent at a shop or place${who?.let { ": $it" }.orEmpty()}")
            if (spending) a.month?.let { put(Fn.SPENT_IN, "What the user spent in ${month(it)}: their purchases that month") }
            if (!earning && (spending || HOW_MUCH.containsMatchIn(q))) put(Fn.COST_OF, "What one thing cost: the price of something the user bought or someone mentioned")
            if (BILLS.containsMatchIn(q)) put(Fn.BILL, "A household bill the user was sent (energy, water, phone, council tax): its amount and date")
            if (owing && !earning && !(byMe && !toMe)) put(Fn.OWED_TO_ME, "Who owes the user money: money the user lent, and when it will be paid back")
            if (owing && !earning && !(toMe && !byMe)) put(Fn.OWED_BY_ME, "Money the user owes or owed someone, and whether the user paid it back")
            if (earning) put(Fn.INCOME, "Money the user earns or was paid by a client: fees, invoices sent, totals, what is paid and unpaid, salary")
            a.invoice?.let { put(Fn.INVOICE, "Invoice #$it: its amount, when it was due, and whether it is paid") }
            if (REGULARS.containsMatchIn(q)) put(Fn.REGULAR, "Regular payments every month or week (rent, a share of rent, memberships, subscriptions), and which were cancelled")
            if (PAYMENTS.containsMatchIn(q) || (!earning && !owing && PAY.containsMatchIn(q))) put(Fn.PAYMENT, "A one-off payment the user made to someone, such as a deposit")
            if (SAVINGS_WORDS.containsMatchIn(q)) put(Fn.SAVINGS, "Money the user put into savings")
            if (WARRANTIES.containsMatchIn(q)) put(Fn.WARRANTY, "A warranty or guarantee: what it covers and until when")
        }
        // No function fits: Ask answers from the notes. One fits: no need to ask d1.
        if (options.isEmpty()) return null
        if (options.size == 1) return options.keys.first()
        val p = runCatching { if (decider.isInstalled()) decider.choose("Question: $question", QUESTION, options.mapKeys { it.key.name }) else null }
            .getOrNull() ?: return null
        Log.i(TAG, "d1: ${p.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key} %.2f".format(it.value) }}")
        return p.maxByOrNull { it.value }?.key?.let { Fn.valueOf(it) }
    }

    private fun run(fn: Fn, a: Args, q: String, recs: List<Rec>, warranties: List<Warranty>): Answer {
        // Records about the question's topic: all of one or two topic words in the record's words, at least half of more
        // ("my train to London" is not Jonah's "train back to Leeds").
        fun topical(rs: List<Rec>) = if (a.topic.isEmpty()) rs else rs.filter { r ->
            val hits = a.topic.count { it in r.what.lowercase() }
            if (a.topic.size < 3) hits == a.topic.size else hits * 2 >= a.topic.size
        }
        val spending = recs.filter { it.kind == "Spending" }
        return when (fn) {
            Fn.SPENT_AT -> {
                val place = a.who ?: a.placeAsked ?: a.topic.firstOrNull { t -> spending.any { t in it.what.lowercase() } }
                    ?: return Answer("I don't have that shop in your notes or receipts.", fn)
                val at = spending.filter { it.priceOnly != true && (it.who == place || place.lowercase() in it.what.lowercase()) }
                val name = at.firstNotNullOfOrNull { it.who } ?: place.replaceFirstChar { it.uppercase() }
                if (at.isEmpty()) Answer("I don't have any spending at $name in your notes or receipts.", fn)
                else Answer("At $name you spent £${money(at.sumOf { it.amount })}: ${and(at.map { "£${money(it.amount)} on ${date(it.on)} (“${it.what.take(90)}”)" })}.", fn)
            }
            Fn.SPENT_IN -> {
                val m = a.month ?: return Answer("Which month do you mean?", fn)
                val inMonth = spending.filter { it.priceOnly != true && it.on.monthValue == m && it.on.year == latestYear(recs, m) }
                if (inMonth.isEmpty()) Answer("I don't have any spending in ${month(m)}.", fn)
                else Answer("In ${month(m)} you spent £${money(inMonth.sumOf { it.amount })}: " +
                    "${and(inMonth.map { "£${money(it.amount)} ${place(it)}on ${date(it.on)} (“${it.what.take(70)}”)" })}.", fn)
            }
            Fn.COST_OF -> {
                val hit = topical(recs.filter { it.kind != "Income" && it.received != true }).takeIf { a.topic.isNotEmpty() }.orEmpty()
                if (hit.isEmpty()) Answer("I don't have what that cost in your notes or receipts.", fn)
                else Answer(hit.joinToString(" ") { "£${money(it.amount)}${it.per?.let { p -> " a $p" }.orEmpty()}${if (it.priceOnly == true) " (a price you noted)" else ""}${if (it.cancelled == true && it.kind == "Regular") " (cancelled)" else ""} on ${date(it.on)}: “${it.what}”" }, fn)
            }
            Fn.BILL -> {
                val bills = recs.filter { it.kind == "Bill" }
                val hit = if (a.topic.isEmpty()) bills else bills.filter { b -> a.topic.any { it in b.what.lowercase() || it in (b.who ?: "").lowercase() } }
                when {
                    hit.isNotEmpty() -> Answer(hit.joinToString(" ") { "Your ${it.who ?: "bill"} bill of ${date(it.on)} came to £${money(it.amount)}" +
                        (it.due?.let { d -> ", due ${date(d)}" }.orEmpty()) + "." }, fn)
                    bills.isEmpty() -> Answer("I don't have any bills in your documents.", fn)
                    else -> Answer("I don't have a ${a.topic.joinToString(" ")} bill. Your bills: ${and(bills.map { "${it.who ?: "a bill"} £${money(it.amount)} (${date(it.on)})" })}.", fn)
                }
            }
            Fn.OWED_TO_ME, Fn.OWED_BY_ME -> {
                val toMe = fn == Fn.OWED_TO_ME
                val loans = recs.filter { it.kind == "Loan" && (a.who == null || it.who == a.who) }
                // Owed to the user: what is still open, and with a person named, what they paid back too.
                val mine = loans.filter { it.lent == toMe && (!toMe || a.who != null || it.settledOn == null) }
                val other = loans.filter { it.lent == !toMe }
                when {
                    mine.isNotEmpty() -> Answer(mine.joinToString(" ") { loan(it) }, fn)
                    // Nothing that way round, but a debt with that person the other way ("Did I lend Priya money?" when
                    // the user owed Priya): say so, and give that one.
                    a.who != null && other.isNotEmpty() -> Answer((if (toMe) "I don't have you lending ${a.who} money. " else "I don't have you owing ${a.who} money. ") +
                        other.joinToString(" ") { loan(it) }, fn)
                    toMe -> Answer("I don't have anyone owing you money${a.who?.let { " (from $it)" }.orEmpty()}.", fn)
                    else -> Answer("I don't have any money you owe${a.who?.let { " $it" }.orEmpty()}.", fn)
                }
            }
            Fn.INCOME -> {
                val client = a.who
                val income = recs.filter { it.kind == "Income" && (client == null || it.who == client) }
                val received = recs.filter { it.kind == "Payment" && it.received == true && (client == null || it.who == client) }
                val invoices = income.filter { it.invoice != null }
                val salary = Regex("\\b(?:salary|wage|wages|pay ?slip|take-home)\\b").containsMatchIn(q)
                if (income.isEmpty() && received.isEmpty()) return Answer("I don't have any income${client?.let { " from $it" }.orEmpty()} in your notes.", fn)
                // A topic ("for the website icons") picks out the fees and invoices about it; none about it is said.
                val about = if (a.topic.isEmpty()) emptyList() else topical(income + received)
                if (about.isNotEmpty()) return Answer(about.joinToString(" ") { r ->
                    when {
                        r.kind == "Payment" -> "${r.who ?: "A client"} paid you £${money(r.amount)} on ${date(r.on)}."
                        r.invoice != null -> "Invoice #${r.invoice}${r.who?.let { " to $it" }.orEmpty()}: £${money(r.amount)}, sent ${date(r.on)}" +
                            (r.settledOn?.let { "; paid on ${date(it)}." } ?: ("; not paid yet" + (r.due?.let { d -> ", due ${date(d)}" }.orEmpty()) + "."))
                        else -> "£${money(r.amount)}${r.who?.let { " from $it" }.orEmpty()} (noted ${date(r.on)}): “${own(r)}”"
                    }
                }, fn)
                buildString {
                    if (a.topic.isNotEmpty()) append("I don't have income for “${a.topic.joinToString(" ")}” in your notes. What I have: ")
                    if (salary) append("I don't have your salary in your notes. ")
                    if (received.isNotEmpty()) append("${client ?: "Clients"} paid you £${money(received.sumOf { it.amount })}: ${and(received.map { "£${money(it.amount)} on ${date(it.on)}" })}. ")
                    if (invoices.isNotEmpty()) append("You invoiced ${client ?: "them"} £${money(invoices.sumOf { it.amount })} in total: " +
                        and(invoices.map { i -> "#${i.invoice} £${money(i.amount)} (" + (i.settledOn?.let { "paid ${date(it)}" } ?: "unpaid" + (i.due?.let { d -> ", due ${date(d)}" }.orEmpty())) + ")" }) + ".")
                }.trim().let { Answer(it, fn) }
            }
            Fn.INVOICE -> {
                val num = a.invoice ?: return Answer("Which invoice number do you mean?", fn)
                val all = recs.filter { it.kind == "Income" && it.invoice != null }
                val i = all.firstOrNull { it.invoice == num }
                    ?: return Answer("I don't have an invoice #$num. Your invoices are ${and(all.map { "#${it.invoice}" })}.", fn)
                Answer("Invoice #$num${i.who?.let { " to $it" }.orEmpty()}: £${money(i.amount)}, sent ${date(i.on)}" +
                    (i.due?.let { ", due ${date(it)}" }.orEmpty()) + (i.settledOn?.let { "; paid on ${date(it)}." } ?: "; not paid yet."), fn)
            }
            Fn.REGULAR -> {
                val cancelledOnly = Regex("\\bcancel").containsMatchIn(q)
                val regular = recs.filter { it.kind == "Regular" && (!cancelledOnly || it.cancelled == true) }
                // A topic ("the Kemp Town rent") also brings what else the notes say about it: a share, a deposit.
                val about = if (a.topic.isEmpty()) regular else topical(recs.filter { it.kind == "Regular" || it.kind == "Payment" || it.kind == "Spending" })
                val shown = if (cancelledOnly) regular else about.ifEmpty { regular }
                if (shown.isEmpty()) Answer(if (cancelledOnly) "I don't have any regular payments you cancelled." else "I don't have any regular payments in your notes.", fn)
                else Answer(shown.joinToString(" ") { r ->
                    "£${money(r.amount)}${r.per?.let { " a $it" }.orEmpty()}${if (r.cancelled == true && r.kind == "Regular") " (cancelled)" else ""}, ${date(r.on)}: “${r.what}”"
                }, fn)
            }
            Fn.PAYMENT -> {
                // Paying back a debt is a debt's answer (owed by me), not a payment's.
                val out = recs.filter { it.kind == "Payment" && it.received == false && it.repayment != true }
                // To the person named first ("give Rosa"), then about the topic, then all of them; "How much have I paid…"
                // keeps only those the notes say were made, when there are some.
                val found = out.filter { a.who != null && it.who == a.who }.ifEmpty { topical(out) }.ifEmpty { out }
                val made = found.filter { MADE.containsMatchIn(own(it).lowercase()) }
                val payments = if (Regex("\\b(?:paid|pay|gave|give|sent)\\b").containsMatchIn(q) && made.isNotEmpty()) made else found
                if (payments.isEmpty()) Answer("I don't have that payment in your notes.", fn)
                // "Paid Rosa my half…" was made; "She needs a £300 holding deposit by 6 November" is only asked for.
                else Answer(payments.joinToString(" ") { p ->
                    if (MADE.containsMatchIn(own(p).lowercase())) "You paid ${p.who ?: "someone"} £${money(p.amount)} on ${date(p.on)}: “${own(p)}”"
                    else "A payment of £${money(p.amount)}${p.due?.let { ", due ${date(it)}" }.orEmpty()} (noted ${date(p.on)}): “${own(p)}”"
                }, fn)
            }
            Fn.SAVINGS -> {
                val saved = recs.filter { it.kind == "Saving" }
                if (saved.isEmpty()) Answer("I don't have any savings in your notes.", fn)
                else Answer("You put ${and(saved.map { "£${money(it.amount)} into savings on ${date(it.on)}" })}.", fn)
            }
            Fn.WARRANTY -> {
                val hit = if (a.topic.isEmpty()) warranties else warranties.filter { w -> a.topic.any { it in w.product.lowercase() } }.ifEmpty { warranties }
                if (hit.isEmpty()) Answer("I don't have a warranty in your documents.", fn)
                else Answer(hit.joinToString(" ") { w -> "Your ${w.product} warranty${w.shop?.let { " from $it" }.orEmpty()}" +
                    (w.until?.let { " runs until ${date(it)}" } ?: " doesn't say until when") + (w.purchased?.let { " (bought ${date(it)})" }.orEmpty()) + "." }, fn)
            }
        }
    }

    companion object {
        const val TAG = "NodelFinanceAsk"
        private const val QUESTION = "Which of these answers the question?"
        private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        // Words of a question about the user's money.
        internal val MONEY = Regex("\\b(?:spend|spent|spending|cost|costs|price|paid|pay|paying|payments?|owe|owes|owed|lent|lend|borrow\\w*|invoice\\w*|settle\\w*|" +
            "bills?|rent|deposit|savings?|saved|subscriptions?|membership|warranty|guarantee|salary|income|earn\\w*|money|fees?)\\b|£")
        private val ID_ASKED = Regex("\\b(?:membership|account|policy|reference|card|customer|member|sort) (?:number|no\\.?|code)\\b|\\b(?:pin|password|passcode)\\b")
        private val HOW_MUCH = Regex("\\bhow much\\b")
        private val MADE = Regex("\\b(?:paid|sent|gave|transferred)\\b")
        // Words for each kind of money question: d1 is offered a function only when the question has words for it.
        private val OWING = Regex("\\b(?:owe|owes|owed|owing|lent|lend|borrow\\w*|debt|settle\\w*)\\b|\\bpa(?:y|id|ying) (?:\\w+ ){1,2}back\\b")
        private val EARNING = Regex("\\b(?:invoice\\w*|client|earn\\w*|income|salary|wages?|fees?)\\b|\\bpa(?:id|y|ying) me\\b(?! back)")
        private val BILLS = Regex("\\b(?:bills?|energy|electric\\w*|gas|water|phone|broadband|council tax|utilit\\w*)\\b")
        private val WARRANTIES = Regex("\\b(?:warrant\\w*|guarantee\\w*)\\b")
        private val SAVINGS_WORDS = Regex("\\bsav(?:e|ed|ing|ings)\\b")
        private val REGULARS = Regex("\\b(?:rent|month\\w*|week\\w*|membership|subscri\\w*|regular|cancel\\w*)\\b")
        private val SPENDING = Regex("\\b(?:spend|spent|spending|buy|bought|purchas\\w*|shop\\w*|receipt|cost|costs|costing|price)\\b")
        private val PAYMENTS = Regex("\\b(?:deposit|payments?)\\b")
        private val PAY = Regex("\\b(?:pay|paid|paying|pays)\\b")
        internal val TO_ME = Regex("\\b(?:owes? me|owing me|pa(?:y|id|ying) me back|(?:i|did i|have i) lent|(?:i|did i) lend|lend (?!me\\b)\\w+)\\b")
        internal val BY_ME = Regex("\\b(?:i owe|i owed|do i owe|did i owe|i borrowed|borrowed from|pa(?:y|id|ying) (?!me\\b)\\w+ back|pa(?:y|id) back)\\b")

        // The sentence of [r]'s words that holds its amount ("She needs a £300 holding deposit…"), not the ones around it.
        private fun own(r: Rec): String {
            val digits = r.amount.toLong().toString()
            return r.what.split(Regex("(?<=[.!?])\\s+")).firstOrNull { "£" in it && digits in it.replace(",", "") } ?: r.what
        }
        private val STOP = setOf("how", "much", "did", "does", "do", "was", "were", "is", "are", "the", "a", "an", "my", "me", "i", "i'm", "what", "which", "who",
            "when", "will", "be", "for", "of", "to", "at", "in", "on", "and", "have", "has", "had", "so", "far", "total", "back", "still", "that", "this", "it",
            "until", "under", "from", "with", "any", "anything", "get", "got", "put", "into", "towards", "share", "your", "you", "there", "much", "many",
            "spend", "spent", "cost", "price", "paid", "pay", "payments", "payment", "owe", "owes", "money", "bill", "bills", "invoice", "invoiced",
            "regular", "cancelled", "membership", "savings", "warranty", "rent", "deposit", "salary", "come", "came", "receipt", "shop", "shopping",
            "due", "what's", "who's", "when's", "where's", "how's", "i've", "i'd", "i'll", "fee", "fees", "earn", "earned", "income", "client",
            "clients", "made", "make", "give", "gave", "went", "go", "goes", "settle", "settled", "up", "lend", "lent", "borrow", "borrowed", "owed", "owing", "anyone", "someone", "each",
            "december", "january", "february", "march", "april", "june", "july", "august", "september", "october", "november", "hasn't", "haven't", "isn't")

        /** What [q] names: a person or organization from [names], an unknown place after "at", a month, an invoice number, and its topic words. */
        internal fun args(q: String, names: List<String>): Args {
            val who = names.filter { n -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n.lowercase()) + "(?![\\p{L}\\p{N}])").containsMatchIn(q) }.maxByOrNull { it.length }
            val placeAsked = if (who == null) Regex("\\bat ([a-z][\\w'&-]+(?: [a-z][\\w'&-]+)?)").find(q)?.groupValues?.get(1)
                ?.takeIf { it !in setOf("the moment", "all", "home", "work", "once") }?.replaceFirstChar { it.uppercase() } else null
            val month = MONTHS.indexOfFirst { m -> if (m == "may") Regex("\\b(?:in|of|during) may\\b").containsMatchIn(q) else Regex("\\b$m\\b").containsMatchIn(q) }
                .takeIf { it >= 0 }?.plus(1)
            val invoice = Regex("(?:#|\\binvoice (?:no\\.? |number )?#?)(\\d{2,6})\\b").find(q)?.groupValues?.get(1)
            val namedWords = who?.lowercase()?.split(' ').orEmpty().toSet()
            val topic = q.split(Regex("[^a-z0-9'-]+")).filter { it.length >= 3 && it !in STOP && it !in namedWords && !it.all(Char::isDigit) && it != invoice }
            return Args(who, placeAsked, month, invoice, topic)
        }

        // One debt, either way round, with when it was paid back.
        private fun loan(l: Rec): String = when {
            l.lent == true && l.settledOn != null -> "${l.who ?: "Someone"} borrowed £${money(l.amount)} on ${date(l.on)} and paid you back on ${date(l.settledOn)}."
            l.lent == true -> "${l.who ?: "Someone"} owes you £${money(l.amount)}, lent on ${date(l.on)}" + (l.due?.let { "; due back ${date(it)}" }.orEmpty()) + ": “${l.what}”"
            else -> "You owed ${l.who ?: "someone"} £${money(l.amount)} (${date(l.on)})" +
            (l.settledOn?.let { " and paid it back on ${date(it)}." } ?: ", and you haven't paid it back yet.")
        }

        // "LIGHTHOUSE HOME STORE", as a receipt prints it, shown as "Lighthouse Home Store".
        private fun shown(name: String): String = if (name.length > 3 && name == name.uppercase() && name.any(Char::isLetter))
            name.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else name

        private fun d(v: Any?): LocalDate? = (v as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        private fun date(d: LocalDate): String = d.format(DAY)
        private fun month(m: Int) = MONTHS[m - 1].replaceFirstChar { it.uppercase() }
        private fun money(v: Double): String = if (v == Math.floor(v)) "%,d".format(Locale.UK, v.toLong()) else "%,.2f".format(Locale.UK, v)
        private fun place(r: Rec) = r.who?.let { "at $it " }.orEmpty()
        private fun latestYear(recs: List<Rec>, m: Int) = recs.filter { it.on.monthValue == m }.maxOfOrNull { it.on.year } ?: LocalDate.now().year
        private fun and(items: List<String>): String = when (items.size) {
            0 -> ""; 1 -> items[0]; else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
        }
    }
}
