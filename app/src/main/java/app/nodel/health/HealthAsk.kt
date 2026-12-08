package app.nodel.health

import android.util.Log
import app.nodel.core.ai.Decider
import app.nodel.memory.NodelMemory
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Questions about the user's lab results and medicines, answered from Health's part of the memory graph
 * ([HealthGraph]): "What was my ferritin in June?", "How has my TSH changed?", "Which pharmacy dispensed my
 * levetiracetam?", "Which of my medicines came from Preston Park Surgery?".
 *
 * Each answer is one of a few fixed graph functions ([Fn]), each a Cypher query. d1 chooses the function among those
 * that apply; code fills in its arguments from the graph's own names (the tests, medicines and places it holds) and a
 * date read by rule ("in June", "in 2025"); code writes the answer from the rows, so every number is copied from a
 * report. When nothing matches ("TSH in 2025", "potassium in November"), the answer says so instead of giving another
 * report's value. Without d1 on the phone, rules choose.
 */
class HealthAsk(private val memory: NodelMemory, private val decider: Decider) {
    /** The graph functions. */
    enum class Fn { RESULT, HISTORY, OUT_OF_RANGE, REPORTS, REPORT, MEDICINE, MEDICINES, FROM_PLACE }

    /**
     * An answer.
     *
     * @property test The test it is about, as printed ("Thyroid Stimulating Hormone (TSH)"), for the test's card.
     */
    data class Answer(val text: String, val fn: Fn, val test: String? = null)

    /** What a question names, from the graph: a test, a medicine, a place, and a time. */
    internal data class Args(val test: String?, val medicine: String?, val place: String?, val month: Int?, val year: Int?)

    private data class Row(val taken: LocalDate, val lab: String?, val test: String, val value: Double, val unit: String?, val low: Double?, val high: Double?)

    /**
     * The answer to [question] from Health's graph.
     *
     * @return The answer; null when the question isn't about the user's lab results or medicines, or the graph holds
     *   none (then Health's other answers, or the notes, take it).
     */
    suspend fun answer(question: String): Answer? {
        // Only questions: "Remind me tomorrow at 8am to take the Keppra refill to the pharmacy" is a reminder to set.
        if (!app.nodel.agent.RouterRules.isQuestion(question)) return null
        val q = question.lowercase().replace('’', '\'')
        val names = memory.use { m ->
            val db = m.client.db
            Triple(
                db.runRaw("MATCH (t:LabResult) RETURN DISTINCT t.test AS test", emptyMap()).mapNotNull { it["test"] as? String },
                db.runRaw("MATCH (x:Medicine) RETURN DISTINCT x.name AS name", emptyMap()).mapNotNull { it["name"] as? String },
                db.runRaw("MATCH (x)-[:DISPENSED_BY|PRESCRIBED_AT|FROM_LAB]->(e:Entity) RETURN DISTINCT e.name AS name", emptyMap()).mapNotNull { it["name"] as? String },
            )
        }
        val (tests, medicines, places) = names
        if (tests.isEmpty() && medicines.isEmpty()) return null
        val args = args(q, tests, medicines, places)
        // A test or a medicine it names, or words about the user's records ("blood test", "prescribed"); a place alone
        // isn't enough ("Where is Boots Pharmacy?"). Food is the health log's, and "find my blood test letter" the
        // document finder's.
        if (args.test == null && args.medicine == null && !RECORDS.containsMatchIn(q)) return null
        if (LabRules.FOOD.containsMatchIn(q) && !RECORDS.containsMatchIn(q)) return null
        if (app.nodel.agent.device.DeviceRules.isRetrieval(question)) return null
        val fn = choose(question, args) ?: return null
        Log.i(TAG, "\"$question\" → $fn $args")
        return when (fn) {
            Fn.RESULT, Fn.HISTORY -> args.test?.let { results(it, args, fn == Fn.HISTORY) }
            Fn.OUT_OF_RANGE, Fn.REPORT -> report(args, onlyOut = fn == Fn.OUT_OF_RANGE)
            Fn.REPORTS -> reports()
            Fn.MEDICINE -> args.medicine?.let { medicine(it, q) }
            Fn.MEDICINES -> allMedicines()
            Fn.FROM_PLACE -> args.place?.let { fromPlace(it) }
        }
    }

    // d1 chooses among the functions that apply to what the question names; each option says what it answers.
    private suspend fun choose(question: String, a: Args): Fn? {
        val time = when { a.month != null -> " in ${MONTHS[a.month - 1].replaceFirstChar { it.uppercase() }}"; a.year != null -> " in ${a.year}"; else -> "" }
        val options = buildMap {
            a.test?.let { t ->
                val short = short(t)
                put(Fn.RESULT, "The $short result$time: one value from one report")
                put(Fn.HISTORY, "How $short has changed over time: every result in order, whether it went up or down, got better or worse")
            }
            put(Fn.OUT_OF_RANGE, "Which blood test results were outside the lab's range$time: high or low, abnormal")
            put(Fn.REPORTS, "The blood test reports themselves: how many there are, when they were taken, which labs did them")
            put(Fn.REPORT, "What one blood test report showed$time: its results")
            a.medicine?.let { put(Fn.MEDICINE, "One medicine, $it: its strength, how often to take it, how many, the repeat date, and which pharmacy dispensed it or where it was prescribed") }
            put(Fn.MEDICINES, "Every medicine on the user's prescriptions")
            a.place?.let { put(Fn.FROM_PLACE, "What came from $it: the medicines it dispensed or prescribed, or the reports it produced") }
        }
        if (!decider.isInstalled()) return rules(question.lowercase(), a)
        val p = runCatching { decider.choose("Question: $question", QUESTION, options.mapKeys { it.key.name }) }.getOrNull()
            ?: return rules(question.lowercase(), a)
        val best = p.maxByOrNull { it.value } ?: return null
        Log.i(TAG, "d1: ${p.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key} %.2f".format(it.value) }}")
        return Fn.valueOf(best.key)
    }

    // Without d1: the plainest reading of the question.
    private fun rules(q: String, a: Args): Fn = when {
        a.test != null && TREND.containsMatchIn(q) -> Fn.HISTORY
        a.test != null -> Fn.RESULT
        a.medicine != null -> Fn.MEDICINE
        a.place != null -> Fn.FROM_PLACE
        OUT.containsMatchIn(q) -> Fn.OUT_OF_RANGE
        Regex("\\b(?:medicines?|medications?|tablets|pills|prescriptions?)\\b").containsMatchIn(q) -> Fn.MEDICINES
        a.month != null -> Fn.REPORT
        else -> Fn.REPORTS
    }

    private suspend fun rows(test: String? = null): List<Row> = memory.use { m ->
        m.client.db.runRaw("""
            MATCH (r:LabReport)-[:HAS_RESULT]->(t:LabResult) WHERE ${'$'}test IS NULL OR t.test = ${'$'}test
            OPTIONAL MATCH (r)-[:FROM_LAB]->(lab:Entity)
            RETURN toString(r.taken) AS taken, lab.name AS lab, t.test AS test, t.value AS value, t.unit AS unit, t.low AS low, t.high AS high
        """.trimIndent(), mapOf("test" to test))
    }.mapNotNull { r ->
        val taken = (r["taken"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
        Row(taken, r["lab"] as? String, r["test"] as? String ?: return@mapNotNull null, (r["value"] as? Number)?.toDouble() ?: return@mapNotNull null,
            r["unit"] as? String, (r["low"] as? Number)?.toDouble(), (r["high"] as? Number)?.toDouble())
    }.sortedBy { it.taken }

    // One result (at a month or a year if the question names one, else the latest with the one before), or every result.
    private suspend fun results(test: String, a: Args, history: Boolean): Answer {
        val all = rows(test)
        val short = short(test)
        if (all.isEmpty()) return Answer("I don't have a $short result in your documents.", if (history) Fn.HISTORY else Fn.RESULT, test)
        val unit = all.last().unit.orEmpty()
        val range = range(all.last())
        if (history) {
            val trend = when { all.size < 2 -> ""; all.last().value > all.first().value -> ": going up"; all.last().value < all.first().value -> ": going down"; else -> ": about the same" }
            val list = and(all.map { "${num(it.value)} on ${date(it.taken)}" })
            val now = flag(all.last())?.let { ", and the latest is $it" } ?: ", and the latest is inside it"
            return Answer("Your $short: $list$trend. The lab's range is $range$now.", Fn.HISTORY, test)
        }
        val scoped = all.filter { (a.month == null || it.taken.monthValue == a.month) && (a.year == null || it.taken.year == a.year) }
        if (a.month != null || a.year != null) {
            val time = if (a.month != null) MONTHS[a.month - 1].replaceFirstChar { it.uppercase() } + (a.year?.let { " $it" } ?: "") else "${a.year}"
            val r = scoped.lastOrNull() ?: return Answer("I don't have a $short result from $time. Your $short results are from " +
                "${and(all.map { date(it.taken) })}.", Fn.RESULT, test)
            return Answer("Your $short on ${date(r.taken)} was ${num(r.value)} $unit, ${status(r)}.".replace("  ", " "), Fn.RESULT, test)
        }
        val r = all.last()
        val before = all.dropLast(1).lastOrNull()?.let { " Before that, on ${date(it.taken)}, it was ${num(it.value)}." }.orEmpty()
        return Answer("Your $short was ${num(r.value)} $unit on ${date(r.taken)}${r.lab?.let { " ($it)" }.orEmpty()}, ${status(r)}.$before".replace("  ", " "), Fn.RESULT, test)
    }

    // One report (at a month or year if named, else the latest): every result, or only those outside the lab's range.
    private suspend fun report(a: Args, onlyOut: Boolean): Answer? {
        val byReport = rows().groupBy { it.taken to it.lab }.toList().sortedBy { it.first.first }
        if (byReport.isEmpty()) return null
        val fn = if (onlyOut) Fn.OUT_OF_RANGE else Fn.REPORT
        val scoped = byReport.filter { (k, _) -> (a.month == null || k.first.monthValue == a.month) && (a.year == null || k.first.year == a.year) }
        val (key, results) = scoped.lastOrNull() ?: return Answer("I don't have a blood test from " +
            "${a.month?.let { MONTHS[it - 1].replaceFirstChar { c -> c.uppercase() } } ?: a.year}. Your reports are from " +
            "${and(byReport.map { date(it.first.first) })}.", fn)
        val out = results.filter { flag(it) != null }
        val head = "Your blood test of ${date(key.first)}${key.second?.let { " ($it)" }.orEmpty()}"
        val outside = out.joinToString(", ") { "${short(it.test)} ${num(it.value)} (${flag(it)})" }
        return Answer(when {
            out.isEmpty() -> "$head: all ${results.size} results were inside the lab's range."
            onlyOut -> "$head: ${out.size} of ${results.size} results were outside the lab's range: $outside."
            else -> "$head had ${results.size} results; outside the lab's range: $outside."
        }, fn)
    }

    private suspend fun reports(): Answer? {
        val byReport = rows().groupBy { it.taken to it.lab }.keys.sortedBy { it.first }
        if (byReport.isEmpty()) return null
        val byLab = byReport.groupBy { it.second ?: "a lab" }.entries.joinToString(", and ") { (lab, rs) -> "${and(rs.map { date(it.first) })} from $lab" }
        val n = byReport.size
        return Answer("You have $n blood test report${if (n == 1) "" else "s"}: $byLab. The latest is from ${date(byReport.last().first)}.", Fn.REPORTS)
    }

    private data class Rx(val name: String, val strength: String?, val form: String?, val directions: String?, val quantity: Long?,
                          val dispensed: LocalDate?, val repeat: LocalDate?, val pharmacy: String?, val surgery: String?)

    private suspend fun prescriptions(name: String? = null, place: String? = null): List<Rx> = memory.use { m ->
        m.client.db.runRaw("""
            MATCH (p:Prescription)-[:PRESCRIBES]->(x:Medicine) WHERE ${'$'}name IS NULL OR x.name = ${'$'}name
            OPTIONAL MATCH (p)-[:DISPENSED_BY]->(ph:Entity)
            OPTIONAL MATCH (p)-[:PRESCRIBED_AT]->(s:Entity)
            WITH x, p, ph, s WHERE ${'$'}place IS NULL OR ph.name = ${'$'}place OR s.name = ${'$'}place
            RETURN x.name AS name, x.strength AS strength, x.form AS form, p.directions AS directions, p.quantity AS quantity,
                   toString(p.dispensed) AS dispensed, toString(p.repeat_due) AS repeat, ph.name AS pharmacy, s.name AS surgery
        """.trimIndent(), mapOf("name" to name, "place" to place))
    }.map { r ->
        fun d(k: String) = (r[k] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        Rx(r["name"] as String, r["strength"] as? String, r["form"] as? String, r["directions"] as? String, (r["quantity"] as? Number)?.toLong(),
            d("dispensed"), d("repeat"), r["pharmacy"] as? String, r["surgery"] as? String)
    }.sortedByDescending { it.dispensed ?: LocalDate.MIN }

    // One medicine, at its latest prescription; the part asked about first (the pharmacy, or where it was prescribed).
    private suspend fun medicine(name: String, q: String): Answer? {
        val rx = prescriptions(name).firstOrNull() ?: return null
        val what = listOfNotNull(rx.name, rx.strength, rx.form).joinToString(" ")
        val details = buildString {
            append("$what: ")
            append(rx.directions?.let { "“$it”." } ?: "no directions printed.")
            rx.quantity?.let { append(" $it ") ; append(if (rx.dispensed != null) "dispensed on ${date(rx.dispensed)}" else "on the prescription") }
                ?: rx.dispensed?.let { append(" Dispensed on ${date(it)}") }
            rx.pharmacy?.let { append(" by $it") }
            append(".")
            rx.surgery?.let { append(" Prescribed at $it.") }
            rx.repeat?.let { append(" The repeat is due ${date(it)}.") }
        }.replace(" .", ".")
        val text = when {
            PHARMACY.containsMatchIn(q) && rx.pharmacy == null -> "I don't have the pharmacy that dispensed your ${rx.name}" +
                (rx.surgery?.let { ": it is on a prescription from $it" } ?: "") + ". $details"
            PHARMACY.containsMatchIn(q) -> "${rx.pharmacy} dispensed your ${rx.name}. $details"
            PRESCRIBED.containsMatchIn(q) && rx.surgery == null -> "I don't have where your ${rx.name} was prescribed" +
                (rx.pharmacy?.let { "; it was dispensed by $it" } ?: "") + ". $details"
            PRESCRIBED.containsMatchIn(q) -> "Your ${rx.name} was prescribed at ${rx.surgery}. $details"
            else -> details
        }
        return Answer(text, Fn.MEDICINE)
    }

    private suspend fun allMedicines(): Answer? {
        val latest = prescriptions().groupBy { it.name }.map { it.value.first() }
        if (latest.isEmpty()) return null
        val list = latest.joinToString("; ") { rx ->
            listOfNotNull(rx.name, rx.strength).joinToString(" ") + (rx.directions?.let { ", “$it”" } ?: "") + ((rx.pharmacy ?: rx.surgery)?.let { ", from $it" } ?: "")
        }
        return Answer("You have ${latest.size} medicine${if (latest.size == 1) "" else "s"} on your prescriptions: $list.", Fn.MEDICINES)
    }

    private suspend fun fromPlace(place: String): Answer? {
        val meds = prescriptions(place = place).groupBy { it.name }.map { it.value.first() }
        if (meds.isNotEmpty()) {
            val dates = meds.mapNotNull { it.dispensed }.distinct().sorted()
            return Answer("From $place: ${and(meds.map { listOfNotNull(it.name, it.strength).joinToString(" ") })}" +
                (if (dates.isNotEmpty()) ", on the prescription of ${and(dates.map { date(it) })}." else "."), Fn.FROM_PLACE)
        }
        val reports = rows().filter { it.lab == place }.map { it.taken }.distinct()
        if (reports.isNotEmpty()) return Answer("$place did your blood tests of ${and(reports.map { date(it) })}.", Fn.FROM_PLACE)
        return Answer("I don't have any medicines or reports from $place.", Fn.FROM_PLACE)
    }

    companion object {
        const val TAG = "NodelHealthAsk"
        private const val QUESTION = "Which of these answers the question?"
        private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
        // Words of a question about the user's own records, not about a meal or the world.
        internal val RECORDS = Regex("\\b(?:blood ?tests?|lab(?:oratory)?s?|reports?|results?|out of range|abnormal|prescri\\w*|pharmacy|chemist|dispensed|" +
            "medicines?|medications?|tablets|capsules|pills|repeat|dose)\\b")
        private val TREND = Regex("\\b(?:changed?|changing|over time|trend|history|getting (?:better|worse)|gone (?:up|down)|going (?:up|down)|rising|falling|improv\\w*)\\b")
        private val OUT = Regex("\\b(?:out of range|outside|abnormal|high or low|flagged)\\b")
        private val PHARMACY = Regex("\\b(?:pharmacy|chemist|dispensed?)\\b")
        private val PRESCRIBED = Regex("\\b(?:prescribed|surgery|gp|doctor|clinic)\\b")

        /**
         * What [q] names, from the graph's own [tests], [medicines] and [places], and a time: "ferritin in June" gives
         * Ferritin and month 6; "TSH in 2025" gives TSH and 2025.
         */
        internal fun args(q: String, tests: List<String>, medicines: List<String>, places: List<String>): Args {
            fun said(n: String) = n.length >= 2 && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n.lowercase()) + "(?![\\p{L}\\p{N}])").containsMatchIn(q)
            // The longest name said wins: "LDL Cholesterol" before "cholesterol".
            val test = tests.mapNotNull { t -> LabRules.names(t).filter(::said).maxOfOrNull { it.length }?.let { t to it } }.maxByOrNull { it.second }?.first
            val medicine = medicines.firstOrNull { m -> said(m) || said(m.substringBefore(' ')) }
            val place = places.firstOrNull { p -> said(p) || p.split(' ').take(2).joinToString(" ").let { it.length >= 6 && said(it) } }
            // "May" is a month only as one ("in May", "may 2026"), not in "May I ask…".
            val month = MONTHS.indexOfFirst { m ->
                if (m == "may") Regex("\\b(?:in|of|during|since|from) may\\b|\\bmay \\d").containsMatchIn(q)
                else Regex("\\b${m}\\b|\\b${m.take(3)}\\b").containsMatchIn(q)
            }.takeIf { it >= 0 }?.plus(1)
            val year = Regex("\\b(20\\d\\d)\\b").find(q)?.groupValues?.get(1)?.toInt()
            return Args(test, medicine, place, month, year)
        }

        // "Thyroid Stimulating Hormone (TSH)" → "TSH"; "Vitamin D, 25-Hydroxy" → "Vitamin D".
        internal fun short(test: String): String = Regex("\\(([^)]{2,12})\\)").find(test)?.groupValues?.get(1)
            ?: test.replace(Regex("(?i),?\\s*25-?hydroxy"), "").trim()

        private fun num(v: Double): String = if (v == Math.floor(v) && v < 1e6) v.toLong().toString() else "%.2f".format(Locale.UK, v).trimEnd('0').trimEnd('.')
        private fun date(d: LocalDate): String = d.format(DAY)
        private fun and(items: List<String>): String = when (items.size) {
            0 -> ""; 1 -> items[0]; else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
        }
        private fun range(r: Row): String = when {
            r.low != null && r.high != null -> "${num(r.low)}–${num(r.high)}"
            r.high != null -> "below ${num(r.high)}"
            r.low != null -> "above ${num(r.low)}"
            else -> "not printed"
        }
        private fun flag(r: Row): String? = when { r.high != null && r.value > r.high -> "high"; r.low != null && r.value < r.low -> "low"; else -> null }
        private fun status(r: Row): String = when (flag(r)) {
            "high" -> "above the lab's range (${range(r)})"; "low" -> "below the lab's range (${range(r)})"
            else -> if (r.low == null && r.high == null) "with no range printed" else "inside the lab's range (${range(r)})"
        }
    }
}
