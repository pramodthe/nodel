package app.nodel.patterns

import app.nodel.genui.WeekRules
import app.nodel.history.HistoryRules
import java.time.LocalDate

/**
 * Patterns in the user's notes, by rules: a person, organisation or place that keeps coming up around something the
 * notes tell, such as a missed or late dose or feeling drained ("Halcyon comes up in 2 of your 3 notes about a missed or
 * late dose"). Memory's graph supplies who is who: every name it has for someone, and the organisation a person works
 * for, so a note naming Gemma counts for Halcyon when memory says Gemma works there.
 *
 * A pattern needs at least 2 of an event's notes, at least 60% of them, and the thing named twice as often around the
 * event as in the notes overall; a place named in more than a quarter of all notes (the user's own town) never makes
 * one. Each is shown with the notes it rests on, and said to be a link in the notes, not a cause.
 *
 * Limits: the events are found by words ("missed", "late", "drained"...), so a note that tells one in other words isn't
 * counted; with few notes, a pattern rests on two or three of them, and says so with its counts.
 */
object PatternRules {
    /** One of the user's own dated notes. */
    data class Note(val day: LocalDate, val text: String)

    /**
     * A person, organisation or place memory knows.
     *
     * @param names Every name memory has for it, e.g. ["Dr Okafor", "Okafor"].
     * @param type "PERSON", "ORGANIZATION" or "LOCATION".
     * @param orgs The organisations memory says a person works for or belongs to now, e.g. ["Halcyon"].
     */
    data class Thing(val name: String, val names: List<String>, val type: String, val orgs: List<String> = emptyList())

    /** Something the notes tell, e.g. "a missed or late dose", and the notes that tell it. */
    data class Event(val id: String, val about: String, val notes: List<Note>)

    /**
     * A thing that comes up around one or more events.
     *
     * @param key Changes when the counts change, so a pattern the user saw comes back only with new notes.
     */
    data class Pattern(val key: String, val thing: String, val parts: List<Part>, val evidence: List<Evidence>)

    /** [count] of the [of] notes about [about] name the thing, some only through [via] (people memory links to it). */
    data class Part(val about: String, val count: Int, val of: Int, val via: List<String>)

    /** A note a pattern rests on, with the sentence that names the thing (or the person through whom it does). */
    data class Evidence(val day: LocalDate, val sentence: String)

    // "missed", "late", "forgot" in the sentence that names a dose or a medicine.
    private val SLIP = Regex("(?i)\\b(missed|miss|forgot|forgotten|skipped|late|didn't take|did not take)\\b")
    private val DOSE_WORDS = listOf("dose", "doses", "tablet", "tablets", "pill", "pills", "meds", "medication", "medicine", "capsule", "capsules")
    private val LOW = Regex("(?i)\\b(drained|exhausted|stressed|stress|overwhelmed|anxious|knackered|burn(?:ed|t) out|" +
        "rough (?:morning|day|night|week)|couldn't sleep|can't sleep|so tired|really tired|completely tired)\\b")
    private val SENTENCES = Regex("(?<=[.!?])\\s+|\\n+")

    // Words that say a sentence is about a medicine: "levetiracetam (Keppra) 500 mg twice daily".
    private val MEDICINE_CONTEXT = Regex("(?i)\\b(\\d+\\s?mg|dose|doses|tablets?|capsules?|prescription|pharmacy|repeat)\\b")

    /**
     * Returns the user's medicines by every name their notes and documents use: Health's names, and the things memory
     * knows ([objects], e.g. "Keppra") that a sentence names with a medicine or with medicine words ("levetiracetam
     * (Keppra) 500 mg"). A thing never written that way isn't one ("forgot my keys" is no missed dose).
     */
    fun medicines(health: List<String>, objects: List<String>, texts: List<String>): List<String> {
        val sentences = texts.flatMap { it.split(SENTENCES) }
        // The cheap test first (the name's text in the sentence), the full name match only then.
        val brand = objects.filter { o -> o.length >= 3 && sentences.any { s ->
            s.contains(o, ignoreCase = true) && HistoryRules.mentions(s, o) &&
                (MEDICINE_CONTEXT.containsMatchIn(s) || health.any { h -> s.contains(h, ignoreCase = true) && HistoryRules.mentions(s, h) }) } }
        return (health + brand).distinctBy { it.lowercase() }
    }

    /**
     * Returns the events [notes] tell, each with its notes; an event no note tells is left out.
     *
     * @param medicines Names of the user's medicines, e.g. ["Levetiracetam", "Keppra"]: a slip is a dose's only with one.
     */
    fun events(notes: List<Note>, medicines: List<String>): List<Event> {
        val words = (DOSE_WORDS + medicines).filter { it.length >= 3 }
        fun dose(n: Note) = n.text.split(SENTENCES).any { s -> SLIP.containsMatchIn(s) && words.any { s.contains(it, ignoreCase = true) && HistoryRules.mentions(s, it) } }
        return listOf(
            Event("dose", "a missed or late dose", notes.filter(::dose)),
            Event("low", "feeling drained or stressed", notes.filter { LOW.containsMatchIn(it.text) }),
        ).filter { it.notes.isNotEmpty() }
    }

    /**
     * Returns the patterns, strongest first: those around more events, then with more notes.
     *
     * @param notes All the user's notes, to compare against.
     */
    fun find(notes: List<Note>, things: List<Thing>, events: List<Event>): List<Pattern> {
        if (notes.isEmpty()) return emptyList()
        // Which notes name which thing, worked out once (a name's words in the text first, the full match only then).
        val lower = notes.map { it.text.lowercase() }
        val index = java.util.IdentityHashMap<Note, Int>().apply { notes.forEachIndexed { i, n -> put(n, i) } }
        val named = things.associateWith { t ->
            val words = t.names.map { n -> n.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 } }
            BooleanArray(notes.size) { i -> words.indices.any { k -> words[k].any { lower[i].contains(it) } && HistoryRules.mentions(notes[i].text, t.names[k]) } }
        }
        fun at(n: Note) = index[n] ?: -1
        val out = mutableListOf<Pattern>()
        for (t in things.filter { it.name.firstOrNull()?.isUpperCase() == true }) {
            // Who names a thing: the thing itself, or a person memory says belongs to it.
            val people = things.filter { p -> p.type == "PERSON" && p.orgs.any { it.equals(t.name, true) } }
            fun direct(n: Note) = at(n).let { it >= 0 && named.getValue(t)[it] }
            fun about(n: Note) = direct(n) || people.any { p -> at(n).let { it >= 0 && named.getValue(p)[it] } }
            val share = notes.count(::about).toDouble() / notes.size
            if (t.type == "LOCATION" && share > 0.25) continue // the user's own town comes up everywhere
            val parts = mutableListOf<Part>(); val evidence = mutableListOf<Evidence>()
            for (e in events.filter { it.notes.size >= 2 }) {
                val hits = e.notes.filter(::about)
                val k = hits.size; val n = e.notes.size
                if (k < 2 || k * 10 < n * 6 || k.toDouble() / n < 2 * share) continue
                val through = { h: Note -> people.filter { p -> at(h).let { it >= 0 && named.getValue(p)[it] } } }
                val via = hits.filterNot(::direct).flatMap { through(it).map { p -> p.name } }.distinct()
                parts += Part(e.about, k, n, via)
                hits.forEach { h ->
                    val by = if (direct(h)) t.names else through(h).flatMap { it.names }
                    evidence += Evidence(h.day, quote(h.text, by))
                }
            }
            if (parts.isNotEmpty()) out += Pattern("pattern:${t.name}:" + parts.joinToString(":") { "${it.count}-${it.of}" }, t.name, parts,
                evidence.distinct().sortedBy { it.day })
        }
        return out.sortedWith(compareByDescending<Pattern> { it.parts.size }.thenByDescending { p -> p.parts.sumOf { it.count } })
    }

    /** The card's lines for [p]: the pattern, the notes it rests on (at most 4), and that it's a link, not a cause. */
    fun lines(p: Pattern, today: LocalDate): List<WeekRules.Line> {
        val parts = p.parts.mapIndexed { i, part ->
            (if (i == 0) "in ${part.count} of your ${part.of} notes about " else "in ${part.count} of ${part.of} about ") + part.about
        }
        val via = p.parts.flatMap { it.via }.distinct()
        val through = if (via.isEmpty()) "" else " (some through ${and(via)}, who memory says ${if (via.size == 1) "works" else "work"} there)"
        val head = "${p.thing} comes up ${and(parts)}$through."
        return listOf(WeekRules.Line("changed", head)) +
            p.evidence.take(4).map { WeekRules.Line("then", "${HistoryRules.day(it.day, today)}: “${it.sentence}”") } +
            WeekRules.Line("memory", "A link in your notes, not a cause. Found by rules over your notes and who memory says they name.")
    }

    // The sentence that names the thing; in a long one (a voice note without full stops), the words around the name, so
    // the quote shows it.
    internal fun quote(text: String, names: List<String>): String {
        val s = HistoryRules.sentence(text, names) ?: HistoryRules.opening(text)
        if (names.any { HistoryRules.mentions(s.removeSuffix("…"), it) }) return s
        val at = names.mapNotNull { n -> n.split(' ').last().takeIf { it.length >= 3 }?.let { w -> text.indexOf(w, ignoreCase = true).takeIf { it >= 0 } } }.minOrNull() ?: return s
        val from = text.lastIndexOf(' ', (at - 90).coerceAtLeast(0)).let { if (it < 0 || at - 90 <= 0) 0 else it + 1 }
        val to = text.indexOf(' ', (at + 90).coerceAtMost(text.length)).let { if (it < 0) text.length else it }
        return (if (from > 0) "…" else "") + text.substring(from, to).trim() + (if (to < text.length) "…" else "")
    }

    private fun and(xs: List<String>) = if (xs.size <= 1) xs.joinToString("") else xs.dropLast(1).joinToString(", ") + " and " + xs.last()
}
