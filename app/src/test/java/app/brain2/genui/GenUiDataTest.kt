package app.brain2.genui

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The pure parts of generative UI: periods, amounts, purchases, drafts and the gate. */
class GenUiDataTest {
    private val today = LocalDate.of(2026, 11, 30)   // a Monday

    @Test fun periodsAreTheDaysAQuestionIsAbout() {
        assertEquals(LocalDate.of(2026, 11, 23) to LocalDate.of(2026, 11, 29), Gatherer.period("What happened last week?", today))
        assertEquals(LocalDate.of(2026, 10, 1) to LocalDate.of(2026, 10, 31), Gatherer.period("What did I spend last month", today))
        assertEquals(LocalDate.of(2026, 11, 1) to LocalDate.of(2026, 11, 30), Gatherer.period("in the last 30 days", today))
        assertEquals("a month by name is the latest one", LocalDate.of(2025, 12, 1) to LocalDate.of(2025, 12, 31), Gatherer.period("What did I do in December?", today))
        assertNull(Gatherer.period("Who is Priya?", today))
    }

    @Test fun purchasesReadAsWhatWasBought() {
        assertEquals(12.5, Gatherer.amount("Spent £12.50 on lunch")!!, 0.001)
        assertEquals(1250.0, Gatherer.amount("Paid £1,250 for the sofa")!!, 0.001)
        assertEquals("Lunch at Bond Street café", Gatherer.item("Spent £12.50 on lunch at Bond Street café."))
        assertEquals("Paid Rosa my half of the holding deposit",
            Gatherer.item("Paid Rosa my half of the holding deposit, £150. Priya paid hers yesterday. Proper look round on Saturday."))
        assertEquals("Bought Priya a thank-you book at Fernhill Books",
            Gatherer.item("Cried at the end, as promised. Bought Priya a thank-you book at Fernhill Books, £12.99."))
    }

    @Test fun namesInANoteAreItsCapitalisedWords() {
        assertEquals(setOf("Leeds", "Tom"), Gatherer.proper("Decided: I'm turning down the Leeds relocation. Tom wanted a yes by Friday.") - setOf("Friday"))
    }

    @Test fun onlyRequestsGetDrafts() {
        val now = LocalDateTime.of(2026, 11, 30, 17, 0)
        val r = Drafts.of("Remind me to call Priya tomorrow at 6pm", "Priya", now)!!["reminder"]!!
        assertEquals("Call Priya", r["text"].toString().trim('"'))
        assertEquals("2026-12-01T18:00", r["when"].toString().trim('"'))
        val e = Drafts.of("Plan dinner with Priya on Friday at Bond Street café", "Priya", now)!!["event"]!!
        assertEquals("Dinner with Priya", e["title"].toString().trim('"'))
        assertEquals("2026-12-04T19:00", e["when"].toString().trim('"'))
        assertEquals("Bond Street café", e["place"].toString().trim('"'))
        assertEquals("12.50", Drafts.of("Log £12.50 for lunch", null, now)!!["expense"]!!["amount"].toString().trim('"'))
        assertEquals("The boiler code is 4471", Drafts.of("Make a note that the boiler code is 4471", null, now)!!["note"]!!["text"].toString().trim('"'))
        assertNull("a statement is saved, not drafted", Drafts.of("I spent £12 on lunch", null, now))
        assertNull(Drafts.of("What did I spend last month?", null, now))
        // Not requests a form fits: statements, phone commands, reminders, notes and to-dos with an amount.
        listOf("Book club is at Rosa's on Friday", "Plan B is to take the train tomorrow", "Set up an alarm for 7am",
            "Schedule a reminder to call mum at 6pm", "Add a note: paid Tom £20", "Add a to-do to pay the £80 gas bill",
            "Book a reminder for Friday").forEach { assertNull(it, Drafts.of(it, null, now)) }
        assertEquals("The sofa", Drafts.of("Log £1,250 for the sofa", null, now)!!["expense"]!!["what"].toString().trim('"'))
        assertEquals("1250.00", Drafts.of("Add an expense of £1,250 for the sofa", null, now)!!["expense"]!!["amount"].toString().trim('"'))
    }

    @Test fun aFormIsKnownByItsComponents() {
        val d = Dataset(buildJsonObject { put("x", buildJsonObject { put("kind", "draft.note") }) })
        assertTrue(GenCatalog.hasForm(GenUiEngine.compile(listOf(Part("p", "NoteForm", "d.x", null)), d)))
        assertTrue(!GenCatalog.hasForm(GenUiEngine.compile(listOf(Part("p", "Heading", null, "Hi")), d)))
    }

    @Test fun theGateAdmitsOnlyListedComponentsOnPathsTheyAccept() {
        val d = Dataset(buildJsonObject {
            put("person", buildJsonObject { put("kind", "person"); put("about", "Priya")
                put("quotes", buildJsonObject { put("kind", "quotes"); put("about", "Priya") }) })
            put("money", buildJsonObject { put("kind", "money"); put("about", "Last 90 days") })
        })
        val r = Gate.check("""
            who = PersonCard(d.person, "About [PERSON_1]")
            total = QuoteCard(d.person.quotes, "You spent £500")
            said = QuoteCard(d.person.quotes)
            spend = MoneySummary(d.person)
            labs = LabReport(d.money)
            made = Sparkle(d.money)
            gone = Timeline(d.timeline)
            h = Heading("In short")
        """.trimIndent(), d)
        assertEquals(listOf("PersonCard", "QuoteCard", "Heading"), r.parts.map { it.component })
        assertEquals("About [PERSON_1]", r.parts.first().title)
        assertNull("a title with an amount is dropped, the part kept", r.parts[1].title)
        assertEquals(5, r.errors.size)
        assertTrue(r.errors.any { "accepts money" in it })
        assertTrue("health cards are never the writer's", r.errors.any { "unknown component LabReport" in it })
    }
}
