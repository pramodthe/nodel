package app.brain2.core.privacy

/**
 * Finds the names in a new text before it can go to the cloud, so each one is replaced by a token first.
 *
 * Two sources: the names Qwen lists on the phone, and a rule that catches every capitalised word inside a
 * sentence, in case Qwen misses one. A name the rule over-catches ("Monday" is excluded, an unusual capitalised word
 * is not) only costs the cloud a little context; a name that is missed would leave the phone.
 */
object NameSpotter {
    /** One name found in a text. [type] is "person", "place", "org" or "name" (unknown kind). */
    data class Name(val text: String, val type: String)

    private val WORD = Regex("[\\p{L}][\\p{L}\\p{N}'’\\-]*")
    private val SENTENCE_END = setOf('.', '!', '?', ':', ';', '\n')
    /** Capitalised words that are not names: the writer, days, months and common abbreviations. */
    private val NOT_NAMES = setOf(
        "i", "i'm", "i’m", "i've", "i’ve", "i'll", "i’ll", "i'd", "i’d", "ok", "tv", "am", "pm", "gp", "nhs", "uk", "usa", "us",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
        "christmas", "easter", "mr", "mrs", "ms", "dr", "prof",
    ) + setOf("feb", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "mon", "tue", "tues", "wed", "thu", "thurs", "fri")
    // Days and months, written out or short: never a name, nor the end of one ("Oct-31 Oct").
    private val DATES = setOf(
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
        "feb", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "mon", "tue", "tues", "wed", "thu", "thurs", "fri",
    )
    /**
     * Words that open a sentence before a name ("Called Daniel", "Hi Maya", "Lent Jonah my bike"): never part of the
     * name, and never a name on their own.
     */
    private val OPENERS = setOf(
        "hi", "hey", "hello", "dear", "thanks", "thank", "congrats", "please", "sorry", "okay",
        "called", "rang", "phoned", "texted", "messaged", "emailed", "told", "asked", "chased", "pinged", "invited",
        "thanked", "helped", "sent", "paid", "bought", "lent", "borrowed", "owed", "met", "saw", "visited", "gave", "got",
        "took", "brought", "booked", "cancelled", "reminded", "call", "text", "email", "tell", "ask", "remind", "pay",
        "buy", "send", "meet", "visit", "see", "ring",
    )
    // Small words that stay lower-case inside a name: "Bank of England", "Newcastle upon Tyne", "Ludwig van Beethoven".
    private val PARTICLES = setOf("of", "the", "and", "de", "da", "del", "della", "di", "du", "la", "le", "van", "von", "der",
        "den", "y", "upon", "on", "&")
    // A run of more than this many capitalised words is a heading or a line of a scanned form, not a name.
    private const val MAX_RUN = 4
    // A stored name longer than this is a whole line an older rule took from a scanned form. (Looser than MAX_RUN:
    // a real long name refused here would leave the phone unhidden.)
    private const val MAX_STORED = 6
    /** Ordinary words, written in capitals or not ("IN", "OF", "The"): never a name on their own. */
    private val QUESTION_WORDS = setOf("which", "what", "where", "who", "whom", "whose", "when", "why", "how")
    /**
     * Returns true for an everyday word that, alone, is never a name: "Blood", "Please", "Test", "Dear". A small model
     * learns such words as names when they open a line ("Blood test: Friday…"), and hiding them hides the word
     * everywhere, so the cloud reads "[NAME_6] test". Words that are also first names (May, Grace, Will, Rose, Mark)
     * are not on the list. Some words on it are also surnames (Best, Low, Child): alone they aren't names, but the
     * surname of a person memory knows is still hidden as part of that person's name (see Redactor.nameParts).
     */
    fun isEveryday(word: String) = word.trim().lowercase() in EVERYDAY

    private val TOKEN_LIKE = Regex("\\[[A-Za-z]+_\\d+]")

    private val EVERYDAY = setOf(
        "please", "thank", "thanks", "dear", "yours", "sincerely", "regards", "hello", "hi", "hey", "kind", "best",
        "next", "last", "first", "new", "old", "review", "level", "floor", "room", "entrance", "ground",
        "test", "tests", "blood", "urine", "scan", "result", "results", "report", "letter", "note", "notes", "form",
        "appointment", "appointments", "date", "time", "today", "tomorrow", "yesterday", "morning", "afternoon", "evening",
        "night", "week", "weekend", "month", "year", "total", "subtotal", "amount", "due", "paid", "payment", "invoice",
        "receipt", "card", "cash", "qty", "quantity", "item", "items", "order", "delivery", "address", "phone",
        "email", "number", "ref", "reference", "account", "balance", "patient", "patients", "outpatients", "inpatients",
        "take", "taken", "tablet", "tablets", "capsule", "capsules", "dose", "doses", "daily", "twice", "once", "continue",
        "stop", "start", "call", "text", "see", "attend", "bring", "book", "booked", "booking", "meeting", "lunch", "dinner",
        "breakfast", "tea", "gym", "work", "office", "team", "plan", "plans", "idea", "ideas", "list", "todo", "reminder",
        "remember", "buy", "get", "pay", "send", "sent", "check", "done", "finish", "finished", "ok", "okay", "sure",
        "maybe", "good", "great", "nice", "fine", "bad", "sorry", "happy", "sad", "tired", "drained", "sick", "ill",
        "fasting", "food", "water", "milk", "bread", "eggs", "flight", "flights", "train", "bus", "taxi", "car", "ticket",
        "tickets", "seat", "platform", "departure", "arrival", "return", "adult", "child", "holiday", "trip", "party",
        "birthday", "gift", "present", "wedding", "family", "friends", "everyone", "someone", "nothing", "something",
        "everything", "important", "urgent", "private", "confidential", "also", "still", "just", "only", "really", "very",
        "much", "many", "more", "most", "less", "other", "another", "same", "back", "again", "always", "never", "often",
        "usually", "soon", "later", "early", "late", "since", "until", "because", "however", "yesterday's", "today's",
        "medicine", "medicines", "prescription", "repeat", "pharmacy", "results", "range", "high", "low", "normal",
        "visa", "passport", "contactless", "debit",
        "place", "type", "code", "sex", "issue", "birth", "expiry", "surname", "nationality", "authority", "republic",
        "given", "names", "signature", "holder", "holder's", "personal", "id", "data", "kod", "typ",
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "first", "second", "third",
    )

    private val ORDINARY = setOf(
        "a", "an", "the", "and", "or", "but", "nor", "so", "yet", "of", "in", "on", "at", "to", "by", "for", "from", "with",
        "into", "onto", "over", "under", "about", "after", "before", "as", "is", "are", "was", "were", "be", "been", "it",
        "its", "this", "that", "these", "those", "there", "here", "not", "no", "yes", "all", "any", "some", "each", "now",
        "then", "than", "if", "when", "where", "who", "what", "which", "why", "how", "do", "does", "did", "has", "have",
        "had", "he", "she", "they", "them", "his", "her", "their", "our", "your", "you", "we", "me", "my", "up", "down",
        "out", "off", "via", "per",
        // Words that scanned documents write with capitals: a label, never a name.
        "desk", "level", "seat", "trust", "flat", "total", "card", "sample", "report", "test", "result", "results", "name",
        "patient", "product", "serial", "warranty", "year", "directions", "invoice", "receipt", "ticket", "item", "items",
        "price", "amount", "date", "page", "reference", "number", "account", "address", "unit", "dose", "tablet", "tablets",
        "adult", "valid", "collected", "authorised", "contactless", "partners", "kept", "country",
    )

    /**
     * Returns true if [text] can be a name: two letters or more, not an ordinary word such as "in" or "The" on its own,
     * and no ordinary word written in capitals inside it ("IN Japan"). For names learned earlier, e.g. words picked
     * up from a fact label like "LOCATED_IN".
     */
    fun canBeName(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2 || t.lowercase() in ORDINARY || t.lowercase() in OPENERS) return false
        // "[PLACE_13]": one of Brain2's own tokens that memory stored as a name when it came back unrestored. As a name it
        // would match the real token in every request, and the leak check would stop them all.
        if (TOKEN_LIKE.containsMatchIn(t)) return false
        // "Blood" (of "Blood test"), "Please" (of "Please attend"): an everyday word alone is never a name, nor are a
        // form's labels made only of such words ("GIVEN NAMES", "PERSONAL ID", "PLACE OF BIRTH").
        if (t.split(Regex("\\s+")).all { w -> w.trim('\'', '’').let { isEveryday(it) || it.lowercase() in ORDINARY } }) return false
        // "£950", "24": an amount or a number is never a name.
        if (t.count { it.isLetter() } < 2) return false
        // "Which country", "What time": a question's opening words are never a name.
        if (t.substringBefore(' ').lowercase() in QUESTION_WORDS) return false
        // "IN Japan": an ordinary word in capitals came from a label or a shouted word, not from a name.
        return t.split(Regex("\\s+")).none { w -> w.length >= 2 && w == w.uppercase() && w.lowercase() in ORDINARY }
    }

    /**
     * Returns [text] as a name to hide, or null if it isn't one.
     *
     * Names picked up by an earlier, looser rule are tidied the same way as new ones: a word that opened the sentence
     * is dropped ("Called Daniel" gives "Daniel"), so are ordinary words at either end ("Maya Hart collected" gives
     * "Maya Hart"), and a run of more than six words (a line of a scanned form) is refused. A name of unknown kind
     * with a lower-case word after the first ("Desk lamp", "Kettle 1.7L stainless") is a phrase that opened a
     * sentence, not a name; "Bank of England" is a name.
     *
     * @param text A name as found, e.g. "Called Daniel".
     * @param type Its kind: "person", "place" or "org" when a model said so (then it is kept as written), else "name".
     * @param capped Refuse a name longer than six words. False for names memory learned as entities: a long name is
     *     rare there, and one refused would leave the phone unhidden.
     * @return The name, e.g. "Daniel"; null if nothing of it is a name.
     */
    fun tidy(text: String, type: String = "name", capped: Boolean = true): String? {
        val written = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            .dropLastWhile { it.lowercase() in ORDINARY || it.lowercase() in DATES }
        // Checked as written, before an opening word is dropped: "Desk lamp" is a phrase, not "lamp".
        if (type == "name" && written.drop(1).any { w -> w.first().isLowerCase() && w.lowercase() !in PARTICLES }) return null
        val words = written.dropWhile { it.lowercase() in OPENERS || it.lowercase() in ORDINARY || it.lowercase() in DATES }
        if (words.isEmpty() || (capped && words.size > MAX_STORED)) return null
        return words.joinToString(" ").takeIf(::canBeName)
    }

    /**
     * Returns the capitalised words and runs of words that stand inside a sentence, e.g. "Hotel Granvia" and "Anna"
     * in "My sister Anna booked the Hotel Granvia". Each once, in order, typed "name".
     *
     * A capitalised word that opens a sentence is taken only when it continues into a run ("Kyoto Station is big" gives
     * "Kyoto Station"), because any sentence starts with a capital; a word such as "Called" or "Hi" that opens the
     * sentence is dropped from the run ("Called Daniel" gives "Daniel"). Countries written as abbreviations (UK, USA),
     * days and months, and runs of more than four words (headings of scanned forms) are left out. Empty if there are none.
     */
    fun capitalised(text: String): List<Name> {
        val out = LinkedHashSet<String>()
        val run = mutableListOf<String>()
        var runOpensSentence = false
        var lastEnd = 0
        fun flush() {
            // "Called Daniel": the verb that opens the sentence is not part of the name.
            val words = if (runOpensSentence) run.dropWhile { it.lowercase() in OPENERS } else run.toList()
            // A lone word that opens a sentence is just a sentence start; a run of two or more is a name.
            val loneStart = runOpensSentence && words.size == run.size && words.size == 1
            if (words.isNotEmpty() && words.size <= MAX_RUN && !loneStart) out += words.joinToString(" ")
            run.clear()
        }
        for (m in WORD.findAll(text)) {
            val gap = text.substring(lastEnd, m.range.first)
            val opens = lastEnd == 0 || gap.any { it in SENTENCE_END }
            val word = m.value.removeSuffix("'s").removeSuffix("’s")
            // Part of an identifier such as a fact label ("LOCATED_IN") is not a name.
            val inLabel = text.getOrNull(m.range.first - 1) == '_' || text.getOrNull(m.range.last + 1) == '_'
            val capital = word.first().isUpperCase() && word.lowercase() !in NOT_NAMES && word.length >= 2 &&
                word.lowercase() !in ORDINARY && !inLabel
            // A run continues only across plain spaces: "Anna, Tom" are two names, and so are two lines of a form.
            if (run.isNotEmpty() && (gap.any { !it.isWhitespace() || it in SENTENCE_END } || !capital)) flush()
            if (capital) {
                if (run.isEmpty()) runOpensSentence = opens
                run += word
            }
            lastEnd = m.range.last + 1
        }
        flush()
        return out.map { Name(it, "name") }
    }

    /**
     * Merges the names a model listed with the rule's, keeping the model's type where both found the same name.
     *
     * @param listed What Qwen returned, as (name, kind) pairs, e.g. ("Anna", "person"). A name that is not in
     *     [text], is "user" or the writer, or is shorter than two letters is dropped; so is an ordinary lower-case
     *     word ("sister", "peanuts"), which Nano sometimes lists.
     * @return Every name to hide in [text], longest first. Empty if there are none.
     */
    fun merge(text: String, listed: List<Pair<String, String>>): List<Name> {
        val byKey = LinkedHashMap<String, Name>()
        for ((raw, kind) in listed) {
            val name = raw.trim().trim('"', '\'', '.', ',')
            if (!canBeName(name) || name.lowercase() in SELF || !text.contains(name, ignoreCase = true)) continue
            val type = when (kind.trim().lowercase()) {
                "person", "people" -> "person"; "place", "location" -> "place"; "org", "organisation", "organization", "company" -> "org"
                else -> "name"
            }
            // Nano also lists ordinary words ("sister", "peanuts"). A name written without a capital or a digit is kept
            // only when Nano called it a person, place or organisation and no word of it is a generic one.
            val written = text.substring(text.indexOf(name, ignoreCase = true)).take(name.length)
            val marked = written.any { it.isUpperCase() || it.isDigit() }
            if (!marked && (type == "name" || written.split(' ').any { Redactor.isGeneric(it) })) continue
            byKey.putIfAbsent(name.lowercase(), Name(written, type))
        }
        capitalised(text).forEach { byKey.putIfAbsent(it.text.lowercase(), it) }
        return byKey.values.sortedByDescending { it.text.length }
    }

    private val SELF = setOf("user", "i", "me", "my", "myself", "we", "us")
}
