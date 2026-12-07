package app.nodel.personal

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The personal details in a note's or document's words, found by rule: ID and reference numbers ("My NHS number is
 * 999 123 4567", "Policy number: HM-55821-C"), passwords and codes ("password tidal-orchid-58", "changed the lock
 * combination to four seven one nine"), phone numbers and email addresses with whose they are ("Rosa's number is …",
 * "Mum, on 07700 900456"), addresses, expiry and renewal dates ("runs until 9 January 2036"), a blood group and
 * allergies.
 *
 * Each value is an exact piece of the text, so it is never retyped; what it is comes from the words written before it.
 * Pure, so it is unit-tested. Limits: a detail is found only with its label nearby ("the door code is 2580" is, a bare
 * "2580" isn't); phone numbers are read in UK shapes; a number spoken as words stays words.
 */
object PersonalText {
    /** What a detail is: Personal's node types. */
    enum class Kind { NUMBER, SECRET, CONTACT, ADDRESS, EXPIRY, MEDICAL }

    /**
     * One detail.
     *
     * @property label What it is, as written: "NHS number", "Policy number", "lock combination", "passport".
     * @property value Its exact words: "999 123 4567", "four seven one nine", "9 January 2036".
     * @property whose [ME] for the user, [ISSUER] for the document's sender, otherwise the name written ("Rosa", "Mum").
     * @property sentence The sentence or line it is in.
     * @property medium "phone" or "email", for a contact detail.
     * @property until The date read, for an expiry.
     * @property trigger The words before an expiry date, e.g. "runs until".
     */
    data class Detail(val kind: Kind, val label: String, val value: String, val whose: String, val sentence: String,
                      val medium: String? = null, val until: LocalDate? = null, val trigger: String? = null)

    const val ME = "me"
    /** The organization a document comes from: its phone number on a letter is theirs, not the user's. */
    const val ISSUER = "@issuer"

    private val MONTHS = (1..12).map { java.time.Month.of(it).getDisplayName(TextStyle.FULL, Locale.UK) }
    private val DATE = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)? (${MONTHS.joinToString("|")}) (\\d{4})\\b|\\b(\\d{1,2})/(\\d{1,2})/(\\d{4})\\b")
    private val PHONE = Regex("(?<![\\d+])(?:\\+44\\s?|0)\\d{2,4}(?:[ -]?\\d{3,4}){1,2}(?!\\d)")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    // An ID's pieces: short capitals ("HM", "WTU") or a run with a digit ("55821", "9K"); one piece must have a digit.
    private const val PIECE = "(?:[A-Za-z]*\\d[A-Za-z0-9]*|[A-Z]{1,4})"
    private val ID = Regex("^$PIECE(?:[ \\-/]$PIECE){0,4}")
    private val SPOKEN = Regex("^(?:(?:zero|oh|one|two|three|four|five|six|seven|eight|nine)(?:[ -]+|$)){3,}", RegexOption.IGNORE_CASE)
    private val TOKEN = Regex("^[A-Za-z0-9][A-Za-z0-9._@#$%&*+-]*")
    private val LINE = Regex("^\\s*([A-Za-z][A-Za-z' /&.-]{1,40}?)\\s*:\\s*(.+?)\\s*$")
    private val ID_LABEL = Regex("(?i)\\b(?:number|no\\.?|nr|ref|reference|id|serial|frame|model|booking|registration|licen[cs]e|policy|membership|account|customer|patient|donor|passport|nhs)\\b")
    private val SECRET_LABEL = Regex("(?i)\\b(?:password|passcode|pin|code|combination|wi-?fi|network|ssid)\\b")
    private val EXPIRY_LABEL = Regex("(?i)\\b(?:renewal|renews|expir\\w*|valid until|valid to|end date|until)\\b")
    private val ADDRESS_LABEL = Regex("(?i)\\baddress\\b")
    // "my NHS number is", "Rosa's number is", "The Wi-Fi is", "my address will be".
    private val IS = Regex("\\b(?:([Mm]y|[Oo]ur|[Tt]he|[Yy]our)|([A-Z][a-z]+)'s)\\s+((?:[\\w-]+\\s+){0,3}?" +
        "(?i:number|no\\.?|code|password|pin|passcode|combination|reference|email(?:\\s+address)?|address|wi-?fi(?:\\s+network)?|network(?:\\s+name)?|mobile|phone))" +
        "\\s+(?i:is|was|will be|are)\\s+")
    private val SECRET_WORD = Regex("(?i)\\b(password|passcode|pin|code|combination)\\b\\s*(?:(?:is|to|now|:)\\s*)?")
    private val EXPIRY = Regex("(?i)\\b(runs? until|valid until|valid to|expires?(?: on)?|expiry(?: date)?(?: is|:)?|renews?(?: on)?|renewal(?: date)?(?: is|:)|until)\\s+(?=\\d)")
    private val THING = Regex("(?i)\\b(passport|driving licen[cs]e|licen[cs]e|railcard|insurance|policy|membership|subscription|warranty|guarantee|mot|visa|id card|tenancy|lease|contract)\\b")
    private val BLOOD = Regex("(?i:\\b(?:i'?m|i am|blood (?:group|type)(?: is|:)?|group)\\s+)((?:AB|A|B|O)\\s?(?i:positive|negative|pos|neg|\\+|-))(?![\\w])")
    private val ALLERGY = Regex("(?i)\\ballergic to ([a-z][a-z' -]{1,40}?)(?=\\s*(?:[.,;]|\\bwhile\\b|\\band\\b|\\bbut\\b|$))")
    // Sentence ends, but not after "no.", "Dr." or "Mrs." ("My membership no. is AB-1234").
    private val SENTENCE = Regex("(?<=[.!?])(?<!\\b(?:[Nn]o|Dr|Mr|Mrs|Ms|St|Nr)\\.)\\s+|\\n+")
    private val DETERMINERS = setOf("my", "our", "your", "the", "a", "an", "his", "her", "their")
    private val NAME_BEFORE = Regex("(?:\\b(Mum|Dad|[A-Z][a-z]+))[,:]?\\s+(?:on\\s+|is\\s+)?$")

    /**
     * Every detail in [text], once each.
     *
     * @param document True for a document's text: it is read line by line, and phone numbers and emails on it are
     *   the sender's ([ISSUER]) unless the line says whose.
     * @return The details, in the order written. Empty if it holds none.
     */
    fun details(text: String, document: Boolean = false): List<Detail> {
        val pieces = (if (document) text.split('\n') else text.split(SENTENCE)).map { it.trim() }.filter { it.isNotEmpty() }
        val out = mutableListOf<Detail>()
        pieces.forEachIndexed { i, s ->
            val taken = mutableListOf<String>()
            fun add(d: Detail) { if (d.value.isNotBlank() && out.none { it.kind == d.kind && it.value == d.value && it.whose == d.whose }) { out += d; taken += d.value } }
            line(s, document)?.let(::add)
            possessed(s).forEach(::add)
            secrets(s).filter { it.value !in taken }.forEach(::add)
            contacts(s, document, taken).forEach(::add)
            expiry(s, pieces.getOrNull(i - 1)).filter { it.value !in taken }.forEach(::add)
            medical(s).forEach(::add)
        }
        return out
    }

    // "Policy number: HM-55821-C", "Claims and questions: 01632 960 552", "Next renewal: 3 June 2027".
    private fun line(s: String, document: Boolean): Detail? {
        val m = LINE.find(s) ?: return null
        val label = clean(m.groupValues[1])
        val rest = m.groupValues[2].trimEnd('.', ' ')
        EMAIL.find(rest)?.let { return Detail(Kind.CONTACT, label.ifEmpty { "email" }, it.value, owner(rest.substring(0, it.range.first), document), s, medium = "email") }
        phone(rest)?.let { p -> return Detail(Kind.CONTACT, label, p.value, owner(rest.substring(0, p.range.first), document), s, medium = "phone") }
        if (EXPIRY_LABEL.containsMatchIn(label)) DATE.find(rest)?.takeIf { it.range.first == 0 }?.let { d ->
            return Detail(Kind.EXPIRY, label, d.value, ME, s, until = date(d), trigger = label)
        }
        if (ADDRESS_LABEL.containsMatchIn(label)) return Detail(Kind.ADDRESS, label, rest, ME, s)
        if (SECRET_LABEL.containsMatchIn(label)) TOKEN.find(rest)?.let { return Detail(Kind.SECRET, label, it.value.trimEnd('.', ','), ME, s) }
        if (ID_LABEL.containsMatchIn(label)) id(rest)?.let { return Detail(Kind.NUMBER, label, it, ME, s) }
        return null
    }

    // "My NHS number is 999 123 4567", "Rosa's number is 07700 900123", "my address will be Flat 2, 14 Marlow Terrace".
    private fun possessed(s: String): List<Detail> = IS.findAll(s).mapNotNull { m ->
        val whose = m.groups[2]?.value ?: ME
        val label = clean(m.groupValues[3]).let { if (Regex("(?i)^wi-?fi$").matches(it)) "$it network" else it }
        val rest = s.substring(m.range.last + 1)
        val lower = label.lowercase()
        when {
            "address" in lower && "email" !in lower -> Detail(Kind.ADDRESS, label, rest.substringBefore(" — ").trimEnd('.', ' '), whose, s)
            else -> EMAIL.find(rest)?.takeIf { it.range.first == 0 }?.let { Detail(Kind.CONTACT, label, it.value, whose, s, medium = "email") }
                ?: phone(rest)?.takeIf { it.range.first == 0 }?.let { Detail(Kind.CONTACT, if (lower == "number") "phone number" else label, it.value, whose, s, medium = "phone") }
                ?: if (SECRET_LABEL.containsMatchIn(label)) (SPOKEN.find(rest) ?: TOKEN.find(rest))?.let { Detail(Kind.SECRET, label, it.value.trim().trimEnd('.', ','), whose, s) }
                else id(rest)?.let { Detail(Kind.NUMBER, label, it, whose, s) }
        }
    }.toList()

    // "password tidal-orchid-58", "changed the lock combination to four seven one nine".
    private fun secrets(s: String): List<Detail> = SECRET_WORD.findAll(s).mapNotNull { m ->
        val rest = s.substring(m.range.last + 1)
        val value = (SPOKEN.find(rest) ?: TOKEN.find(rest)?.takeIf { t -> t.value.any(Char::isDigit) && t.value.length >= 3 })?.value?.trim()?.trimEnd('.', ',')
            ?: return@mapNotNull null
        // The words just before it say what it is for ("the lock combination"); a Wi-Fi sentence makes a password the Wi-Fi's.
        val before = s.substring(0, m.range.first).trim().split(Regex("\\s+")).takeLast(2)
        val noun = before.dropWhile { it.lowercase() !in DETERMINERS }.drop(1).ifEmpty { before.takeLast(1).filter { it.lowercase() !in DETERMINERS && it.firstOrNull()?.isLowerCase() == true && it.length > 2 && !it.endsWith("ed") } }
        val word = m.groupValues[1].lowercase()
        val label = (noun + word).joinToString(" ").let { if (word == "password" && Regex("(?i)wi-?fi").containsMatchIn(s) && "wi" !in it.lowercase()) "Wi-Fi $it" else it }
        Detail(Kind.SECRET, label, value, ME, s)
    }.toList()

    // Phone numbers and emails not yet read: whose from the words just before ("Mum, on", "Gave her my email,").
    private fun contacts(s: String, document: Boolean, taken: List<String>): List<Detail> =
        (EMAIL.findAll(s).map { it to "email" } + PHONE.findAll(s).filter { digits(it.value) >= 10 }.map { it to "phone" })
            .filter { (m, _) -> m.value !in taken }
            .map { (m, medium) ->
                val before = s.substring(0, m.range.first)
                val whose = Regex("\\b([A-Z][a-z]+)'s (?:\\w+ )?(?:number|mobile|phone|email)\\b").findAll(before).lastOrNull()?.groupValues?.get(1)
                    ?: if (Regex("(?i)\\bmy (?:\\w+ )?(?:number|mobile|phone|email)\\W*$").containsMatchIn(before)) ME else owner(before, document)
                val label = if (medium == "email") "email" else "phone number"
                Detail(Kind.CONTACT, label, m.value, whose, s, medium = medium)
            }.toList()

    // "the new one runs until 9 January 2036", with what runs out from the sentence or the one before.
    private fun expiry(s: String, previous: String?): List<Detail> = EXPIRY.findAll(s).mapNotNull { m ->
        val d = DATE.find(s, m.range.last + 1)?.takeIf { it.range.first == m.range.last + 1 } ?: return@mapNotNull null
        val thing = THING.find(s)?.value ?: previous?.let { THING.find(it)?.value } ?: m.groupValues[1]
        Detail(Kind.EXPIRY, thing.lowercase(), d.value, ME, s, until = date(d), trigger = m.groupValues[1].lowercase())
    }.toList()

    // "Turns out I'm O negative", "Told HR I'm allergic to penicillin".
    private fun medical(s: String): List<Detail> =
        BLOOD.findAll(s).map { Detail(Kind.MEDICAL, "blood group", it.groupValues[1], ME, s) }.toList() +
            ALLERGY.findAll(s).map { Detail(Kind.MEDICAL, "allergy", it.groupValues[1].trim(), ME, s) }.toList()

    // Whose a number or email is, from the words just before it: a name ("Mum, on"), or the document's sender.
    private fun owner(before: String, document: Boolean): String =
        NAME_BEFORE.find(before)?.groupValues?.get(1)?.takeIf { it !in setOf("Call", "Phone", "Text", "Tel", "Email", "Ring", "Updated", "On") }
            ?: if (document) ISSUER else ME

    private fun phone(text: String): MatchResult? = PHONE.find(text)?.takeIf { digits(it.value) >= 10 }
    private fun digits(s: String) = s.count(Char::isDigit)
    private fun id(text: String): String? = ID.find(text.trim())?.value?.trim()?.takeIf { v -> v.any(Char::isDigit) }

    // "Updated my emergency contact at work" → "emergency contact at work": the words after the last "my", "the"….
    private fun clean(label: String): String {
        val words = label.trim().split(Regex("\\s+"))
        val last = words.indexOfLast { it.lowercase() in DETERMINERS }
        return (if (last >= 0) words.drop(last + 1) else words).joinToString(" ").trim()
    }

    private fun date(m: MatchResult): LocalDate? = runCatching {
        if (m.groupValues[1].isNotEmpty()) LocalDate.of(m.groupValues[3].toInt(), MONTHS.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt())
        else LocalDate.of(m.groupValues[6].toInt(), m.groupValues[5].toInt(), m.groupValues[4].toInt())
    }.getOrNull()
}
