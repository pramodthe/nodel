package app.brain2.notes

import app.brain2.core.data.NoteDoc

/**
 * Short names for kept documents. The document reader writes captions like "Receipt for a 1.7L stainless steel kettle
 * from Argos" and copies shop names as printed ("WAITROSE & PARTNERS"). Lists read better as who + what:
 * "Argos receipt" over "1.7L stainless steel kettle". Pure, so it is unit-tested.
 */
object DocNames {
    data class Name(val title: String, val what: String)

    private val NOUN = mapOf(
        NoteDoc.Type.RECEIPT to "receipt", NoteDoc.Type.INVOICE to "bill", NoteDoc.Type.WARRANTY to "warranty", NoteDoc.Type.TICKET to "ticket",
        NoteDoc.Type.PRESCRIPTION to "prescription", NoteDoc.Type.MEDICAL to "letter", NoteDoc.Type.LETTER to "letter", NoteDoc.Type.ID to "ID",
    )

    /** What the reader puts in front of the subject: "Receipt for a", "2-YEAR WARRANTY for a", "Prescription details for". */
    private val LEAD = Regex("^(?:a |an |the )?(?:\\d+-?year |\\d+ ?yr )?(?:receipt|invoice|bill|statement|warranty|guarantee|e-?ticket|ticket|" +
        "prescription(?: details)?|medical(?: letter| document| record)?|letter|document|photo|scan)s?\\b(?: details)?\\s*(?:for|from|of|at|about|on)?\\s*(?:a |an |the )?",
        RegexOption.IGNORE_CASE)
    private val SHOP_LEAD = Regex("^([A-Z][\\w&'’-]*(?: [A-Z][\\w&'’-]*){0,2}) (?:e-?ticket|ticket|receipt|invoice|bill)\\b\\s*(?:for|from|of)?\\s*(?:a |an |the )?",
        RegexOption.IGNORE_CASE)

    /** "WAITROSE & PARTNERS" → "Waitrose & Partners"; short capitals stay (NHS, UK, EE); mixed case is left alone. */
    fun tidy(name: String): String = name.trim().split(Regex("(?<=\\s)|(?=\\s)")).joinToString("") { w ->
        if (w.length > 3 && w.any(Char::isLetter) && w == w.uppercase()) w.lowercase().replaceFirstChar { it.uppercase() } else w
    }

    fun of(type: String?, title: String?, merchant: String?): Name {
        val shop = merchant?.trim()?.takeIf { it.length >= 2 && it.any(Char::isLetter) && !it.equals("null", true) }?.let(::tidy)
        val caption = title?.trim().orEmpty()
        var what = caption
        var who = shop
        val fromCaption = SHOP_LEAD.find(caption)
        if (who == null && fromCaption != null) { who = tidy(fromCaption.groupValues[1]); what = caption.substring(fromCaption.range.last + 1) }
        else what = what.replace(LEAD, "")
        // "… from Argos", "… at Lighthouse Home Store", "… for Octopus Energy": the shop is already in the title.
        who?.let { w -> what = what.replace(Regex("\\s*\\b(?:from|at|for|by)\\s+(?:the\\s+)?" + Regex.escape(w) + "\\b.*$", RegexOption.IGNORE_CASE), "") }
        what = what.replace(Regex("\\s+purchase$", RegexOption.IGNORE_CASE), "").trim().trimEnd('.', ',')
        if (who != null && what.equals(who, ignoreCase = true)) what = ""
        val noun = type?.let { NOUN[it] }
        val name = when {
            who != null && noun != null -> "$who $noun"
            who != null -> who
            noun != null && what.isNotEmpty() -> "${noun.replaceFirstChar { it.uppercase() }}: ${what.replaceFirstChar { it.lowercase() }}".also { what = "" }
            caption.isNotEmpty() -> tidy(caption).also { what = "" }
            else -> type?.let { NoteDoc.Type.label(it) } ?: "Document"
        }
        return Name(name, what.replaceFirstChar { it.uppercase() })
    }
}
