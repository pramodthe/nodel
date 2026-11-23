package app.brain2.extract

import app.brain2.ai.Extraction
import app.brain2.ai.XEntity
import app.brain2.ai.XFact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidatorTest {
    private val note = "Saw Dr. Okafor today. She said: take the Keppra by 9pm, every night.\n\nPaid Priya back £40 and still need to return The Overstory."
    private val date = "2026-08-21"

    private fun fact(quote: String, type: String = "Event", summary: String = quote, entities: List<String> = emptyList(),
                     confidence: String = "medium", date: String? = null, due: String? = null) =
        XFact(type = type, summary = summary, entities = entities, quote = quote, date = date, due = due, confidence = confidence)

    @Test fun summaryInAnotherScriptFallsBackToTheQuote() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(fact("take the Keppra by 9pm", "Instruction", summary = "Take Keppra 药 by 9pm"))))
        assertEquals("take the Keppra by 9pm", r.facts.single().summary)
        assertTrue(r.dropped.any { it.startsWith("summary(foreign script)") })
    }

    @Test fun scriptCheckIgnoresDigitsPunctuationAndAccents() {
        assertFalse(Validator.foreignScript("Paid £40 — café, 9:15 AM!", "Paid Priya back at the cafe"))
        assertTrue(Validator.foreignScript("blood测试", "blood test on 4 December"))
        assertFalse(Validator.foreignScript("测试", "我的测试 note"))
    }

    @Test fun exactQuoteIsLocatedWithOffsets() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(fact("take the Keppra by 9pm", "Instruction"))))
        val f = r.facts.single()
        assertTrue(f.span.exact)
        assertEquals("take the Keppra by 9pm", note.substring(f.span.start, f.span.end))
    }

    @Test fun tolerantQuoteMapsBackToOriginalText() {
        // Different case and punctuation, extra spaces.
        val r = Validator.validate(note, date, Extraction(facts = listOf(fact("paid priya back  £40", "Purchase", confidence = "high"))))
        val f = r.facts.single()
        assertFalse(f.span.exact)
        assertEquals("Paid Priya back £40", note.substring(f.span.start, f.span.end))
        assertEquals("tolerant matches are capped at medium confidence", "medium", f.confidence)
    }

    @Test fun unlocatableFactIsDropped() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(fact("went skydiving with Tom"))))
        assertTrue(r.facts.isEmpty())
        assertTrue(r.dropped.any { it.startsWith("fact(unlocatable)") })
    }

    @Test fun duplicateSummariesAreCollapsed() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(
            fact("Saw Dr. Okafor today", summary = "Saw Dr. Okafor"), fact("Saw Dr. Okafor", summary = "saw dr okafor"))))
        assertEquals(1, r.facts.size)
    }

    @Test fun ungroundedAndStoplistEntitiesAreRemoved() {
        val x = Extraction(
            entities = listOf(XEntity("Priya", "Person"), XEntity("Daniel", "Person"), XEntity("night", "Topic")),
            facts = listOf(fact("Paid Priya back £40", "Purchase", entities = listOf("Priya", "Daniel", "night"))),
        )
        val r = Validator.validate(note, date, x)
        assertEquals(listOf("Priya"), r.entities.map { it.name })
        assertEquals(listOf("Priya"), r.facts.single().entities)
    }

    @Test fun typesAndDatesAreNormalised() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(
            fact("Saw Dr. Okafor today", type = "meeting", date = "2026-08-21"),
            fact("take the Keppra by 9pm", type = "instruction", date = "2031-01-01", due = "every night"),
        )))
        assertEquals("Observation", r.facts[0].type)
        assertEquals("2026-08-21", r.facts[0].date)
        assertEquals("Instruction", r.facts[1].type)
        assertNull("future event date rejected", r.facts[1].date)
        assertEquals("free-text due retained", "every night", r.facts[1].due)
    }

    @Test fun lowConfidenceGoesToReview() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(fact("still need to return The Overstory", "Commitment", confidence = "low"))))
        assertTrue(r.facts.single().needsReview)
    }

    @Test fun factOnlyEntitiesAreRetained() {
        val r = Validator.validate(note, date, Extraction(facts = listOf(fact("return The Overstory", "Commitment", entities = listOf("The Overstory")))))
        assertNotNull(r.entities.firstOrNull { it.name == "The Overstory" })
    }
}

class ChunkerTest {
    @Test fun splitsOnBlankLinesWithOffsets() {
        val text = "First para line one.\nline two.\n\n\nSecond para."
        val pieces = Chunker.chunk(text, maxChars = 32)
        assertEquals(2, pieces.size)
        pieces.forEach { assertEquals(it.text, text.substring(it.start, it.end)) }
    }

    @Test fun mergesSmallParagraphsWithinBudget() {
        assertEquals(1, Chunker.chunk("a\n\nb\n\nc", maxChars = 100).size)
    }
}
