package app.brain2.pipeline

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.fillPrompt
import app.brain2.core.time.DateResolver
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What document reading sends to the phone's model: the text read from a saved photo or document.

/** The document prompt, versioned. */
object DocPrompts {
    const val DOC_VERSION = "doc.v1"

    /** Documents and photos (receipts, clinic letters, tickets…): the phone's model reads the OCR text (first pages for PDFs). */
    fun doc(ocrText: String): String = fillPrompt("""
        This is a photo or document the user saved in their private notes app: for example a receipt, a letter from a clinic,
        a prescription, a ticket, a bill or a warranty. Use the text read from it to fill the fields.
        Copy names, amounts, dates and times exactly as printed. If a field is not there, use null. Never invent values.

        Text read from it:
        {{ocr}}
    """, "ocr" to ocrText.take(3_000))
}

/** What a saved photo or document is (the phone's model reads its text). Superset of ReceiptFields. */
@Serializable
@Generable(description = "What a saved photo or document is, and its key details")
data class DocFields(
    @Guide(description = "One of: receipt, medical, prescription, ticket, invoice, warranty, letter, id, photo, other")
    val type: String = "other",
    @Guide(description = "Shop, clinic, company or organisation name exactly as printed, or null")
    val merchant: String? = null,
    @Guide(description = "The date printed on it as YYYY-MM-DD, or null")
    val date: String? = null,
    @Guide(description = "Total amount paid exactly as printed including currency symbol, e.g. '£24.00', or null")
    val total: String? = null,
    @Guide(description = "An appointment, test, departure or deadline it mentions, copied exactly as printed with its date and time (e.g. 'Blood test: Friday 4 December 2026 at 9:15'), or null")
    val appointment: String? = null,
    @Guide(description = "One short sentence saying what this is, e.g. 'Receipt for a kettle from Argos' or 'Clinic letter about a blood test'")
    val caption: String = "",
) {
    companion object
}

/**
 * Document or photo structuring from its OCR text (raw text, so on the phone only). The phone's model reads text
 * only, so [image] is not used; it stays in the signature for when a model that sees images is added.
 */
@Suppress("UNUSED_PARAMETER")
suspend fun AiClient.docFields(ocrText: String, image: android.graphics.Bitmap): AiResult<DocFields> {
    val r = onDeviceObject(DocFields.serializer(), DocPrompts.doc(ocrText), maxTokens = 300)
    return r.copy(value = r.value.copy(date = DateResolver.normalizeDate(r.value.date) ?: r.value.date))
}
