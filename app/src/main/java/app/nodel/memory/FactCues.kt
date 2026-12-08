package app.nodel.memory

/**
 * Words a fact needs near its other end before d1's "yes" counts: "works", "job" or "joined" for a job, "my sister" for
 * a sister, "recommended" or "worth a visit" for a recommendation.
 *
 * d1 answers each fact the ontology allows between two things a message names, and on Maya's notes and documents it said
 * yes to facts nothing in the words supports: a letterhead ("Sussex Pathology", "Octopus Energy") became the user's
 * employer, a lab result ("Sodium | 139 | mmol/L") something the user owns, "Messaged Tom that I'd be offline" made the
 * user Tom's parent because the same note said "Mum" further on. So the cue is looked for only in the words around the
 * fact's other end, within its sentence (a line of a document); the other end's own name doesn't count ("pedal works" is
 * no job), except a family word in a name ("Aunt Carol"). A family word owned by someone else ("his sister Rosa") isn't
 * the user's family.
 *
 * A fact whose other end isn't written in the message isn't supported by it. Only the types below are checked; every
 * other type is as d1 said. Limits: a cue word near the name is enough, whatever
 * it says ("Tom's colleague" is a job word near Tom); and a fact the message only implies ("she's at Oakwood now") is
 * lost when its type is checked and no cue is near.
 */
object FactCues {
    private const val FAMILY = "mum|mom|mother|dad|father|parents?|sons?|daughters?|child|children|kids?|baby|sisters?|brothers?|" +
        "siblings?|twin|aunt|auntie|uncle|cousin|niece|nephew|gran|granny|grandma|grandad|grandpa|grandmother|grandfather|" +
        "family|relatives?|in-laws?|wife|husband|partner|girlfriend|boyfriend|married|fianc[eé]e?|spouse"

    private fun words(alternatives: String) = Regex("\\b(?:$alternatives)\\b", RegexOption.IGNORE_CASE)

    /** The fact types checked, each with the words one of which must be near its other end. */
    val CUES: Map<String, Regex> = mapOf(
        "PARENT_OF" to words("mum|mom|mother|dad|father|parents?|sons?|daughters?|child|children|kids?|baby"),
        "SIBLING_OF" to words("sisters?|brothers?|siblings?|twin"),
        "PARTNER_OF" to words("wife|husband|partner|girlfriend|boyfriend|married|fianc[eé]e?|spouse"),
        "RELATIVE_OF" to words(FAMILY),
        "MANAGES" to words("manages?|managed|managing|manager|boss|reports? to|line manager|team"),
        "EMPLOYED_BY" to words("work|works|worked|working|job|jobs|employ\\w*|hired|colleagues?|boss|office|studio|contracts?|" +
            "freelance\\w*|clients?|team|joined|joining|role|position|career|shifts?|redundan\\w*|promot\\w*|intern\\w*|salary|" +
            "staff|quit|resign\\w*|start(?:s|ed)? at|lead|leading"),
        "MEMBER_OF" to words("member\\w*|join|joined|joining|registered|signed up|enrolled|schools?|class|students?|pupils?|" +
            "club|team|union|society|church|congregation|gym|volunteer\\w*|plays for|goes to"),
        "WORKS_IN" to words("work|works|worked|working|job|jobs|career|industry|field|sector|department|team|role"),
        "LIKES" to words("like|likes|liked|love|loves|loved|enjoy\\w*|fond|adore\\w*|fan|favou?rite|best friend|funny|kind|lovely|" +
            "great|nice|brilliant|organised"),
        "DISLIKES" to words("dislike\\w*|hate|hates|hated|can't stand|cannot stand|don't like|doesn't like|not a fan|anymore|annoy\\w*"),
        "RESIDES_AT" to words("live|lives|lived|living|moved|moving|move|home|flat|house|address|stay|stays|staying|rent\\w*|" +
            "based|number|neighbou?r|next door|road|street|rise|lane|avenue|terrace|close|crescent|gardens|square|way|drive|place"),
        "PARTNER_WITH" to words("partner\\w*|together with|working with|collaborat\\w*|joint|teamed up"),
        "SUBSIDIARY_OF" to words("part of|owned by|subsidiar\\w*|division|branch of|belongs to"),
        "INVOLVED" to words("involv\\w*|includ\\w*|featur\\w*|consist\\w*|made up of"),
        "RECOMMENDED" to words("recommend\\w*|suggest\\w*|tips?|advice|advis\\w*|swears? by|should try|must try|told me to|" +
            "worth|rav(?:e|ed|ing) about"),
        "GAVE" to words("gave|give|gives|giving|given|donat\\w*|lent|lend|lends|gift\\w*|handed|sent"),
        "WANTS_TO_BE" to words("want(?:s|ed)? to be|become|becoming|dream\\w*|aspir\\w*|hope to be|would love to be|" +
            "training to be|studying to be"),
        "OWNS" to words("my|mine|our|own|owns|owned|bought|buy|got|have|has|had|kept|keep|gave|given"),
        "USES" to words("use|uses|used|using|take|takes|took|taking|my|our"),
        "BOOKED" to words("book|books|booked|booking|reserv\\w*|tickets?|tables?|flights?|appointment"),
        "INTERESTED_IN" to words("interest\\w*|into|love|loves|loved|loving|like|likes|liked|enjoy\\w*|fan|keen|curious|" +
            "fascinat\\w*|reading|read|learn\\w*|hobby|passion\\w*|obsess\\w*|want|wants|wanted"),
        "VISITED" to words("visit\\w*|went|been|trip|travel\\w*|stayed|holiday|walk|walked|toured|saw"),
        "PLANS_TO_VISIT" to words("plan\\w*|want(?:s|ed)? to (?:go|visit|see)|going to|will|next|trip|holiday|hope to|" +
            "thinking of|booked|visit"),
    )

    // Someone else's job title says where they work ("Dr. Patel at Northgate Surgery is my GP"); never where the user
    // does (a letter's "Consultant Neurologist, Fernhill Neurology Clinic" isn't the user's job).
    private val OCCUPATION = words("doctor|gp|nurse|dentist|consultant|surgeon|neurologist|pharmacist|physio\\w*|therapist|" +
        "midwife|vet|teacher|lecturer|professor|engineer|designer|developer|manager|receptionist|lawyer|solicitor|" +
        "accountant|chef|barista|waiter|waitress|driver|cleaner|landlord|landlady|agent")
    private val KIN = setOf("PARENT_OF", "SIBLING_OF", "PARTNER_OF", "RELATIVE_OF")
    // A family word someone else owns: "his sister", "her mum", "Daniel's cousin" (not "my sister", not "Aunt Carol").
    // A word between them may be anything but "my" or "our" ("Mum's younger sister", not "that's my sister"); "it's",
    // "that's" and the like aren't possessives.
    private val OWNED = Regex("\\b(?:[Hh]is|[Hh]er|[Tt]heir|(?!(?:It|it|That|that|He|he|She|she|There|there|What|what|Here|here|Who|who|Let|let)['’]s)" +
        "[\\p{L}]+['’]s)\\s+(?:(?![Mm]y\\b|[Oo]ur\\b)\\w+\\s+)?$")
    private const val RADIUS = 8
    private const val WIDE_RADIUS = 20
    private val WIDE = setOf("LIKES", "DISLIKES")
    private val BOUNDARY = Regex("[!?;\\n]|(?<!\\b(?:Dr|Mr|Mrs|Ms|Miss|Prof|St|[A-Z]))\\.")

    /**
     * True when [text] has a cue for the fact ([source], [type], [target]) near its other end, or [type] isn't checked.
     *
     * @param text The message the fact was learned from, e.g. a note's part or a document's text.
     * @param source The fact's subject, "user" for the user.
     * @param target The fact's object, e.g. "Sussex Pathology".
     */
    fun supports(text: String, source: String, type: String, target: String): Boolean {
        val cue = CUES[type] ?: return true
        val ends = listOf(source, target).filter { !it.equals("user", ignoreCase = true) }
        if (ends.isEmpty()) return true
        // Near either named end. A fact whose other end the message doesn't write has nothing in it to support it
        // ("Cancelled the gym." doesn't say the user works at pedal works).
        // Liking is often said further on ("Priya and I are going to take it together… living with my best friend").
        val windows = ends.mapNotNull { window(text, it, ownName = type in KIN, radius = if (type in WIDE) WIDE_RADIUS else RADIUS) }
        if (windows.isEmpty()) return false
        val withUser = ends.size < 2
        if (type in setOf("EMPLOYED_BY", "MEMBER_OF") && !source.equals("user", ignoreCase = true) && windows.any { OCCUPATION.containsMatchIn(it) }) return true
        return windows.any { w -> cue.findAll(w).any { m -> !(type in KIN && withUser && OWNED.containsMatchIn(w.substring(0, m.range.first))) } }
    }

    /**
     * The words around the first mention of [name] in [text], within its sentence or line, [RADIUS] words each side.
     * Without [ownName] the name itself is left out (so "pedal works" gives no "works").
     *
     * @return Null when [text] doesn't write [name] or a word of it longer than three letters.
     */
    internal fun window(text: String, name: String, ownName: Boolean = false, radius: Int = RADIUS): String? {
        val low = text.lowercase()
        val found = (listOf(name) + name.split(' ').filter { it.length > 3 }).firstNotNullOfOrNull { w ->
            Regex("(?<![\\p{L}])" + Regex.escape(w.lowercase()) + "(?![\\p{L}])").find(low)
        } ?: return null
        // The sentence or line around it ("Sussex Pathology" is a line of its own in a lab report); a dot after a title
        // or an initial doesn't end one ("Dentist: Dr L. Mensah").
        val start = BOUNDARY.findAll(text.substring(0, found.range.first)).lastOrNull()?.range?.last?.plus(1) ?: 0
        val end = BOUNDARY.find(text, found.range.last + 1)?.range?.first ?: text.length
        // Words, not dashes: "Daniel joined us — he's a sound engineer, really funny" is eight words from Daniel to "funny".
        fun words(t: String) = t.split(Regex("\\s+")).filter { w -> w.any { it.isLetterOrDigit() } }
        val before = words(text.substring(start, found.range.first)).takeLast(radius)
        val after = words(text.substring(found.range.last + 1, end)).take(radius)
        val own = if (ownName) listOf(text.substring(found.range)) else emptyList()
        return (before + own + after).joinToString(" ")
    }
}
