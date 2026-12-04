package app.brain2.retrieval

import app.brain2.core.data.Note
import app.brain2.core.data.NoteDoc.Type
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocQueryTest {
    private val today = LocalDate.of(2026, 11, 22)
    private fun p(s: String) = DocQuery.parse(s, today)

    @Test fun whatAboutWhen() {
        val q = p("Show me the receipt for the kettle")!!
        assertEquals(setOf(Type.RECEIPT), q.types); assertEquals(listOf("kettle"), q.about)
        val m = p("Find my blood test letter from Dr Okafor")!!
        assertTrue(Type.MEDICAL in m.types); assertTrue("okafor" in m.about)
        val c = p("where's my medical checkup letter")!!
        assertTrue(Type.MEDICAL in c.types)
    }

    @Test fun kindsAndRanges() {
        val v = p("find my voice notes from last week")!!
        assertEquals(setOf(Note.Kind.VOICE), v.kinds); assertEquals(LocalDate.of(2026, 11, 9), v.from); assertEquals(LocalDate.of(2026, 11, 15), v.to)
        val o = p("show me receipts from October")!!
        assertEquals(LocalDate.of(2026, 10, 1), o.from); assertEquals(LocalDate.of(2026, 10, 31), o.to)
        val d = p("photos from the last 3 days")!!
        assertEquals(LocalDate.of(2026, 11, 19), d.from)
        val dec = p("bills from December")!!
        assertEquals(LocalDate.of(2025, 12, 1), dec.from)   // a future month means last year's
    }

    @Test fun aLetterCanBeAnyTypeThatComesAsALetter() {
        val l = p("open the letter from the bank")!!
        assertTrue(Type.LETTER in l.types && Type.INVOICE in l.types); assertEquals(listOf("bank"), l.about)
    }

    @Test fun theFirstTypeWordIsPrimary() {
        assertEquals(Type.WARRANTY, p("find the guarantee for the toaster")!!.primary)
        assertEquals(Type.RECEIPT, p("receipt for the toaster")!!.primary)
        assertEquals(listOf("toaster"), p("I need the receipt for the toaster")!!.about)
    }

    @Test fun notATypedRequest() = assertNull(p("Why did I turn down the Leeds job?"))

    @Test fun latestMeansNewestFirst() {
        org.junit.Assert.assertTrue(p("Find my latest receipt")!!.newest)
        org.junit.Assert.assertTrue(p("show me the most recent bill")!!.newest)
        org.junit.Assert.assertTrue(p("my last ticket")!!.newest)
        org.junit.Assert.assertFalse(p("receipts from last week")!!.newest)
        org.junit.Assert.assertFalse(p("the warranty for the lamp")!!.newest)
    }
}
