package app.brain2.capture

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// How photo sorting decides what a photo shows, on the phone, without a language model: one camera for everything.

/**
 * Sorts a photo from what ML Kit finds in it on the phone: its text (OCR) and its image labels (ML Kit's bundled
 * labeller, e.g. "Food", "Pizza", "Coffee"). The phone's language model reads text only, so it can't look at photos.
 */
object PhotoKinds {
    /** Bumped when the rules change. */
    const val VERSION = "photokind.rules.v1"

    /** At least this many letters or digits of text make a photo a document (a receipt, a letter, a label). */
    const val DOCUMENT_MIN_CHARS = 40

    /** How sure the labeller must be of a food label to call the photo a meal. */
    const val MEAL_MIN_CONFIDENCE = 0.6f

    /** Labels that mean food or a drink, compared without case. Labels the labeller doesn't have simply never match. */
    val FOOD_LABELS = setOf(
        "food", "dish", "cuisine", "meal", "fast food", "dessert", "cake", "pizza", "sushi", "pasta", "noodle", "salad",
        "soup", "sandwich", "hamburger", "cheeseburger", "hot dog", "bread", "cookie", "fruit", "vegetable", "breakfast",
        "lunch", "dinner", "supper", "bento", "coffee", "cappuccino", "tea", "juice", "drink", "cocktail", "wine", "beer",
        "smoothie", "ice cream", "egg", "meat", "rice", "curry", "snack",
    )

    /**
     * Decides what a photo mainly shows.
     *
     * @param ocrText The text OCR found in the photo; empty if none.
     * @param labels The image labels with their confidence, e.g. [("Food", 0.91f), ("Plate", 0.7f)].
     * @return "document" when it has enough text, else "meal" when a food label is confident enough, else "other".
     */
    fun decide(ocrText: String, labels: List<Pair<String, Float>>): String = when {
        ocrText.count { it.isLetterOrDigit() } >= DOCUMENT_MIN_CHARS -> "document"
        labels.any { (l, c) -> c >= MEAL_MIN_CONFIDENCE && l.trim().lowercase() in FOOD_LABELS } -> "meal"
        else -> "other"
    }

    /**
     * The image labels ML Kit's bundled labeller finds in [photo], on the phone.
     *
     * @return Each label with its confidence, most confident first; empty if it found none.
     */
    suspend fun labels(photo: Bitmap): List<Pair<String, Float>> {
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
        try {
            return suspendCancellableCoroutine { cont ->
                labeler.process(InputImage.fromBitmap(photo, 0))
                    .addOnSuccessListener { r -> cont.resume(r.map { it.text to it.confidence }.sortedByDescending { it.second }) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } finally { labeler.close() }
    }
}
