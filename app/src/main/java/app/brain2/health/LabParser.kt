package app.brain2.health

/**
 * Reads blood-test results out of a lab report's text: the test, the value, the unit and the reference range, each
 * copied from the page. Whether a result is high, low or in range is worked out here, in code, from the report's own
 * printed range; no model decides it. Rows that don't look like a result (dates, addresses, headings) are skipped.
 * Pure, so it is unit-tested.
 */
object LabParser {
    /** One recognised line and where it sits on the page (pixels). */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int, val text: String)

    enum class Status { HIGH, LOW, IN_RANGE, UNKNOWN }

    /**
     * One result as printed.
     *
     * [value] is the number as written ("6.8", "<0.5"); [range] as written ("0.40 - 4.00", "< 5.0"). [low] and [high]
     * are the range's limits when it has them.
     */
    data class Result(val name: String, val value: String, val number: Double, val unit: String?, val range: String?,
                      val low: Double?, val high: Double?, val status: Status) {
        /** For matching the same test across reports: "Thyroid Stimulating Hormone (TSH)" and "TSH" → "tsh". */
        val key: String get() = keyOf(name)
    }

    /**
     * The lines regrouped into visual rows: lines whose vertical middles fall within half a line height of each other
     * share a row; each row reads left to right, cells joined with " | ".
     */
    fun rows(lines: List<Box>): String {
        if (lines.isEmpty()) return ""
        val sorted = lines.sortedBy { (it.top + it.bottom) / 2 }
        val out = mutableListOf<MutableList<Box>>()
        for (b in sorted) {
            val mid = (b.top + b.bottom) / 2
            val row = out.lastOrNull()
            val rowMid = row?.let { r -> r.sumOf { (it.top + it.bottom) / 2 } / r.size }
            val h = (b.bottom - b.top).coerceAtLeast(1)
            if (row != null && rowMid != null && kotlin.math.abs(mid - rowMid) <= h / 2) row += b else out += mutableListOf(b)
        }
        return out.joinToString("\n") { r -> r.sortedBy { it.left }.joinToString(" | ") { it.text.trim() } }
    }

    private const val NUM = "\\d+(?:[.,]\\d+)?"
    private val UNIT = Regex("(?i)^(?:[µu]?mol/L|mmol/L|nmol/L|pmol/L|[µu]mol/L|mg/dL|mg/L|g/dL|g/L|ng/mL|ng/L|pg/mL|[µu]g/L|[µu]g/dL|" +
        "m?IU/L|[µu]IU/mL|mIU/mL|mmol/mol|U/L|IU/mL|kU/L|%|fL|pg|mm/hr?|mL/min(?:/1\\.73\\s?m2|/1\\.73m²)?|x\\s?10\\^?9/L|x\\s?10\\^?12/L|[x×]\\s?10[⁹9]/L|[x×]\\s?10(?:¹²|12)/L|10\\^9/L|10\\^12/L|ratio|seconds|s)$")
    private val RANGE = Regex("^\\(?\\s*(?:($NUM)\\s*(?:-|–|—|to)\\s*($NUM)|(<=?|≤|>=?|≥)\\s*($NUM))\\s*\\)?$")
    private val VALUE = Regex("^([<>]?)\\s*($NUM)\\s*(?:\\b(H|L|HH|LL|High|Low)\\b|\\*)?$", RegexOption.IGNORE_CASE)
    private val NOT_A_TEST = Regex("(?i)\\b(page|date|dob|born|tel|phone|fax|nhs|hospital number|patient|address|collected|received|reported|" +
        "requested|sample|specimen|ward|clinic|consultant|doctor|dr\\.?|lab no|reference|ref\\.?|range|units?|result|test|flag|comments?)\\b")

    /** The results in a report's [rowsText] (from [rows]); a row without a unit or a range is not taken as a result. */
    fun parse(rowsText: String): List<Result> = rowsText.lines().mapNotNull { row(it) }.distinctBy { it.key }

    private fun row(line: String): Result? {
        val cells = line.split(" | ").map { it.trim() }.filter { it.isNotEmpty() }.flatMap { split(it) }
        if (cells.size < 2) return null
        val name = cells.first().trim().trimEnd(':')
        if (name.length !in 2..60 || !name.first().isLetter() || name.count { it.isDigit() } > 4 || NOT_A_TEST.containsMatchIn(name) && !LONG_NAMES.containsKey(keyOf(name))) return null
        var value: String? = null; var number: Double? = null; var flag: String? = null
        var unit: String? = null; var range: String? = null; var low: Double? = null; var high: Double? = null
        for (c in cells.drop(1)) {
            when {
                value == null -> VALUE.find(c)?.let { m ->
                    value = (m.groupValues[1] + m.groupValues[2]).trim(); number = num(m.groupValues[2]); flag = m.groupValues[3].ifBlank { null }
                } ?: return null
                // A flag column can sit between the value and the unit ("6.8 | H | mIU/L"): a flag is never a unit.
                FLAG.matches(c) -> flag = c
                // A known unit always wins, even over a garbled cell taken before it ("Ir" read for a flag, then "g/L").
                range == null && UNIT.matches(fixUnit(c)) && (unit == null || !UNIT.matches(unit!!)) -> unit = fixUnit(c)
                // A unit-like cell (it has "/" or "%") that OCR garbled past fixing: kept as read rather than dropped.
                unit == null && range == null && LOOSE_UNIT.matches(c) && (c.contains('/') || c.contains('%')) -> unit = c
                range == null && RANGE.matches(c) -> {
                    val m = RANGE.find(c)!!
                    range = if (m.groupValues[1].isNotEmpty()) "${m.groupValues[1]} – ${m.groupValues[2]}"
                        else "${m.groupValues[3].replace("<=", "≤").replace(">=", "≥")} ${m.groupValues[4]}"
                    if (m.groupValues[1].isNotEmpty()) { low = num(m.groupValues[1]); high = num(m.groupValues[2]) }
                    else { val v = num(m.groupValues[4]); if (m.groupValues[3].startsWith("<") || m.groupValues[3] == "≤") high = v else low = v }
                }
                else -> {}
            }
        }
        val v = number ?: return null
        if (unit == null && range == null) return null
        return Result(name, value!!, v, unit, range, low, high, status(v, low, high))
    }

    /** "6.8 mIU/L" in one cell, "0.40-4.00" in another: split a cell that holds a value and its unit. */
    private fun split(cell: String): List<String> {
        val m = Regex("^([<>]?\\s*$NUM)\\s+(\\S+(?:\\s?/\\s?\\S+)?)$").find(cell)
        return if (m != null && UNIT.matches(m.groupValues[2])) listOf(m.groupValues[1], m.groupValues[2]) else listOf(cell)
    }

    private fun num(s: String) = s.replace(',', '.').toDouble()

    private val FLAG = Regex("(?i)^(H|L|HH|LL|High|Low|\\*|A|N)$")
    private val LOOSE_UNIT = Regex("^[A-Za-zµ%][A-Za-z0-9µ/^.²³⁹×x ]{0,13}$")

    /** Units as OCR often misreads them ("mlUL", "mmo/L", "umoI/L"), put back to what's printed. */
    fun fixUnit(c: String): String {
        val t = c.trim().replace(" ", "")
        return when {
            Regex("^m[lIi1][UuV]/?[Ll]$").matches(t) -> "mIU/L"
            Regex("^[uµ][lIi1][UuV]/?m[Ll]$").matches(t) -> "uIU/mL"
            Regex("^mmo[lIi1]?/[Ll]$").matches(t) -> "mmol/L"
            Regex("^[uµ]mo[lIi1]?/[Ll]$").matches(t) -> "umol/L"
            Regex("^nmo[lIi1]?/[Ll]$").matches(t) -> "nmol/L"
            Regex("^pmo[lIi1]?/[Ll]$").matches(t) -> "pmol/L"
            Regex("^mmo[lIi1]?/mo[lIi1]$").matches(t) -> "mmol/mol"
            // Cell counts as doctors write them: "x10^9/L" → "×10⁹/L".
            Regex("^[x×]10\\^?9/[Ll]$").matches(t) -> "×10⁹/L"
            Regex("^[x×]10\\^?12/[Ll]$").matches(t) -> "×10¹²/L"
            else -> c.trim()
        }
    }

    /** High above the range's top, low below its bottom, otherwise in range; without a printed range, unknown. */
    fun status(v: Double, low: Double?, high: Double?): Status = when {
        low == null && high == null -> Status.UNKNOWN
        high != null && v > high -> Status.HIGH
        low != null && v < low -> Status.LOW
        else -> Status.IN_RANGE
    }

    /** Common long names and their short forms, so a test matches itself across labs. */
    private val LONG_NAMES = mapOf(
        "thyroidstimulatinghormone" to "tsh", "tsh" to "tsh", "freet4" to "freet4", "freethyroxine" to "freet4", "ft4" to "freet4",
        "vitamind25hydroxy" to "vitamind", "25hydroxyvitamind" to "vitamind", "25ohvitamind" to "vitamind", "vitamind" to "vitamind", "totalvitamind" to "vitamind",
        "ldlcholesterol" to "ldl", "ldl" to "ldl", "hdlcholesterol" to "hdl", "hdl" to "hdl", "totalcholesterol" to "cholesterol", "cholesterol" to "cholesterol",
        "triglycerides" to "triglycerides", "haemoglobin" to "haemoglobin", "hemoglobin" to "haemoglobin", "hb" to "haemoglobin",
        "hba1c" to "hba1c", "glycatedhaemoglobin" to "hba1c", "ferritin" to "ferritin", "vitaminb12" to "b12", "b12" to "b12", "folate" to "folate",
        "egfr" to "egfr", "creatinine" to "creatinine", "sodium" to "sodium", "potassium" to "potassium", "crp" to "crp", "creactiveprotein" to "crp",
        "whitebloodcells" to "wbc", "wbc" to "wbc", "whitecellcount" to "wbc", "platelets" to "platelets", "plateletcount" to "platelets",
        "alt" to "alt", "alanineaminotransferase" to "alt", "glucose" to "glucose", "fastingglucose" to "glucose", "iron" to "iron",
    )

    fun keyOf(name: String): String {
        val inParens = Regex("\\(([^)]{2,12})\\)").find(name)?.groupValues?.get(1)
        val flat = name.replace(Regex("\\([^)]*\\)"), "").lowercase().filter { it.isLetterOrDigit() }
        return LONG_NAMES[flat] ?: inParens?.lowercase()?.filter { it.isLetterOrDigit() }?.let { LONG_NAMES[it] ?: it } ?: flat
    }
}
