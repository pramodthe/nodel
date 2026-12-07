package app.brain2.capture

// How photo sorting decides what a photo shows, on the phone: one camera for everything.

/**
 * The question d1 answers about a photo taken in Ask, with its image part (`mmproj-d1-2B-Q8_0.gguf`), and what each
 * answer covers (d1 reads the descriptions, a name alone tells it little). One pass of about 0.7 s on the phone, the
 * photo sent at 384 pixels. On 24 test photos (7 meals, 9 documents, 8 others) it sorted all 24, at 384, 512 and 768
 * pixels alike; ML Kit's image labels, which it replaces, told a meal from anything else for 22 (bench/results/vision).
 */
object PhotoKinds {
    /** Bumped when the question or its answers change. */
    const val VERSION = "photokind.d1.v1"

    /** d1's question about a photo. */
    const val D1_QUESTION = "What does this photo mainly show?"

    /** The answers, each with what it covers. */
    val D1_OPTIONS = linkedMapOf<String, String?>(
        "meal" to "Food or drink to eat or drink now: a plate, a meal, a dish, a snack, a drink",
        "document" to "A page, screen or label with printed text: a receipt, a letter, a ticket, a bill, a form, a prescription",
        "other" to "Anything else: an animal, a plant, a place, a person, an object",
    )
}
