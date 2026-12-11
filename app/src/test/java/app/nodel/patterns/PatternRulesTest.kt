package app.nodel.patterns

import app.nodel.patterns.PatternRules.Note
import app.nodel.patterns.PatternRules.Thing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Patterns in notes like Maya's (synthetic): Halcyon around her late doses and drained weeks. */
class PatternRulesTest {
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)
    private val events = listOf(
        Note(d(6, 3), "Rough morning. Woke up on the bathroom floor. Took my Keppra late, at 11 instead of 8."),
        Note(d(9, 9), "Missed my evening Keppra last night. Fell asleep on the sofa after a late Halcyon call and woke up at 1am."),
        Note(d(11, 10), "Went through the sleep log for Dr. Okafor. Two late doses, both on Halcyon nights."),
        Note(d(9, 14), "Third week of feeling completely drained. The Halcyon project keeps expanding."),
        Note(d(9, 21), "Gemma rang again about the rebrand. I'm so stressed about it."),
        Note(d(10, 2), "Late Halcyon call again, but I'm fine."),
    )
    private val filler = (1..6).map { Note(d(4, it), "Coffee with Priya in Brighton.") } + (1..4).map { Note(d(5, it), "Long walk in Brighton.") }
    private val notes = events + filler
    private val things = listOf(
        Thing("Halcyon", listOf("Halcyon"), "ORGANIZATION"),
        Thing("Gemma", listOf("Gemma"), "PERSON", orgs = listOf("Halcyon")),
        Thing("Brighton", listOf("Brighton"), "LOCATION"),
        Thing("Priya", listOf("Priya"), "PERSON"),
        Thing("Dr Okafor", listOf("Dr Okafor"), "PERSON"),
    )

    @Test fun `a slip counts as a dose only in a sentence naming a dose or a medicine`() {
        val dose = PatternRules.events(notes, medicines = listOf("Levetiracetam", "Keppra")).single { it.id == "dose" }
        assertEquals(listOf(d(6, 3), d(9, 9), d(11, 10)), dose.notes.map { it.day })
    }

    @Test fun `Halcyon comes up around both, once only through Gemma`() {
        val found = PatternRules.find(notes, things, PatternRules.events(notes, listOf("Keppra")))
        val halcyon = found.first()
        assertEquals("Halcyon", halcyon.thing)
        assertEquals(listOf("a missed or late dose" to "2/3", "feeling drained or stressed" to "2/3"),
            halcyon.parts.map { it.about to "${it.count}/${it.of}" })
        assertEquals(listOf("Gemma"), halcyon.parts[1].via)
        assertTrue(found.none { it.thing == "Brighton" })
    }

    @Test fun `the card says where, through whom, and that it's not a cause`() {
        val p = PatternRules.find(notes, things, PatternRules.events(notes, listOf("Keppra"))).first()
        val lines = PatternRules.lines(p, d(12, 11))
        assertEquals("Halcyon comes up in 2 of your 3 notes about a missed or late dose and in 2 of 3 about feeling drained or stressed " +
            "(some through Gemma, who memory says works there).", lines.first().text)
        assertTrue(lines.last().text.startsWith("A link in your notes, not a cause"))
        assertTrue(lines.any { it.text.contains("after a late Halcyon call") })
    }

    @Test fun `a thing is a medicine when a sentence names it with one or with medicine words`() {
        val texts = listOf("Please continue levetiracetam (Keppra) 500 mg twice daily.", "Forgot my keys at Priya's.")
        assertEquals(listOf("Levetiracetam", "Keppra"), PatternRules.medicines(listOf("Levetiracetam"), listOf("Keppra", "keys"), texts))
    }

    @Test fun `a long sentence is quoted around the name`() {
        val voice = "gemma rang again about the rebrand they want the logo the packaging and the website all by mid october for the same " +
            "money as the guidelines I said I'd think about it but honestly I'm exhausted and then priya texted to ask if I wanted to come for dinner on sunday"
        val q = PatternRules.quote(voice, listOf("Priya"))
        assertTrue(q, q.contains("priya texted") && q.startsWith("…"))
    }
}
