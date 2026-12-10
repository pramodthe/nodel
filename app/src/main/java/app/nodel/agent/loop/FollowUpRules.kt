package app.nodel.agent.loop

import app.nodel.plans.PlanText
import app.nodel.retrieval.AskEngine
import java.time.LocalDate

/**
 * Follow-ups that close loops, by rule: which of the user's promises and deadlines (Plans' records) and promises in
 * texts or emails they opened Nodel should ask about ("Did you send Tom the Leeds deck?"), on which day, and which a
 * later note or text already shows were done ("Paid Rosa my half of the holding deposit"). No model, so the check-in
 * loop can run it with Nodel closed (`bench/results/night/spike.md`).
 *
 * What is never asked about: what came from a document (a ticket's departure, a bill paid by direct debit), someone
 * else's promise, a question, a habit or resolution ("I'll walk to work instead", "need to stop saying yes"), something
 * too vague to finish ("I said I'd think about it"), and anything the user didn't say they would do. Two items about the
 * same thing ("I said I'd design the invitations" in April, "get the invitations done this week" in November) are asked
 * once. Limits: it reads words, not meaning: "sent the email" isn't seen to answer "Tom wanted an answer", and a done
 * note in other words than the promise's ("gave it back" for "return") is missed.
 */
object FollowUpRules {
    /** Where an item comes from. */
    enum class Kind { PROMISE, DEADLINE, MESSAGE }

    /**
     * One commitment.
     *
     * @property what What is to be done, as Plans words it, e.g. "send the Leeds deck"; for a message, its text.
     * @property by Who promised it: "me" (the user), someone's name, or "" (a deadline).
     * @property person Who it is for or to, e.g. "Tom"; "" if no one.
     * @property due The day it is due; null if none was said.
     * @property month True when only a month was said ("before her book club in October").
     * @property source The note or action it came from, e.g. "n10", "doc:…" for a document.
     * @property sentence The sentence it was read from.
     */
    data class Item(val id: String, val kind: Kind, val what: String, val by: String, val person: String, val due: LocalDate?,
                    val month: Boolean, val source: String, val written: LocalDate, val sentence: String)

    /**
     * Something the user wrote: a note's sentence, or a text or email they opened ("Aunt Carol: The money's sent"); or,
     * in [decide]'s `ticked`, a to-do they ticked off ([date] is the day they ticked it).
     */
    data class Said(val source: String, val date: LocalDate, val text: String)

    /** What to do about an item. */
    sealed interface Decision {
        /** Ask [question] on [on], at the loop's usual hour. */
        data class Ask(val on: LocalDate, val question: String) : Decision
        /** Done, as [text] (written on [date] in [source]) shows: no question. */
        data class Kept(val source: String, val date: LocalDate, val text: String) : Decision
        /** The same thing as [primary], which is decided for both. */
        data class Same(val primary: String) : Decision
        /** Never asked about, because [why]. */
        data class Skip(val why: String) : Decision
    }

    /**
     * The promise in a text or email the user opened, as an item; null when it holds none ("Thanks, but no").
     *
     * @param text The message, e.g. "I'll send the £50 by the 30th".
     */
    fun message(id: String, sentOn: LocalDate, person: String, text: String): Item? {
        val low = text.lowercase().replace('’', '\'')
        if (!OWN_MESSAGE.containsMatchIn(low)) return null
        val due = PlanText.items(text, sentOn).firstOrNull { it.on != null }
        return Item(id, Kind.MESSAGE, text, "me", person, due?.on, due?.month ?: false, id, sentOn, text)
    }

    /**
     * What to do about each of [items], given everything the user wrote ([said]).
     *
     * @param asOf The day the decision is for: what the user wrote up to then can show an item done, so a note written
     *     after the day Nodel would ask ("Finally finished The Overstory", 19 November, for a promise due in October)
     *     closes it too. Null decides each item as of the day Nodel would ask about it (what the benchmarks score).
     * @param ticked The to-dos the user ticked off, e.g. "Send Tom the Leeds deck" on 22 November: one about the same
     *     thing closes an item as a note saying it was done does. Empty by default.
     * @return For each item's id, its decision. Each group of items about the same thing has one Ask or Kept, on its
     *     primary (the one due first), and Same on the others.
     */
    fun decide(items: List<Item>, said: List<Said>, asOf: LocalDate? = null, ticked: List<Said> = emptyList()): Map<String, Decision> {
        val out = LinkedHashMap<String, Decision>()
        val open = ArrayList<Item>()
        for (item in items) {
            val why = skipWhy(item)
            if (why != null) out[item.id] = Decision.Skip(why) else open += item
        }
        for (group in groups(open)) {
            val primary = group.minWith(compareBy<Item>({ it.due == null }, { it.due }, { it.written }))
            group.filter { it !== primary }.forEach { out[it.id] = Decision.Same(primary.id) }
            val on = askOn(primary)
            val until = asOf?.plusDays(1) ?: on
            out[primary.id] = keptBy(group, said, until) ?: tickedBy(group, ticked, until)
                ?: if (group.any(::isOwn)) Decision.Ask(on, question(primary.takeIf { verb(it) != null }
                    ?: group.firstOrNull { verb(it) != null && isOwn(it) } ?: primary))
                else Decision.Skip("not said to be the user's to do")
        }
        return items.associate { it.id to out.getValue(it.id) }
    }

    /**
     * An outcome Nodel already keeps whose sentence is no longer in its note: the note was edited, or the sentence
     * removed. [kind] and [source] are its item's.
     */
    data class Prior(val key: String, val source: String, val kind: Kind, val sentence: String)

    /**
     * Which earlier outcome each new item continues after its note was edited, so an answer (or the questions already
     * asked) carries over and Nodel doesn't ask again about a sentence only reworded ("I promised I'd send it Sunday
     * night" → "I promised I'd send it on Sunday evening").
     *
     * An item continues a prior one from the same note, of the same kind, when most of the shorter sentence's words
     * (their forms) are in the other: 60% or more. Each is matched once, the closest pairs first.
     *
     * @param gone Outcomes whose sentence left their note.
     * @param fresh Items that have no outcome yet.
     * @return For each item that continues one, its id and the prior's key. Empty if none does.
     */
    fun carried(gone: List<Prior>, fresh: List<Item>): Map<String, String> {
        val pairs = fresh.flatMap { item ->
            gone.filter { it.source == item.source && it.kind == item.kind }.map { p -> Triple(item.id, p.key, overlap(item.sentence, p.sentence)) }
        }.filter { it.third >= CARRY }.sortedByDescending { it.third }
        val out = LinkedHashMap<String, String>()
        for ((id, key, _) in pairs) if (id !in out && key !in out.values) out[id] = key
        return out
    }

    private fun overlap(a: String, b: String): Double {
        val x = AskEngine.stems(a); val y = AskEngine.stems(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return (x intersect y).size.toDouble() / minOf(x.size, y.size)
    }

    private const val CARRY = 0.6

    /** The day to ask about [item]: the day after it was due (after the month, for a month), or a week after it was written. */
    fun askOn(item: Item): LocalDate = when {
        item.due == null -> item.written.plusDays(UNDATED_WAIT_DAYS)
        item.month || monthOnly(item.due, item.sentence) -> item.due.withDayOfMonth(1).plusMonths(1)
        else -> item.due.plusDays(1)
    }

    // Plans keeps "only a month was said" on events, not on promises: a due date on the 1st whose sentence names no
    // first ("before her book club in October") is the month.
    private fun monthOnly(due: LocalDate, sentence: String): Boolean =
        due.dayOfMonth == 1 && !Regex("\\b(?:1st|first|1)\\b", RegexOption.IGNORE_CASE).containsMatchIn(sentence)

    /** The question for [item], e.g. "Did you send the Leeds deck to Tom?". */
    fun question(item: Item): String {
        val person = item.person.trim()
        var task = if (item.kind == Kind.MESSAGE) OWN_MESSAGE.split(item.what.replace('’', '\''), 2).getOrElse(1) { item.what } else item.what
        task = task.replace(TIME_WORDS, "").trim().trimEnd('.', '!', ',', ' ').replace(MODAL_LEAD, "")
        if (person.isNotEmpty()) {
            // "her copy" is the person's copy; "pay her back" pays the person back. "You" is the person only in the
            // user's own text ("I'll pay you back"); in Plans' words it is the user ("before you say anything").
            val them = if (item.kind == Kind.MESSAGE) "you|him|her|them" else "him|her"
            task = task.replace(Regex("\\b(?:her|his|their)\\b(?!\\s+(?:back|up|down|on|off|in|out|about|to|for|with)\\b)(?=\\s+[a-z])", RegexOption.IGNORE_CASE), "$person's")
                .replace(Regex("\\b(?:$them)\\b", RegexOption.IGNORE_CASE), person)
        }
        val verb = Regex("^[a-z]+").find(task.lowercase())?.value
        if (person.isNotEmpty() && item.kind != Kind.DEADLINE && !task.contains(person, ignoreCase = true)) {
            if (verb in PERSON_VERBS) task = task.replaceFirst(Regex("^\\S+"), "$0 $person")
            else if (verb in TO_VERBS) task = "$task to $person"
        }
        return "Did you ${task.replaceFirstChar { it.lowercase() }}?"
    }

    // ---- what is never asked about

    private fun skipWhy(item: Item): String? {
        val what = item.what.lowercase().replace('’', '\'').trim()
        val sentence = item.sentence.lowercase().replace('’', '\'')
        return when {
            item.source.startsWith("doc:") -> "from a document"
            item.kind == Kind.PROMISE && item.by !in setOf("me", "") -> "someone else's promise"
            what.endsWith("?") -> "a question"
            DONE_IN_SENTENCE.containsMatchIn(sentence) -> null   // decided as kept below
            HABIT.containsMatchIn(what) || HABIT_SENTENCE.containsMatchIn(sentence) -> "a habit or resolution"
            VAGUE.containsMatchIn(what) -> "too vague to be done"
            else -> null
        }
    }

    // The user's own: they said they'd do it ("I promised I'd", "need to", "told Tom I'd"), or it's in their message.
    private fun isOwn(item: Item): Boolean =
        item.kind == Kind.MESSAGE || OWN.containsMatchIn(item.sentence.lowercase().replace('’', '\''))

    // ---- the same thing

    // Items about the same thing, joined only while every verb in a group agrees: a deadline that names no verb ("Tom
    // asked for the Leeds deck") mustn't join "send the Leeds deck" to "review the Leeds case study".
    private fun groups(items: List<Item>): List<List<Item>> {
        val parent = IntArray(items.size) { it }
        val verbs = Array(items.size) { i -> setOfNotNull(verb(items[i])?.takeIf { it != "get" }) }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) x = parent[x]; return x }
        // The closest pairs first: one sentence, then the most words in common ("Tom asked for the Leeds deck" goes with
        // "send the Leeds deck" from its own sentence, not with "review the Leeds case study").
        val pairs = items.indices.flatMap { i -> (i + 1 until items.size).map { j -> i to j } }.filter { (i, j) -> same(items[i], items[j]) }
            .sortedByDescending { (i, j) -> (if (items[i].sentence == items[j].sentence) 100 else 0) + (topic(items[i]) intersect topic(items[j])).size }
        for ((i, j) in pairs) {
            val a = find(i); val b = find(j)
            if (a == b || (verbs[a] + verbs[b]).size > 1) continue
            parent[a] = b; verbs[b] = verbs[a] + verbs[b]
        }
        return items.indices.groupBy(::find).values.map { g -> g.map { items[it] } }
    }

    private fun same(a: Item, b: Item): Boolean {
        val va = verb(a); val vb = verb(b)
        if (va != null && vb != null && va != vb && va != "get" && vb != "get") return false
        val pa = personKey(a.person); val pb = personKey(b.person)
        val people = if (pa.isEmpty() || pb.isEmpty()) a.sentence == b.sentence else pa == pb
        if (!people) return false
        return (topic(a) intersect topic(b)).isNotEmpty() || (a.due != null && a.due == b.due)
    }

    // The verb of what is to be done ("send the Leeds deck" → send); null for a deadline that names none.
    private fun verb(item: Item): String? {
        val text = if (item.kind == Kind.MESSAGE) OWN_MESSAGE.split(item.what.lowercase().replace('’', '\''), 2).getOrElse(1) { "" } else item.what.lowercase()
        return Regex("[a-z]+").findAll(text).map { it.value }.firstOrNull { it in DONE }?.let { if (it == "owe") "pay" else it }
    }

    // What an item is about: its words' forms, without its people, its verb and words every promise has.
    private fun topic(item: Item): Set<String> = AskEngine.stems(item.what) - AskEngine.stems(item.person) - GENERIC -
        setOfNotNull(verb(item)?.let { AskEngine.stems(it).firstOrNull() }) + amounts(item.what)

    // A person as a short key: "Pri" and "Priya" are one; "the surgery" is "sur".
    private fun personKey(person: String): String =
        person.lowercase().trim().removePrefix("the ").removePrefix("my ").replace(Regex("[^a-z]"), "").take(3)

    private fun amounts(text: String): Set<String> = Regex("£\\s?([\\d,]+(?:\\.\\d+)?)").findAll(text).map { "£" + it.groupValues[1].replace(",", "") }.toSet()

    // ---- done already

    // Done when a later note or text says so in the first person ("Paid Rosa my half of the holding deposit", "The
    // money's sent") about the same thing, before the day Nodel would ask; or when the item's own sentence says it was
    // done ("Called Daniel about the flat like I said I would").
    // [until]: what was written before this day counts.
    private fun keptBy(group: List<Item>, said: List<Said>, until: LocalDate): Decision.Kept? {
        group.firstOrNull { DONE_IN_SENTENCE.containsMatchIn(it.sentence.lowercase()) }?.let { return Decision.Kept(it.source, it.written, it.sentence) }
        val from = group.minOf { it.written }
        val verbs = group.mapNotNull(::verb).distinct()
        val own = verbs.mapNotNull { DONE[it] }
        val done = if (verbs.isEmpty() || group.any { verb(it) == null }) own + ANY_DONE else own
        val keys = group.flatMap(::topic).toSet()
        val people = group.map { personKey(it.person) }.filter { it.length == 3 }.toSet()
        val personVerb = verbs.any { it in PERSON_VERBS }
        val amounts = group.flatMap { amounts(it.what) }.toSet()
        return said.filter { s -> s.date >= from && s.date < until && group.none { it.sentence == s.text } }
            .firstOrNull { s ->
                val low = s.text.lowercase().replace('’', '\'')
                if (done.none { firstPerson(it, low) }) return@firstOrNull false
                val shared = (AskEngine.stems(s.text) + amounts(s.text)) intersect keys
                val named = people.any { p -> Regex("\\b$p").containsMatchIn(low) }
                // "rang mum about leeds" did "talk to Mum": for a verb whose object is the person, the name is enough. The
                // promise's own verb done and one word in common is too ("Booked the table…" for "book a table…").
                shared.size >= 2 || (named && (personVerb || shared.isNotEmpty())) ||
                    (shared.isNotEmpty() && (amounts intersect amounts(s.text)).isNotEmpty()) ||
                    (shared.isNotEmpty() && own.any { firstPerson(it, low) })
            }?.let { Decision.Kept(it.source, it.date, it.text) }
    }

    // Done when the user ticked off a to-do about the same thing ("Send Tom the Leeds deck" for "send the Leeds deck to
    // Tom"), on or after the day the item was written and before [until]. A to-do says what, not that it was done, so it
    // is matched on its words: the item's own verb with one word of what it is about or its person ("Visit Mum"), or
    // two words of it. A to-do with another verb is another thing ("Send Mum a birthday card" isn't "visit Mum"), and an
    // item that lists several things ("tell the surgery, the bank and Harbour Mutual") needs all of them in the to-do.
    // A to-do with no verb ("Invitations for Mum's 60th") does for a job whose verb says little ("get … done").
    private fun tickedBy(group: List<Item>, ticked: List<Said>, until: LocalDate): Decision.Kept? {
        if (ticked.isEmpty()) return null
        val from = group.minOf { it.written }
        val verbs = group.mapNotNull(::verb).toSet()
        val keys = group.flatMap(::topic).toSet()
        val people = group.map { personKey(it.person) }.filter { it.length == 3 }.toSet()
        val lists = group.map { listed(it) }.filter { it.size > 1 }
        return ticked.filter { it.date >= from && it.date < until }.firstOrNull { t ->
            val low = t.text.lowercase().replace('’', '\'')
            val verb = Regex("[a-z]+").findAll(low).map { it.value }.firstOrNull { it in DONE }?.let { if (it == "owe") "pay" else it }
            if (verb != null && verbs.isNotEmpty() && verb !in verbs) return@firstOrNull false
            val words = AskEngine.stems(t.text)
            if (lists.any { parts -> parts.any { part -> (part intersect words).isEmpty() } }) return@firstOrNull false
            val shared = words intersect keys
            val named = people.any { p -> Regex("\\b$p").containsMatchIn(low) }
            val same = verb != null && verb in verbs
            // The group is one job: one of its items saying "get … done" is enough ("design the invitations" is in it too).
            val light = verb == null && (verbs.isEmpty() || verbs.any { it in LIGHT_VERBS })
            shared.size >= 2 || (shared.isNotEmpty() && (same || named || light)) || (same && named && keys.isEmpty())
        }?.let { Decision.Kept(it.source, it.date, it.text) }
    }

    // The things an item lists after its verb, each as its words' forms: "tell the surgery, the bank and Harbour Mutual"
    // → [surgery], [bank], [harbour, mutual]. One part when it lists nothing.
    private fun listed(item: Item): List<Set<String>> {
        val after = item.what.lowercase().let { w -> verb(item)?.let { v -> w.substringAfter(v, w) } ?: w }
        return after.split(Regex(",\\s*(?:and\\s+)?|\\s+and\\s+")).map { AskEngine.stems(it) - GENERIC }.filter { it.isNotEmpty() }
    }

    // A done word said by the user: at the start of a sentence or after "I", "and", "finally"…, or passive ("is sent").
    // "She paid for both" is someone else's doing.
    private fun firstPerson(done: Regex, low: String): Boolean = done.findAll(low).any { m ->
        val before = low.substring(0, m.range.first).trimEnd()
        val last = Regex("[a-z']+$").find(before)?.value
        before.isEmpty() || before.last() in ".!?,;:—-" || last in FIRST_PERSON_BEFORE || last?.endsWith("'s") == true
    }

    private const val UNDATED_WAIT_DAYS = 7L

    // Promise verb → words that show it was done.
    private val DONE: Map<String, Regex> = mapOf(
        "owe" to Regex("\\b(?:paid|repaid|settled)\\b"), "pay" to Regex("\\b(?:paid|repaid|settled)\\b"),
        "finish" to Regex("\\bfinished\\b"), "call" to Regex("\\b(?:called|rang|phoned|spoke to)\\b"), "ring" to Regex("\\b(?:rang|called|phoned)\\b"),
        "talk" to Regex("\\b(?:rang|called|phoned|talked|spoke|told)\\b"), "tell" to Regex("\\b(?:told|let \\w+ know|rang|emailed)\\b"),
        "send" to Regex("\\bsent\\b"), "return" to Regex("\\b(?:returned|gave (?:it |her |him )?back)\\b"), "give" to Regex("\\b(?:gave|given)\\b"),
        "visit" to Regex("\\b(?:visited|went to see|saw)\\b"), "book" to Regex("\\bbooked\\b"), "buy" to Regex("\\b(?:bought|got)\\b"),
        "write" to Regex("\\b(?:wrote|written)\\b"), "design" to Regex("\\bdesigned\\b"), "read" to Regex("\\b(?:read|finished)\\b"),
        "fix" to Regex("\\bfixed\\b"), "submit" to Regex("\\bsubmitted\\b"), "cancel" to Regex("\\bcancell?ed\\b"),
        "renew" to Regex("\\brenewed\\b"), "review" to Regex("\\breviewed\\b"), "measure" to Regex("\\bmeasured\\b"),
        "post" to Regex("\\bposted\\b"), "bring" to Regex("\\bbrought\\b"), "pick" to Regex("\\bpicked up\\b"),
        "get" to Regex("\\b(?:got|did|done|finished|sent)\\b"), "deliver" to Regex("\\b(?:delivered|sent)\\b"),
    )
    // For a deadline that names no verb ("£1,800 fixed fee, delivery end of June").
    // Verbs that say little about what was done ("get the invitations done").
    private val LIGHT_VERBS = setOf("get", "do", "sort")

    private val ANY_DONE = Regex("\\b(?:paid|sent|delivered|submitted|finished|booked|renewed|returned|posted|handed in)\\b")
    private val FIRST_PERSON_BEFORE = setOf("i", "i've", "we", "and", "finally", "just", "already", "also", "then", "so", "is", "was", "been", "were", "are")

    private val DONE_IN_SENTENCE = Regex("^[a-z]+ed\\b.*\\b(?:like|as) i said i (?:would|'d)\\b")
    private val OWN = Regex("\\b(?:i promised|promised (?:\\w+ )?(?:i'd|i would|to)|made me promise|i said i'd|i said i would|i'll|i will|" +
        "i need to|need to|i have to|i've got to|must|told (?:\\w+ )?i'd|i owe|owe|i said i would)\\b|\\bi'd\\b")
    private val OWN_MESSAGE = Regex("\\b(?:i'll|i will|i promise to|i promise i'll)\\b", RegexOption.IGNORE_CASE)
    private val HABIT = Regex("^(?:stop|keep|not |never |always )|\\binstead\\b|\\bevery\\b|\\bmyself\\b")
    private val HABIT_SENTENCE = Regex("\\bpromised myself\\b|\\bevery (?:day|night|week|morning|evening)\\b")
    private val VAGUE = Regex("^(?:think about|sleep on|consider|see how|see if|look into)\\b")
    private val MODAL_LEAD = Regex("^(?:(?:also|and|then|so) )?(?:(?:i|you) )?(?:must|need to|have to|'ll|will|would|should)\\s+|" +
        "^(?:told|promised) (?:\\w+ )?(?:you'd|i'd|you would|i would)\\s+", RegexOption.IGNORE_CASE)
    private val TIME_WORDS = Regex("\\s*\\b(?:by|on|before|at)? ?(?:the )?(?:next week|this week|tomorrow|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\\d{1,2}(?:st|nd|rd|th))\\b(?: night| morning)?", RegexOption.IGNORE_CASE)
    private val GENERIC = AskEngine.stems("need needs want wanted ask asked said promise promised done due get back next week thanks agreed " +
        "you your i'll i'd")
    // Verbs whose object is the person ("visit Mum", "pay Priya back"), not something given to them.
    private val PERSON_VERBS = setOf("visit", "call", "ring", "talk", "tell", "pay", "text", "email", "thank", "ask", "meet", "see")
    // Verbs that give something to the person ("send the Leeds deck to Tom"); for others the person is left out.
    private val TO_VERBS = setOf("send", "give", "return", "bring", "post", "deliver", "lend", "hand", "show")
}
