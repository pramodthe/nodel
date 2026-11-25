package app.brain2.extract

import app.brain2.graph.Ontology

/**
 * Code checks what the model proposes (B10.1 found the model inventing relationships: 6.5% precision).
 *  1. [supported]: a model relationship is accepted only if its quote contains the ontology's evidence wording for that
 *     predicate, and its endpoint classes fit the predicate's domain and range (graph/Ontology.kt).
 *  2. [extract]: deterministic, high-precision patterns over the note text ("Mum", "X's sister is called Y",
 *     "my friend X", "X, my manager", a receipt's shop and town), source = rule.
 */
object RelationRules {
    const val VERSION = "relrules.v8"

    private val FIRST_PERSON = Regex("\\b(my|me|i|i'm|mine|our|we)\\b")

    /** "younger sister" → "sister", "big brother" → "brother". */
    fun normalizeQualifier(q: String?): String? = q?.lowercase()?.trim()
        ?.replace(Regex("^(younger|older|little|big|elder|baby|half|step)[- ]"), "")?.takeIf { it.isNotEmpty() && it != "null" }
        ?.let { Ontology.FAMILY_ROLES[it] ?: it }

    /** Relationship words that are entity names themselves (Mum, Dad) — only family_of may touch them, as the subject. */
    private val RELATIVE_NAMES = mapOf("mum" to "mother", "mom" to "mother", "mother" to "mother", "dad" to "father", "father" to "father")

    fun supported(predicate: String, quote: String, subject: String, subjectType: String, obj: String, objectType: String): Boolean {
        val q = quote.lowercase()
        val rel = Ontology.rel(predicate) ?: return false
        if (!rel.cue.containsMatchIn(q)) return false                       // the evidence must say it
        if (!Ontology.allows(predicate, subjectType, objectType)) return false  // domain / range ("unknown" passes)
        val s = subject.lowercase(); val o = obj.lowercase()
        if ((s != Validator.ME && Validator.isStopEntity(s)) || (o != Validator.ME && Validator.isStopEntity(o))) return false
        if ((s in RELATIVE_NAMES || o in RELATIVE_NAMES) && predicate != "family_of") return false
        if (o in RELATIVE_NAMES && s == Validator.ME) return false       // "me family_of Mum" is backwards; rules add the right one
        // A relationship to the writer needs first-person wording ("her friend Daniel" is not "my friend"), except a
        // family title the writer uses as a name: "Aunt Carol" in their own diary is their aunt.
        if ((s == Validator.ME || o == Validator.ME) && s !in RELATIVE_NAMES && !FIRST_PERSON.containsMatchIn(q) &&
            !(predicate == "family_of" && o == Validator.ME && titled(q, s))) return false
        return true
    }

    /** [subjectType]/[objectType]: the entity type to create an endpoint with when the model didn't name it. */
    data class RuleRelation(val subject: String, val predicate: String, val qualifier: String?, val obj: String, val quote: String, val start: Int, val end: Int,
                            val subjectType: String = "person", val objectType: String = "person")

    private const val STREET = "(?:street|st|road|rd|lane|ln|avenue|ave|way|place|pl|square|sq|parade|terrace|hill|row|close|drive|dr|gardens|crescent|walk|quay|market)"
    /**
     * A receipt's header: the shop's name on the first line, then its street address ending in the town
     * ("42 Western Road, Brighton"). Anchored to the start of the note, so an address mentioned in prose doesn't match.
     */
    private val RECEIPT_HEADER = Regex("\\A\\s*([A-Za-z0-9&'’. -]{3,40}?)\\s*\\n\\s*\\d+[A-Za-z]?,? [A-Za-z'’. -]{2,40}? $STREET\\.?,\\s*([A-Za-z][A-Za-z'’ -]{1,30}?)\\s*(?:\\n|\\z)",
        RegexOption.IGNORE_CASE)

    /** Deterministic relationships from the note text. [people] are person names present in the note (as written). */
    fun extract(text: String, people: Collection<String>): List<RuleRelation> {
        val out = mutableListOf<RuleRelation>()
        fun add(s: String, p: String, q: String?, o: String, m: MatchResult) =
            out.add(RuleRelation(s, p, q, o, text.substring(m.range.first, m.range.last + 1), m.range.first, m.range.last + 1))

        // "Mum" / "Dad" mentioned → family_of(mother/father) → me
        Regex("\\b(Mum|Mom|Dad)\\b", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val role = RELATIVE_NAMES.getValue(m.value.lowercase())
            add(m.value.replaceFirstChar { it.uppercase() }.let { if (it == "Mom") "Mum" else it }, "family_of", role, Validator.ME, m)
        }
        // "Aunt Carol" / "Uncle Ben" → family_of(aunt/uncle) → me
        Regex("\\b(aunt|auntie|uncle) ([a-z]{2,})\\b", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val role = if (m.groupValues[1].lowercase().startsWith("aunt")) "Aunt" else "Uncle"
            add("$role ${m.groupValues[2].replaceFirstChar { it.uppercase() }}", "family_of", role.lowercase(), Validator.ME, m)
        }
        val names = people.filter { it.length >= 2 && it.lowercase() !in RELATIVE_NAMES }.sortedByDescending { it.length }
        // Mum and Dad can own a relation ("Mum's younger sister") but are never its subject here: their own role comes above.
        val owners = names + people.filter { it.lowercase() in RELATIVE_NAMES }
        val roleRx = "(?:(?:younger|older|elder|little|big|baby|twin|half|step) )?(sister|brother|mother|father|aunt|uncle|cousin|daughter|son|niece|nephew|wife|husband)"
        for (a in owners) for (b in names) if (a != b) {
            val ea = Regex.escape(a); val eb = Regex.escape(b)
            // "<A>'s sister is called <B>" / "<A>'s sister <B>" / "<B>, <A>'s (younger) sister"
            Regex("\\b$ea[’']s $roleRx(?: is called| is| named)? $eb\\b", RegexOption.IGNORE_CASE).find(text)?.let { add(b, "family_of", it.groupValues[1].lowercase(), a, it) }
            Regex("\\b$eb, $ea[’']s $roleRx\\b", RegexOption.IGNORE_CASE).find(text)?.let { add(b, "family_of", it.groupValues[1].lowercase(), a, it) }
            // "<A>'s friend <B>" / "her friend <B>" handled below
            Regex("\\b$ea[’']s friend $eb\\b", RegexOption.IGNORE_CASE).find(text)?.let { add(b, "friend_of", null, a, it) }
        }
        for (b in names) {
            val eb = Regex.escape(b)
            Regex("\\bmy (?:best )?friend $eb\\b|\\b$eb, my (?:best )?friend\\b", RegexOption.IGNORE_CASE).find(text)?.let { add(b, "friend_of", null, Validator.ME, it) }
            Regex("\\b$eb, my (?:line )?manager\\b|\\bmy (?:line )?manager,? $eb\\b|\\bmy boss,? $eb\\b", RegexOption.IGNORE_CASE).find(text)?.let { add(b, "manages", null, Validator.ME, it) }
            Regex("\\bmy $roleRx,? $eb\\b|\\b$eb, my $roleRx\\b", RegexOption.IGNORE_CASE).find(text)?.let {
                val role = it.groupValues.drop(1).firstOrNull { g -> g.isNotEmpty() }?.lowercase()
                add(b, "family_of", role, Validator.ME, it)
            }
        }
        RECEIPT_HEADER.find(text)?.let { m ->
            val shop = m.groupValues[1].trim(); val town = m.groupValues[2].trim()
            if (shop.any { it.isLetter() } && town.lowercase() != shop.lowercase())
            {
                val quote = m.value.trim(); val start = text.indexOf(quote, m.range.first)
                out.add(RuleRelation(shop, "located_in", null, town, quote, start, start + quote.length, subjectType = "org", objectType = "place"))
            }
        }
        // "her friend <B>" / "his sister is called <B>": the owner is the one other person named in this sentence or the
        // previous one; with none or several candidates the rule says nothing.
        for (b in names) {
            Regex("\\b(?:her|his) (friend|$ROLE_WORDS)(?: is called| is| named|,)? ${Regex.escape(b)}\\b", RegexOption.IGNORE_CASE).find(text)?.let { m ->
                val window = text.substring(0, m.range.first).split(Regex("(?<=[.!?])\\s+")).takeLast(2).joinToString(" ")
                val owner = names.filter { it != b && Regex("\\b${Regex.escape(it)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(window) }
                    .distinctBy { it.lowercase() }.singleOrNull() ?: return@let
                val word = m.groupValues[1].lowercase()
                if (word == "friend") add(b, "friend_of", null, owner, m) else add(b, "family_of", word, owner, m)
            }
        }
        return out.distinctBy { "${it.subject.lowercase()}|${it.predicate}|${it.obj.lowercase()}" }
    }

    private val TITLE = "aunt|auntie|uncle|grandma|grandpa|granny|grandad|gran|nan|nana"

    /** "Aunt Carol" / "uncle ben": the quote calls [name] by a family title. */
    private fun titled(quote: String, name: String): Boolean {
        val bare = name.trim().replace(Regex("^(?:$TITLE)\\s+", RegexOption.IGNORE_CASE), "")
        return Regex("\\b(?:$TITLE)\\s+${Regex.escape(bare)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(quote)
    }

    private const val ROLE_WORDS = "sister|brother|mother|father|aunt|uncle|cousin|daughter|son|niece|nephew|wife|husband"

    val PRONOUNS = setOf("he", "she", "him", "his", "her", "hers", "they", "them", "their", "theirs", "it", "its")
    private val ANAPHOR = Regex("\\b(he|she|him|his|her|hers|they|them|their|there|it|its)\\b", RegexOption.IGNORE_CASE)
    private val SENTENCE_END = Regex("(?<=[.!?])\\s+|\\n+")

    /**
     * Whether [name] is mentioned where the quote [start, end) stands: in the quote or its sentence, or, when that sentence
     * has a pronoun ("her copy", "his sister", "my contact there"), in one of the two sentences before it.
     */
    fun nearQuote(text: String, start: Int, end: Int, name: String): Boolean {
        val starts = listOf(0) + SENTENCE_END.findAll(text).map { it.range.last + 1 }.filter { it < text.length }
        val k = starts.indexOfLast { it <= start }.coerceAtLeast(0)
        fun sentence(j: Int) = text.substring(starts[j], if (j + 1 < starts.size) starts[j + 1] else text.length)
        val here = sentence(k) + " " + text.substring(start, end)
        val word = Regex("\\b${Regex.escape(name.trim())}\\b", RegexOption.IGNORE_CASE)
        if (word.containsMatchIn(here)) return true
        return ANAPHOR.containsMatchIn(here) && (maxOf(0, k - 2) until k).any { word.containsMatchIn(sentence(it)) }
    }

    /**
     * The family role a quote actually states, checked against the model's [qualifier]. When the quote names the role
     * relative to the relationship's [obj] ("<obj>'s younger sister", or "my sister" when obj is the writer), that role
     * wins: in "Aunt Carol, Mum's younger sister" Carol is Mum's sister, and "aunt" is her role to the writer. Otherwise
     * the qualifier stands only if the quote states it (a missing one is filled when the quote has exactly one role
     * word); a qualifier the quote doesn't state means the model misread the sentence, so null (drop): correcting it to
     * whatever role word is there turned "Mum's younger sister" into "Mum is my sister". A possessive names the other
     * person, not the role.
     */
    fun qualifierFromQuote(quote: String, qualifier: String?, obj: String? = null): String? {
        if (obj != null) {
            val owner = if (obj == Validator.ME) "\\bmy" else "\\b${Regex.escape(obj.trim())}[’']s"
            // the role is the next word, or the one after an adjective ("my cousin", "Mum's younger sister")
            Regex("$owner ([a-z]+)(?: ([a-z]+))?\\b", RegexOption.IGNORE_CASE).find(quote)
                ?.let { m -> m.groupValues.drop(1).firstNotNullOfOrNull { Ontology.FAMILY_ROLES[it.lowercase()] } }?.let { return it }
        }
        val roles = Regex("\\b([a-z]+)\\b(?![’']s)").findAll(quote.lowercase()).mapNotNull { Ontology.FAMILY_ROLES[it.groupValues[1]] }.toSet()
        return when {
            qualifier != null -> qualifier.takeIf { it in roles }
            roles.size == 1 -> roles.single()
            else -> null
        }
    }
}
