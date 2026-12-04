package app.brain2.agent.loop

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Think ahead: Brain2 looks at each new thing the user adds (a reminder, an appointment in a document, a note about
 * something coming up) and asks itself whether there is one thing they'll probably need to do or know before it that
 * nobody wrote down, like fasting before a blood test (agent-v2.md §3.9).
 *
 * The principle: **noticing is the model's to do on its own; acting needs the user's tap.** The model decides by
 * itself whether anything is worth saying (most of the time nothing is); what it says is a question, and the only
 * thing it can offer is a reminder the user confirms in Ask.
 *
 * These are the plain parts, tested on the JVM: which items to think about, the instruction the model gets, and
 * reading its answer. [LoopRunner] seals the instruction (names become tokens), sends it to the cloud model (the user's Fireworks model,
 * Hydrogen by default) and records it in the ledger.
 */
object ThinkAhead {
    /**
     * One thing to think about. [key] is stable for the item; [at] is when it happens, if known; [health] is true for a
     * health item (a health word, or a medical document or prescription), whose title the look-ahead never sends.
     */
    data class Item(val key: String, val what: String, val at: LocalDateTime?, val describe: String, val health: Boolean = false)

    /** What the model said: a [question] and [why], or nothing ([say] false); optionally a reminder to offer. */
    data class Thought(val say: Boolean, val question: String = "", val why: String = "", val remindTitle: String? = null,
                       val remindAt: LocalDateTime? = null)

    /** How far ahead an item may be and still be thought about. */
    const val DAYS_AHEAD = 30L
    /** The most items one plan sends to think about (each is one cloud request). */
    const val MAX_PER_PLAN = 5

    private val WHEN = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy 'at' HH:mm", Locale.UK)

    /** A reminder (an open to-do with a time). */
    data class Todo(val id: Long, val text: String, val dueAt: LocalDateTime?)
    /** An appointment a document mentions, with the start of the document's text. */
    data class DocAppointment(val noteId: Long, val what: String, val at: LocalDateTime, val type: String?, val title: String?, val text: String)
    /** A note the user wrote, and the future time it mentions (null if none). */
    data class Note(val id: Long, val text: String, val written: LocalDateTime, val mentions: LocalDateTime?)

    /**
     * Returns the items worth thinking about now: reminders and document appointments in the next [DAYS_AHEAD] days,
     * and notes from the last 3 days that mention a time ahead. Items already thought about, reminders Brain2 itself
     * suggested ([ownTitles]), and anything past are left out.
     *
     * @param thought Keys of items already thought about.
     * @param ownTitles Titles of reminders Think ahead offered (lower case), so Brain2 never thinks about its own suggestions.
     * @param limit The most items returned, e.g. [MAX_PER_PLAN].
     * @return At most [limit] items, soonest first. Empty if nothing new is ahead.
     */
    fun items(todos: List<Todo>, docs: List<DocAppointment>, notes: List<Note>, now: LocalDateTime,
              thought: Set<String>, ownTitles: Set<String>, limit: Int = MAX_PER_PLAN): List<Item> {
        val until = now.plusDays(DAYS_AHEAD)
        fun ahead(t: LocalDateTime?) = t != null && t.isAfter(now) && t.isBefore(until)
        val fromTodos = todos.filter { ahead(it.dueAt) && it.text.trim().lowercase() !in ownTitles }.map { t ->
            Item("todo:${t.id}:${t.dueAt}", t.text.trim(), t.dueAt, "A reminder they set: \"${t.text.trim()}\", on ${t.dueAt!!.format(WHEN)}.",
                app.brain2.core.privacy.HealthWords.matches(t.text))
        }
        val fromDocs = docs.filter { ahead(it.at) }.map { d ->
            Item("appt:${d.noteId}:${d.at}", d.what, d.at,
                "An appointment in a document they kept (${d.type ?: "document"}${d.title?.let { ", \"$it\"" } ?: ""}): \"${d.what}\" on ${d.at.format(WHEN)}. " +
                    "The document says:\n\"\"\"\n${d.text.trim().take(DOC_CHARS)}\n\"\"\"",
                app.brain2.core.privacy.HealthWords.matches(d.what + "\n" + d.text, d.type))
        }
        val fromNotes = notes.filter { ahead(it.mentions) && it.written.isAfter(now.minusDays(3)) }.map { n ->
            Item("note:${n.id}:${n.text.hashCode()}", n.text.trim().take(60), n.mentions,
                "A note they wrote on ${n.written.format(WHEN)}:\n\"\"\"\n${n.text.trim().take(NOTE_CHARS)}\n\"\"\"",
                app.brain2.core.privacy.HealthWords.matches(n.text))
        }
        return (fromTodos + fromDocs + fromNotes).filter { it.key !in thought }.distinctBy { it.key }
            .sortedBy { it.at }.take(limit)
    }

    private const val DOC_CHARS = 900
    private const val NOTE_CHARS = 700

    /**
     * Returns the instruction for the model about [item], at [now]: [rules] followed by [question]. For one plain
     * request; the agent with memory takes the two apart. The caller seals it before it leaves the phone.
     */
    fun prompt(item: Item, now: LocalDateTime): String = rules() + "\n\n" + question(item, now)

    /** What the model must do and how to answer: the same for every item. */
    fun rules(): String = """
        You help one person get ready for what's coming. The user's message is one thing they just added to their assistant.

        Decide whether there is just one thing they will probably need to do or know before it that is easy to forget and that
        the item does not already say. For example: a blood test may need fasting; a flight needs a valid passport and
        online check-in; a birthday needs a present; an exam needs ID; a dinner booking may need confirming.

        Rules:
        - Most things need nothing. If there's nothing useful and non-obvious, or the item already covers it, say nothing.
        - Ask, don't tell: one short question to them (at most 25 words), e.g. "Did the clinic say to fast before it?".
          Put the reason, with what memory shows, in "why". No medical, legal or financial advice beyond asking.
        - Words in square brackets like [PERSON_1] are names hidden for privacy: don't guess who they are. In your
          question, say it in plain words ("the blood test", "the clinic", "your friend") rather than repeating them.
        - If a reminder would help, give a short title for it and a time before the item, after now.

        Answer with JSON only:
        {"say": true or false, "question": "...", "why": "one short sentence", "remind_title": "..." or null,
         "remind_at": "YYYY-MM-DDTHH:MM" or null}
    """.trimIndent()

    /**
     * Returns the short message about [item] itself: what it is, when, and now. It is also what memory is searched with
     * before the model thinks, so it names only the item.
     */
    fun question(item: Item, now: LocalDateTime): String =
        // No time zone: "Europe/London" would be hidden as two names, and the time is the phone's own anyway.
        "Now: ${now.format(WHEN)}.\nThe thing: ${item.describe}\nWhat, if anything, should they do or know before it?"

    /** Returns true if [item] is about health ([Item.health], or a health word in its title). */
    fun isHealth(item: Item): Boolean = item.health || app.brain2.core.privacy.HealthWords.matches(item.what)

    private val LABEL = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.UK)

    /** Returns [at] as a date that stays right whenever it is read, e.g. "Tue 1 Dec, 10:00 am". */
    fun whenLabel(at: LocalDateTime): String = at.format(LABEL).replace("AM", "am").replace("PM", "pm")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Cut at a word, with "…", if a model writes far more than asked.
    private fun clip(s: String, max: Int) = if (s.length <= max) s else s.take(max).substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
    private val TOKEN = Regex("\\[[A-Z]+_\\d+]")

    /**
     * Returns the hidden-name tokens in [answer] that weren't in what was [sent], e.g. "[ORG_9]". Brain2 drops a question
     * that has one rather than guess which name it means. Empty if every token was sent.
     */
    fun unknownTokens(answer: String, sent: String): Set<String> =
        TOKEN.findAll(answer).map { it.value }.filter { it !in sent }.toSet()

    /**
     * Reads the model's answer about [item].
     *
     * @return The thought; [Thought.say] false for "nothing", for an empty question, or for an answer that isn't JSON.
     *   A reminder time that isn't after [now] and before the item is dropped (the question stays).
     */
    fun parse(text: String, item: Item, now: LocalDateTime): Thought {
        val body = text.substringAfter('{', "").substringBeforeLast('}', "").let { if (it.isBlank()) return Thought(false) else "{$it}" }
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return Thought(false)
        fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        val say = (o["say"] as? JsonPrimitive)?.booleanOrNull ?: false
        val question = s("question")
        if (!say || question == null) return Thought(false)
        val at = s("remind_at")?.let { runCatching { LocalDateTime.parse(it.take(16)) }.getOrNull() }
            ?.takeIf { it.isAfter(now) && (item.at == null || it.isBefore(item.at)) }
        val title = s("remind_title")?.take(80)
        return Thought(true, clip(question, 300), clip(s("why").orEmpty(), 300), title.takeIf { at != null }, at.takeIf { title != null })
    }

    /**
     * Returns the instruction for the evening look-ahead: tomorrow's [items], where the user lives ([home], if memory
     * knows), and the format to answer in. Sent to the cloud model with a web search (off today); the caller seals it, with
     * places left readable so the search can use them.
     */
    fun lookPrompt(items: List<Item>, home: String?, now: LocalDateTime): String = buildString {
        appendLine("You help one person get ready for tomorrow. It is ${now.format(WHEN)}, their local time.")
        appendLine("Tomorrow they have:")
        items.forEach { appendLine("- ${it.what}" + (it.at?.let { a -> " at ${a.toLocalTime()}" } ?: "")) }
        home?.let { appendLine("They live in $it.") }
        appendLine()
        appendLine("""
            Search Google for today's information that could change these plans: the weather where they will be, travel
            disruption (strikes, cancellations, closures, roadworks), or anything else that happened today. If there is
            just one thing worth knowing tonight, answer in exactly this form:
            SAY: <one sentence, at most 25 words>
            WHY: <one short sentence, naming the source>
            Otherwise answer exactly: NOTHING
            Words in square brackets like [PERSON_1] are names hidden for privacy: don't guess who they are.
        """.trimIndent())
    }

    /**
     * Returns which of [items] the look-ahead's finding [say] is about: the one whose words it mentions, e.g. "Walk on the
     * Downs" for "…your walk on the Downs". Null if it names none of them.
     */
    fun aboutWhich(items: List<Item>, say: String): String? {
        val said = say.lowercase()
        return items.map { it.what }.firstOrNull { w -> w.lowercase() in said }
            ?: items.map { it.what }.maxByOrNull { w -> w.lowercase().split(' ').count { it.length >= 4 && it in said } }
                ?.takeIf { w -> w.lowercase().split(' ').any { it.length >= 4 && it in said } }
    }

    /** What the look-ahead found: [say] (one sentence) and [why]. */
    data class Found(val say: String, val why: String)

    /**
     * Reads the look-ahead's answer.
     *
     * @return The finding; null for "NOTHING", for an empty SAY, or for an answer not in the form asked.
     */
    fun parseLook(text: String): Found? {
        val t = text.trim()
        if (t.isEmpty() || t.uppercase().startsWith("NOTHING")) return null
        val say = Regex("(?im)^[ \\t]*SAY:[ \\t]*(.+)$").find(t)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val why = Regex("(?im)^[ \\t]*WHY:[ \\t]*(.+)$").find(t)?.groupValues?.get(1)?.trim().orEmpty()
        return Found(clip(say, 300), clip(why, 300))
    }

    // "…before my flight to Lisbon", "prepare me for the dentist", "what do I need for Friday's dinner".
    private val BEFORE = Regex("(?i)\\b(?:before|ahead of|prepare me for|get me ready for|ready for|need for|bring for|pack for|sort out for)\\s+" +
        "(?:my |the |our |this |that )?([^?.!]+)")
    private val NEED = Regex("(?i)\\b(?:should|need|must|have to|sort|prepare|ready|know|bring|pack|check|remember|anything|forget)\\b")
    private val TOMORROW = Regex("(?i)\\b(?:anything|what|is there)\\b.*\\b(?:know|should|need|sort|prepare|ready|bring|check|look out|watch out)\\b.*\\btomorrow\\b|\\blook ahead\\b")
    private val STOP = setOf("the", "and", "for", "with", "my", "our", "this", "that", "trip", "next", "on", "at", "in", "to")

    /**
     * Returns what a question asks to get ready for, e.g. "flight to Lisbon" for "Is there anything I should sort out
     * before my flight to Lisbon?"; null if it doesn't ask that (or asks about tomorrow as a whole, see [asksTomorrow]).
     */
    fun asksBefore(question: String): String? {
        if (!NEED.containsMatchIn(question)) return null
        val what = BEFORE.find(question)?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!', ' ') ?: return null
        return what.takeIf { it.isNotBlank() && !it.equals("tomorrow", ignoreCase = true) && it.length <= 80 }
    }

    /** Returns true for a question about getting ready for tomorrow, e.g. "Anything I should know before tomorrow?". */
    fun asksTomorrow(question: String): Boolean = TOMORROW.containsMatchIn(question)

    /**
     * Returns the item [phrase] names: the one sharing the most words with it (or containing it), soonest first on a
     * tie; null if none shares a word, e.g. "flight to Lisbon" → the reminder "Flight to Lisbon".
     */
    fun match(phrase: String, items: List<Item>): Item? {
        fun words(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in STOP }.toSet()
        val want = words(phrase)
        val p = phrase.lowercase()
        return items.map { it to (if (it.what.lowercase() in p || p in it.what.lowercase()) 100 else (words(it.what) intersect want).size) }
            .filter { it.second > 0 }.sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenBy { it.first.at ?: LocalDateTime.MAX })
            .firstOrNull()?.first
    }

    // ---- Connect the dots (agent-v2.md §3.10): small pieces from different days, put together into one guess. ----

    /** One piece the model connected: [when] it was said, e.g. "Monday 23 November", and [what], to the user. */
    data class Piece(val `when`: String, val what: String)

    /** What connecting found: one gentle [question], the [pieces] it rests on, and [why]; or nothing ([say] false). */
    data class Insight(val say: Boolean, val question: String = "", val pieces: List<Piece> = emptyList(), val why: String = "")

    /** Notes that are Brain2's record of an earlier answer start with this, so they're never connected again as new. */
    const val ANSWER_MARK = "Brain2 asked me"

    /**
     * Returns the agent's instructions for connecting a new piece with what memory holds: look for other pieces from
     * different days, and if together they suggest something unsaid, ask one gentle question naming each piece and its
     * date. Never about health, sexuality, religion, politics or other people's private lives; usually nothing.
     */
    fun connectRules(): String = """
        You are a thoughtful friend who knows this person only through the small things they tell their assistant. The
        user's message is one new thing they just wrote or saved.

        Search memory (with all_sessions set to true) for other things they said or saved before, on other days, that
        connect with it: the same goal, worry, plan, change or person. If two or more pieces from different days
        together suggest something they may be thinking about, planning or struggling with that they haven't said
        outright, ask them one gentle question about it. It is a guess: ask, don't assert.

        Rules:
        - Most new things connect to nothing worth asking. Then say nothing.
        - Use only what memory shows. Name each piece with the day it was said or saved, and include every piece that
          belongs (up to five), so the guess is as specific as they allow: what kind, what for, why now.
        - Questions you asked before are listed in the user's message, each with its state. If one is still waiting
          (they haven't seen it) and the new piece adds to it, ask the fuller, more specific question: it replaces the
          waiting one. Don't repeat a question they answered or put off, unless the new piece changes the picture.
        - Never guess about health, sexuality, religion, politics or anyone else's private life. No advice.
        - If memory shows they already answered a question like this ("Brain2 asked me ..."), say nothing.
        - Words in square brackets like [PERSON_1] are names hidden for privacy: don't guess who they are; prefer plain words.
        - Write the question and each piece to them ("you"), in plain words, the question at most 25 words.

        Answer with JSON only:
        {"say": true or false, "question": "...", "pieces": [{"when": "Monday 23 November", "what": "you said you want to start a business"}],
         "why": "one short sentence"}
    """.trimIndent()

    /**
     * Returns the short message about the new [text], written on [written], with the questions already [asked] recently
     * (so the same isn't asked twice). Memory is searched with it before the model thinks.
     */
    fun connectQuestion(text: String, written: LocalDateTime, now: LocalDateTime, asked: List<String> = emptyList()): String =
        "Today is ${now.format(DAY_ONLY)}.\nThe new thing, from ${written.format(DAY_ONLY)}:\n\"\"\"\n${text.trim().take(NOTE_CHARS)}\n\"\"\"\n" +
            (if (asked.isEmpty()) "" else "Questions you already asked recently:\n" + asked.take(5).joinToString("\n") { "- $it" } + "\n") +
            "Does it connect with anything else they've told you?"

    private val DAY_ONLY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)

    /**
     * Reads the connecting answer.
     *
     * @return The insight; [Insight.say] false for "nothing", for an answer that isn't JSON, or when it rests on fewer
     *   than two pieces from different days (then it isn't connecting anything).
     */
    fun parseConnect(text: String): Insight {
        val body = text.substringAfter('{', "").substringBeforeLast('}', "").let { if (it.isBlank()) return Insight(false) else "{$it}" }
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return Insight(false)
        fun str(e: kotlinx.serialization.json.JsonElement?) = (e as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        if ((o["say"] as? JsonPrimitive)?.booleanOrNull != true) return Insight(false)
        val question = str(o["question"]) ?: return Insight(false)
        val pieces = (o["pieces"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .mapNotNull { pc -> val w = str(pc["when"]); val what = str(pc["what"]); if (w != null && what != null) Piece(clip(w, 40), clip(what, 140)) else null }
        if (pieces.size < 2 || pieces.map { it.`when`.lowercase() }.toSet().size < 2) return Insight(false)
        return Insight(true, clip(question, 300), pieces.take(5), clip(str(o["why"]).orEmpty(), 200))
    }

    /** Returns the note that keeps the user's answer, so memory learns it, e.g. "Brain2 asked me on 30 November: …". */
    fun answerNote(question: String, yes: Boolean, today: java.time.LocalDate): String =
        "$ANSWER_MARK on ${today.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK))}: “$question” I said ${if (yes) "yes" else "no"}."
}
