package app.brain2.agent.tasks

import app.brain2.agent.tasks.TextTask.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTaskTest {
    private fun kind(m: String) = TextTask.parse(m)?.kind
    private fun how(m: String) = TextTask.parse(m)?.how

    @Test fun summaries() {
        assertEquals(Kind.SUMMARY, kind("Summarise it"))
        assertEquals(Kind.SUMMARY, kind("can you summarize this note?"))
        assertEquals(Kind.SUMMARY, kind("Sum it up"))
        assertEquals(Kind.SUMMARY, kind("tl;dr"))
        assertEquals("detailed", how("Give me a detailed summary"))
    }

    @Test fun rewrites() {
        assertEquals("a polite email to Tom", how("Rewrite this as a polite email to Tom"))
        assertEquals("a more formal tone", how("Make it more formal"))
        assertEquals("a more friendly tone", how("make this sound friendly"))
        assertEquals("a shorter version", how("Make it shorter"))
        assertEquals("an email", how("turn it into email"))
        assertEquals(Kind.PROOFREAD, kind("Fix the grammar"))
    }

    @Test fun translations() {
        assertEquals("Spanish", how("Translate it into Spanish"))
        assertEquals("Simplified Chinese", how("translate this to chinese"))
        assertEquals("Japanese", how("And in Japanese?"))
        assertEquals(Kind.TRANSLATE, kind("Translate it"))
        val inline = TextTask.parse("Translate into French: see you at six")!!
        assertEquals("French", inline.how); assertEquals("see you at six", inline.inline)
    }

    @Test fun notTextTasks() {
        assertNull(TextTask.parse("Who is Priya?"))
        assertNull(TextTask.parse("What happened last week?"))
        assertNull(TextTask.parse("Turn it into a reminder"))
        assertNull(TextTask.parse("Make a note that the spare key is with Tom"))
        assertNull(TextTask.parse("Remind me to call Priya tomorrow"))
    }

    @Test fun promptKeepsWhoDidWhatAndTheText() {
        val p = TextTask.prompt(TextTask.parse("Summarise it")!!, "Tom pulled me into the meeting room.")
        assertTrue(p.contains("Keep who did what exactly"))
        assertTrue(p.contains("<<<\nTom pulled me into the meeting room.\n>>>"))
    }

    @Test fun cleanDropsWrapping() {
        assertEquals("Hola", TextTask.clean("Here's the translation: \"Hola\""))
        assertEquals("A short summary.", TextTask.clean("Sure! Here is a summary:\nA short summary."))
    }

    @Test fun labelsReadAsEnglish() {
        assertEquals("Rewritten in a more formal tone", TextTask.parse("Make it more formal")!!.label)
        assertEquals("Rewritten as a polite email to Tom", TextTask.parse("Rewrite this as a polite email to Tom")!!.label)
        assertEquals("Shortened", TextTask.parse("make it shorter")!!.label)
        assertEquals("In Spanish", TextTask.parse("Translate it into Spanish")!!.label)
    }

    @Test fun placeholdersAreDropped() {
        assertEquals("Dear Tom,\nThanks.\nBest regards,", TextTask.clean("Dear Tom,\nThanks.\nBest regards,\n[Your Name]"))
    }

    @Test fun summariesSpeakToTheWriter() {
        assertTrue(TextTask.prompt(TextTask.parse("Summarise it")!!, "I said I'd think about it.").contains("write \"you\""))
    }

    @Test fun adjustmentsVersusNewPieces() {
        assertTrue(TextTask.adjusts(TextTask.parse("Make it more formal")!!))
        assertTrue(TextTask.adjusts(TextTask.parse("Translate it into Spanish")!!))
        assertTrue(TextTask.adjusts(TextTask.parse("make it shorter")!!))
        assertEquals(false, TextTask.adjusts(TextTask.parse("Rewrite this as a polite email to Tom")!!))
        assertEquals(false, TextTask.adjusts(TextTask.parse("Summarise it")!!))
    }
}
