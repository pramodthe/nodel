package app.brain2.core.privacy

/**
 * Says whether a text is about the user's health, so its facts are extracted on the phone only.
 *
 * Health words are ordinary words, not names: hiding names would still send "allergic to penicillin" to the cloud.
 * The list is wide on purpose. A text wrongly held back only gets a weaker extraction; one wrongly sent can't be
 * taken back.
 */
object HealthWords {
    private val WORDS = Regex(
        "(?i)\\b(allerg\\w*|diagnos\\w*|symptom\\w*|seizure\\w*|epilep\\w*|medication\\w*|medicine\\w*|tablets?|pills?|capsules?|dose\\w*|dosage|" +
            "prescri\\w*|pharmac\\w*|\\d+\\s?(?:mg|mcg|ml)|blood (?:test|pressure|sugar)|cholesterol|diabet\\w*|asthma\\w*|migraine\\w*|" +
            "depress\\w*|anxiety|anxious|panic attack\\w*|therap\\w*|counsell\\w*|psychiatr\\w*|surgery|operation|hospital\\w*|clinic\\w*|" +
            "doctor\\w*|dr\\.?|gp|nurse\\w*|dentist\\w*|physio\\w*|neurolog\\w*|consultant|scan|x-ray|mri|biopsy|cancer\\w*|tumou?r\\w*|" +
            "pregnan\\w*|miscarr\\w*|infection\\w*|antibiotic\\w*|vaccin\\w*|injur\\w*|fractur\\w*|pain\\w*|ill|illness\\w*|sick|fever|" +
            "weight|calorie\\w*|kcal|bmi|" +
            // Symptoms: "my knee hurts", "a headache", "sore throat".
            "hurts?|hurting|(?:head|back|tooth|stomach|ear)?aches?|aching|sore(?:ness)?|sprain\\w*|swollen|swelling|rash\\w*|" +
            "bleed\\w*|nause\\w*|vomit\\w*|dizz\\w*|inflam\\w*|cough\\w*|flu|" +
            // Common medicines, and drug-name endings ("ibuprofen", "amoxicillin", "atorvastatin").
            "ibuprofen|paracetamol|acetaminophen|aspirin|naproxen|codeine|tramadol|morphine|oxycodone|insulin|metformin|" +
            "antihistamine\\w*|steroid\\w*|inhaler\\w*|nurofen|panadol|advil|tylenol|" +
            "\\w+(?:profen|cillin|mycin|cycline|statin|azepam|zolam|oxetine|triptan|prazole|sartan|olol))\\b")

    /** Document types that are health records whatever their words. */
    private val DOC_TYPES = setOf("medical", "prescription")

    /**
     * Returns true if [text], e.g. "I'm allergic to penicillin", mentions health, or [docType] (a document's type, e.g.
     * "prescription"; null for a plain note) is a health record.
     */
    fun matches(text: String, docType: String? = null): Boolean = docType?.lowercase() in DOC_TYPES || WORDS.containsMatchIn(text)
}
