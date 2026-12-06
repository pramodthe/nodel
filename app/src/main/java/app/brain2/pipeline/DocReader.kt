package app.brain2.pipeline

import app.brain2.core.data.NoteDoc.Type
import app.brain2.core.time.DateResolver
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * What a photo or document is, read on the phone (no model): weighted cue words in the recognised text decide the
 * type; dates and appointments are found by rules and resolved by DateResolver. the phone's model (from the text) fills
 * in what rules can't — merchant, total, a caption — and breaks ties when the cues are weak.
 */
object DocReader {
    data class Guess(val type: String, val score: Int, val confident: Boolean)

    private data class Cue(val regex: Regex, val weight: Int)
    private fun cues(strong: String, weak: String) = listOf(Cue(Regex("\\b(?:$strong)\\b"), 3), Cue(Regex("\\b(?:$weak)\\b"), 1))

    private val CUES: Map<String, List<Cue>> = linkedMapOf(
        Type.RECEIPT to cues("receipt|till receipt|card payment|contactless|change due|thank you for shopping",
            "total|subtotal|sub-total|vat|cash|visa|mastercard|qty|item|items|£\\s?\\d+\\.\\d{2}|\\d+\\.\\d{2}"),
        Type.PRESCRIPTION to cues("prescription|dispensed|dispensing|repeat medication",
            "tablets?|capsules?|\\d+ ?mg|dose|twice daily|once daily|three times a day|pharmacy|take one"),
        Type.MEDICAL to cues("clinic|hospital|nhs|gp surgery|medical centre|neurolog\\w*|outpatients?|consultant",
            "appointment|blood test|results?|diagnosis|patient|referral|scan|mri|ecg|review|dr\\.?|doctor|nurse|dob|hospital number"),
        Type.TICKET to cues("ticket|boarding pass|e-ticket|admit one",
            "seat|coach|platform|departure|departs|boarding|gate|booking reference|row|carriage|valid on"),
        Type.INVOICE to cues("invoice|amount due|payment due|bill to|statement of account",
            "due date|account number|balance|reference|direct debit|tariff|meter"),
        Type.WARRANTY to cues("warranty|guarantee|guaranteed",
            "serial number|model no|model number|proof of purchase|register your product"),
        Type.ID to cues("passport|driving licen[cs]e|identity card|residence permit",
            "date of birth|nationality|place of birth|expiry"),
        Type.LETTER to cues("dear|yours sincerely|yours faithfully|kind regards|best wishes", "re:|ref:"),
    )

    /** The most likely type, from cue words. [confident] when it scores well and clearly beats the runner-up. */
    fun guess(text: String): Guess {
        val t = text.lowercase()
        if (t.isBlank() || t.contains("photo with no readable text")) return Guess(Type.PHOTO, 0, true)
        val scores = CUES.mapValues { (_, cs) -> cs.sumOf { c -> c.regex.findAll(t).map { it.value }.distinct().count() * c.weight } }
        // A medical letter is a letter first, but "medical" is the more useful answer.
        val ranked = scores.entries.sortedByDescending { it.value }
        val best = ranked[0]; val second = ranked.getOrNull(1)?.value ?: 0
        if (best.value == 0) return Guess(Type.OTHER, 0, false)
        val type = if (best.key == Type.LETTER && (scores[Type.MEDICAL] ?: 0) >= 2) Type.MEDICAL else best.key
        return Guess(type, best.value, best.value >= 3 && best.value - second >= 2)
    }

    /**
     * Rules win when confident. Otherwise the model's own caption ("Receipt for groceries from…") beats its type field
     * (seen in B16: type "invoice", caption "Receipt for…"), then the type field, then the rules' weak guess.
     */
    fun decide(rules: Guess, model: String?, caption: String? = null): String {
        val m = model?.trim()?.lowercase()?.let { normalizeType(it) }
        val c = caption?.let { typeIn(it) }
        return when {
            rules.confident -> rules.type
            c != null -> c
            m != null && m != Type.OTHER -> m
            rules.type != Type.OTHER -> rules.type
            else -> m ?: Type.OTHER
        }
    }

    /** The first document word in a free-text caption, as a type. */
    fun typeIn(caption: String): String? {
        val m = Regex("\\b(receipt|invoice|bill|statement|e-?ticket|ticket|boarding pass|prescription|warranty|guarantee|passport|licen[cs]e|" +
            "clinic letter|hospital letter|medical|test results?|appointment letter|letter)\\b", RegexOption.IGNORE_CASE).find(caption) ?: return null
        val w = m.value.lowercase()
        return when {
            w.contains("clinic") || w.contains("hospital") || w.contains("medical") || w.contains("result") || w.contains("appointment") -> Type.MEDICAL
            else -> normalizeType(w)
        }
    }

    fun normalizeType(s: String): String? = when {
        s.startsWith("receipt") -> Type.RECEIPT; s.startsWith("medical") || s.contains("health") || s.contains("clinic") || s.contains("test result") -> Type.MEDICAL
        s.startsWith("prescription") -> Type.PRESCRIPTION; s.startsWith("ticket") || s.contains("boarding") -> Type.TICKET
        s.startsWith("invoice") || s.startsWith("bill") || s.startsWith("statement") -> Type.INVOICE; s.startsWith("warrant") || s.startsWith("guarantee") -> Type.WARRANTY
        s.startsWith("letter") -> Type.LETTER; s == "id" || s.contains("passport") || s.contains("licence") || s.contains("license") -> Type.ID
        s.startsWith("photo") || s.startsWith("picture") -> Type.PHOTO; s.startsWith("other") || s.startsWith("document") -> Type.OTHER
        else -> null
    }

    private val APPT_CUE = Regex("\\b(?:appointment|blood test|blood tests|review|check-?up|consultation|scan|mri|ecg|clinic|follow-?up|vaccination|jab|surgery|visit|depart(?:s|ure)?|boarding|kick-?off|starts?)\\b", RegexOption.IGNORE_CASE)
    private val TIME_OF_DAY = Regex("\\b\\d{1,2}[:.]\\d{2}\\s?(?:am|pm)?\\b|\\b\\d{1,2}\\s?(?:am|pm)\\b", RegexOption.IGNORE_CASE)

    data class Appointment(val at: LocalDateTime, val what: String, val phrase: String)

    /**
     * The first future appointment the text mentions: a line or sentence with a cue ("blood test", "appointment")
     * and a time of day, resolved relative to [base] (the document's date or the day it was kept).
     */
    fun appointment(text: String, base: LocalDate, now: LocalDateTime = LocalDateTime.now()): Appointment? {
        val parts = text.split(Regex("\\n|(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        for ((i, line) in parts.withIndex()) {
            // The cue and the time may sit on adjacent lines ("Blood test:" / "Friday 4 December 2026, 9:15").
            val window = listOfNotNull(line, parts.getOrNull(i + 1)).joinToString(" ")
            val cue = APPT_CUE.find(line) ?: continue
            if (!TIME_OF_DAY.containsMatchIn(window)) continue
            val phrase = window.replace(Regex("(\\d{1,2})\\.(\\d{2})"), "$1:$2")
            val r = DateResolver.resolve(phrase, base.atTime(8, 0)) ?: continue
            if (!r.hadTime || r.at.isBefore(now)) continue
            val what = cue.value.replaceFirstChar { it.uppercase() }
            return Appointment(r.at, what, window.take(160))
        }
        return null
    }

    private val AMOUNT = Regex("""([£$€])\s?(\d{1,6}(?:,\d{3})*\.\d{2})\b""")
    private val TOTAL_WORD = Regex("""\b(?:total|amount due|balance due|to pay)\b""", RegexOption.IGNORE_CASE)
    private val NOT_TOTAL = Regex("""\b(?:sub-?total|savings|discount|vat|tax)\b""", RegexOption.IGNORE_CASE)

    /**
     * The total printed on a receipt or bill, e.g. "£10.75", found without a model; null when the text doesn't show it
     * clearly (then the phone's model's reading is used).
     *
     * Text recognition often reads a receipt's prices as a column of their own, after every item name and the word
     * TOTAL, so the model, reading in order, took the first price for the total. Two cases are clear: a total line with
     * its amount on it; or an amount that is exactly the sum of all the amounts before it (the items).
     */
    fun total(text: String): String? {
        for (line in text.lines()) {
            if (!TOTAL_WORD.containsMatchIn(line) || NOT_TOTAL.containsMatchIn(line)) continue
            AMOUNT.findAll(line).lastOrNull()?.let { return it.value.replace(" ", "") }
        }
        if (!TOTAL_WORD.containsMatchIn(text)) return null
        val amounts = AMOUNT.findAll(text).map { it.value.replace(" ", "") to it.groupValues[2].replace(",", "").toBigDecimal() }.toList()
        var sum = java.math.BigDecimal.ZERO
        for ((i, a) in amounts.withIndex()) {
            if (i >= 2 && a.second.compareTo(sum) == 0) return a.first
            sum += a.second
        }
        return null
    }

    /** The date printed on the document (first date-like text), as YYYY-MM-DD. */
    fun printedDate(text: String): String? = DateResolver.normalizeDate(
        Regex("\\b\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}\\b|\\b\\d{1,2}(?:st|nd|rd|th)? [A-Za-z]{3,9} \\d{4}\\b|\\b[A-Za-z]{3,9} \\d{1,2}(?:st|nd|rd|th)?,? \\d{4}\\b|\\b\\d{4}-\\d{2}-\\d{2}\\b")
            .find(text)?.value)

    /**
     * The merchant the model copied from the text, on one line. The model can copy across a line break of the
     * recognised text ("SOUTHERN⏎e-ticket", a clinic's name above its hospital trust's), or across table cells, which the
     * text reader joins with " | " ("BOOTS PHARMACY | North Street, Brighton"); the first line, and its first cell, is
     * the name. Null when it gave none, or the word "null".
     */
    fun merchant(raw: String?): String? =
        raw?.lines()?.map { it.substringBefore(" | ").trim() }?.firstOrNull { it.isNotEmpty() }?.takeIf { !it.equals("null", true) }

    /** A short title on one line: the model's caption, else the type with the merchant or the first meaningful line. */
    fun title(type: String, caption: String?, merchant: String?, text: String): String {
        caption?.replace(Regex("\\s+"), " ")?.trim()?.trimEnd('.')?.takeIf { it.length in 4..80 && !it.equals("null", true) }?.let { return it }
        // A noun that reads well in "<noun> from <who>": a medical document is usually a letter, an invoice a bill.
        val label = when (type) { Type.MEDICAL -> "Letter"; Type.INVOICE -> "Bill"; Type.OTHER, Type.PHOTO -> "Document"; else -> Type.label(type) }
        merchant?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let { return "$label from $it" }
        val first = text.lines().map { it.trim() }.firstOrNull { it.length >= 4 && it.any(Char::isLetter) }?.take(60)
        return if (first != null && type == Type.OTHER) first else listOfNotNull(label, first?.let { "· $it" }).joinToString(" ")
    }
}
