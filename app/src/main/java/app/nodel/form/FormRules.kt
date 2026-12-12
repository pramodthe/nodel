package app.nodel.form

import java.util.Locale

/**
 * One text field Nodel found on the screen ([FormReader]).
 *
 * @property id Its place in this reading, e.g. "f3".
 * @property label What the screen calls it: its label, hint, id or the text just before it, e.g. "Email address".
 * @property inputType Android's input type for it (`android.text.InputType` flags); 0 when unknown.
 * @property password True when the field hides what is typed.
 * @property filled True when it already holds text: it is left as it is.
 */
data class FormField(val id: String, val label: String, val inputType: Int = 0, val password: Boolean = false, val filled: Boolean = false)

/**
 * The user's own details Nodel can fill a form with, from Personal's records and You → Your name ([FormProfiles]).
 *
 * @property ids Identifiers by their label as written, e.g. "NHS number" to "485 777 3456".
 */
data class FormProfile(
    val name: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val address: String? = null,
    val ids: Map<String, String> = emptyMap(),
)

/** What a field asks for. [sensitive] ones are shown masked and filled only when the user ticks them. */
enum class Slot(val title: String, val sensitive: Boolean = false) {
    FULL_NAME("Name"), FIRST_NAME("First name"), LAST_NAME("Last name"), EMAIL("Email"), PHONE("Phone"),
    ADDRESS("Address"), ADDRESS_LINE("Address line 1"), TOWN("Town or city"), POSTCODE("Postcode"),
    NHS("NHS number", true), PASSPORT("Passport number", true), DRIVING("Driving licence number", true),
    NI("National Insurance number", true),
}

/** Why a field is left empty, as the preview says it. */
enum class Why(val said: String) {
    NEVER("Nodel never fills it"), FILLED("already filled"), UNKNOWN("not something Nodel knows"), MISSING("not in your notes"),
}

/** What Nodel would do with one field. */
sealed interface FieldPlan {
    val field: FormField
    data class Fill(override val field: FormField, val slot: Slot, val value: String) : FieldPlan
    data class Leave(override val field: FormField, val why: Why) : FieldPlan
}

/**
 * Which of the user's details goes in which field of a form on the screen, by rules on the field's label and input
 * type, no model: a field the rules can't place is left empty, never guessed, since a wrong value in a form is worse
 * than a gap. Passwords, PINs, card and bank details, codes and anything already filled are never touched.
 */
object FormRules {
    // Never filled, whatever Nodel knows: passwords, payment and bank details, one-time codes. Checked first.
    private val NEVER = Regex("passw|passcode|\\bpin\\b|\\bcvv|\\bcvc|security code|card|iban|sort code|account (no|num)|routing|" +
        "\\bbank|one time|\\botp\\b|verification|captcha|\\bssn\\b|social security|secret")
    private val NOT_A_NAME = Regex("user ?name|login|company|business|organi[sz]ation|employer|nick ?name|middle name|file|account name|school")
    private val LINE_TWO = Regex("line ?2|address ?2|flat|apartment|suite|unit")

    private const val CLASS_MASK = 0x0F
    private const val CLASS_TEXT = 1
    private const val CLASS_PHONE = 3
    private const val VARIATION_MASK = 0xFF0
    private val EMAIL_VARIATIONS = setOf(0x20, 0xD0)                 // TYPE_TEXT_VARIATION_EMAIL_ADDRESS, WEB_EMAIL_ADDRESS
    private val PASSWORD_VARIATIONS = setOf(0x80, 0x90, 0xE0)        // TEXT_PASSWORD, VISIBLE_PASSWORD, WEB_PASSWORD

    /**
     * Plans every field.
     *
     * @param fields The form's fields in screen order.
     * @param profile What Nodel knows about the user.
     * @return One plan per field, in the same order.
     */
    fun plan(fields: List<FormField>, profile: FormProfile): List<FieldPlan> = fields.map { f ->
        when {
            never(f) -> FieldPlan.Leave(f, Why.NEVER)
            f.filled -> FieldPlan.Leave(f, Why.FILLED)
            else -> when (val slot = slotOf(f)) {
                null -> FieldPlan.Leave(f, Why.UNKNOWN)
                else -> valueOf(slot, profile)?.let { FieldPlan.Fill(f, slot, it) } ?: FieldPlan.Leave(f, Why.MISSING)
            }
        }
    }

    /** True for a field Nodel never fills: a password or a payment, bank or code field. */
    fun never(f: FormField): Boolean {
        if (f.password) return true
        val variation = f.inputType and VARIATION_MASK
        if (f.inputType and CLASS_MASK == CLASS_TEXT && variation in PASSWORD_VARIATIONS) return true
        return NEVER.containsMatchIn(words(f.label))
    }

    /**
     * Returns what a field asks for.
     *
     * @return E.g. [Slot.POSTCODE] for "Post code"; null when the rules can't tell ("Favourite colour", "Address line 2").
     */
    fun slotOf(f: FormField): Slot? {
        val w = words(f.label)
        val cls = f.inputType and CLASS_MASK
        return when {
            Regex("\\be ?mail\\b").containsMatchIn(w) || (cls == CLASS_TEXT && (f.inputType and VARIATION_MASK) in EMAIL_VARIATIONS) -> Slot.EMAIL
            Regex("\\bnhs\\b").containsMatchIn(w) -> Slot.NHS
            Regex("\\bpassport\\b").containsMatchIn(w) -> Slot.PASSPORT
            Regex("driv(ing|ers?) licen[cs]e").containsMatchIn(w) -> Slot.DRIVING
            Regex("national insurance|\\bni (no|number)\\b").containsMatchIn(w) -> Slot.NI
            Regex("\\b(phone|mobile|tel|telephone|cell)\\b").containsMatchIn(w) || cls == CLASS_PHONE -> Slot.PHONE
            Regex("\\b(post ?code|postal code|zip( code)?)\\b").containsMatchIn(w) -> Slot.POSTCODE
            Regex("\\b(town|city|locality)\\b").containsMatchIn(w) -> Slot.TOWN
            LINE_TWO.containsMatchIn(w) -> null
            Regex("address line ?1|\\baddress 1\\b|\\bstreet\\b|house (number|name)|\\bline 1\\b").containsMatchIn(w) -> Slot.ADDRESS_LINE
            Regex("\\baddress\\b").containsMatchIn(w) -> Slot.ADDRESS
            NOT_A_NAME.containsMatchIn(w) -> null
            Regex("\\b(first|given|fore) ?name\\b").containsMatchIn(w) -> Slot.FIRST_NAME
            Regex("\\b(last|sur|family) ?name\\b").containsMatchIn(w) -> Slot.LAST_NAME
            Regex("\\bname\\b").containsMatchIn(w) -> Slot.FULL_NAME
            else -> null
        }
    }

    /**
     * Returns the user's value for [slot], or null when Nodel doesn't know it.
     *
     * @return E.g. "BN2 1AB" for [Slot.POSTCODE] from the address "Flat 2, 14 Marlow Terrace, Brighton BN2 1AB".
     */
    fun valueOf(slot: Slot, p: FormProfile): String? {
        val parts = p.name?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()
        val address = p.address?.let(::splitAddress)
        fun id(vararg words: String) = p.ids.entries.firstOrNull { (label, _) -> words.any { label.lowercase(Locale.UK).contains(it) } }?.value
        return when (slot) {
            Slot.FULL_NAME -> p.name
            Slot.FIRST_NAME -> parts.firstOrNull()
            Slot.LAST_NAME -> parts.takeIf { it.size >= 2 }?.last()
            Slot.EMAIL -> p.email
            Slot.PHONE -> p.phone
            Slot.ADDRESS -> p.address
            Slot.ADDRESS_LINE -> address?.line
            Slot.TOWN -> address?.town
            Slot.POSTCODE -> address?.postcode
            Slot.NHS -> id("nhs")
            Slot.PASSPORT -> id("passport")
            Slot.DRIVING -> id("driving", "licence", "license")
            Slot.NI -> id("national insurance", "ni number")
        }?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** An address in its parts: the street line, the town and the UK postcode, each null when not found. */
    data class Address(val line: String?, val town: String?, val postcode: String?)

    /**
     * Splits an address written on one line.
     *
     * @param address E.g. "Flat 2, 14 Marlow Terrace, Brighton BN2 1AB".
     * @return E.g. ("Flat 2, 14 Marlow Terrace", "Brighton", "BN2 1AB"); without commas the town is null.
     */
    fun splitAddress(address: String): Address {
        val m = Regex("\\b([A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{2})\\b").findAll(address.uppercase(Locale.UK)).lastOrNull()
        val postcode = m?.let { address.substring(it.range).uppercase(Locale.UK) }
        val rest = (if (m != null) address.removeRange(m.range) else address).trim().trimEnd(',', ' ')
        val parts = rest.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            parts.size >= 2 -> Address(parts.dropLast(1).joinToString(", "), parts.last(), postcode)
            parts.size == 1 -> Address(parts[0], null, postcode)
            else -> Address(null, null, postcode)
        }
    }

    /**
     * A sensitive value as the preview shows it.
     *
     * @return E.g. "•••• 3456" for "485 777 3456".
     */
    fun mask(value: String): String = "•••• " + value.filter { it.isLetterOrDigit() }.takeLast(4)

    // A label as words: lower case, ids split ("firstName", "first_name" → "first name"), punctuation as spaces.
    internal fun words(label: String): String = label.substringAfter(":id/")
        .replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .lowercase(Locale.UK).replace(Regex("[^a-z0-9]+"), " ").trim()
}
