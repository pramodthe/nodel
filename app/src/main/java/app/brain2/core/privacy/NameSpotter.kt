package app.brain2.core.privacy

/**
 * Tells names from ordinary words and tidies them: for memory (who someone is, the people in the graph) and for the
 * router (whether a question names someone memory knows). Rules only, no model.
 */
object NameSpotter {
    /** Words in names that identify no one by themselves: titles, relations and generic place or company words. */
    private val GENERIC = setOf(
        "aunt", "auntie", "aunty", "uncle", "cousin", "nan", "nana", "gran", "granny", "grandma", "grandpa", "grandad",
        "mum", "mom", "mother", "dad", "father", "sister", "brother", "son", "daughter", "wife", "husband", "partner",
        "boss", "friend", "doctor", "mrs", "miss", "sir", "prof", "professor", "nurse", "the", "and", "for", "saint",
        "street", "road", "lane", "avenue", "way", "close", "drive", "square", "park", "town", "city", "village", "centre",
        "center", "station", "house", "hall", "home", "store", "stores", "shop", "market", "supermarket", "cafe", "café",
        "coffee", "restaurant", "bar", "pub", "hotel", "clinic", "hospital", "pharmacy", "surgery", "practice", "school",
        "college", "university", "office", "bank", "energy", "group", "company", "services", "service", "partners",
        "limited", "ltd", "plc", "inc", "llc", "trust", "nhs", "north", "south", "east", "west", "new", "old", "great",
        "little", "upper", "lower", "royal", "county", "national", "international", "health", "medical", "gym", "studio",
        "team", "project", "club", "church", "gardens", "garden", "court", "place", "terrace", "crescent", "hill", "green",
        "bridge", "river", "beach", "airport", "flat", "apartment", "apartments", "building", "tower", "mall",
        // People by their role at work or around the user ("my manager asked me…"): a role word names nobody.
        "manager", "colleague", "coworker", "co-worker", "teammate", "supervisor", "director", "ceo", "founder", "owner",
        "client", "customer", "neighbour", "neighbor", "landlord", "landlady", "tenant", "roommate", "flatmate",
        "housemate", "teacher", "tutor", "coach", "mentor", "student", "classmate", "lawyer", "accountant", "dentist",
        "mechanic", "plumber", "babysitter", "nanny", "girlfriend", "boyfriend", "fiance", "fiancé", "fiancee", "fiancée",
        "niece", "nephew", "grandmother", "grandfather", "grandson", "granddaughter", "stepmother", "stepfather",
        // Kinds of places and things to visit ("the museum my sister suggested"): a kind is not a name.
        "museum", "temple", "shrine", "gallery", "library", "theatre", "theater", "cinema", "stadium", "zoo", "aquarium",
        "castle", "palace", "cathedral", "mosque", "synagogue", "monastery", "market", "harbour", "harbor", "port",
        "lake", "mountain", "island", "forest", "campus", "factory", "warehouse", "venue", "bakery", "salon", "spa",
    )

    fun isGeneric(word: String) = word.lowercase() in GENERIC

    /**
     * The distinctive parts of these names: capitalised words of three letters or more that aren't [GENERIC] and
     * aren't already one of the names. "Aunt Carol" → Carol; "WAITROSE & PARTNERS" → WAITROSE; "Kemp Town" → Kemp.
     *
     * @param skipEveryday Leave out everyday words ("Blood" of "Blood Sciences"); false for a person, whose surname
     *     counts even when it is one ("Low" of "Sarah Low").
     * @return The parts, each once, in the order found. Empty if no name has one.
     */
    fun nameParts(names: Collection<String>, skipEveryday: Boolean = true): List<String> {
        val whole = names.map { it.trim().lowercase() }.toSet()
        return names.flatMap { n -> n.split(Regex("[\\s\\-&/,.()]+")) }
            .map { it.trim('\'', '’').removeSuffix("'s").removeSuffix("’s").removeSuffix("'S").removeSuffix("’S") }
            .filter { it.length >= 3 && it.first().isLetter() && it.first().isUpperCase() && it.lowercase() !in GENERIC && it.lowercase() !in whole &&
                !(skipEveryday && isEveryday(it)) }
            .distinctBy { it.lowercase() }
    }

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
     * learns such words as names when they open a line ("Blood test: Friday…"). Words that are also first names (May,
     * Grace, Will, Rose, Mark) are not on the list. Some words on it are also surnames (Best, Low, Child): alone they
     * aren't names, but [nameParts] keeps a known person's surname (skipEveryday = false).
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
}
