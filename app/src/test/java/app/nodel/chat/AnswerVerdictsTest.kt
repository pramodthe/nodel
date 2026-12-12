package app.nodel.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The user's verdict on an answer, and what Nodel does with an earlier one ([AnswerVerdicts]). */
class AnswerVerdictsTest {
    @Test fun `a whole message of that kind is a verdict`() {
        listOf("That's wrong.", "No, that's not right", "Wrong answer", "that is incorrect!", "You're wrong, Nodel")
            .forEach { assertEquals(it, "down", AnswerVerdicts.verdict(it)) }
        listOf("That's right", "Correct.", "Yes, that's correct", "Exactly!").forEach { assertEquals(it, "up", AnswerVerdicts.verdict(it)) }
        listOf("Is that right for Tom?", "That's wrong about Priya, she lives in Hove", "Right, and Tom?", "What's wrong with my car?")
            .forEach { assertNull(it, AnswerVerdicts.verdict(it)) }
    }

    @Test fun `a reply to thanks or a greeting isn't an answer to judge`() {
        listOf("Thank you.", "Thanks so much!", "Hello", "Good morning, Nodel").forEach { assertTrue(it, AnswerVerdicts.social(it)) }
        listOf("Who is Gandalf?", "Thank you for finding it, when is it due?", "Hello Fresh order total").forEach { assertFalse(it, AnswerVerdicts.social(it)) }
    }

    @Test fun `the same answer whatever its citations and marks`() {
        assertTrue(AnswerVerdicts.same("You're seeing Priya on Thursday [3].", "you're seeing priya on thursday"))
        assertFalse(AnswerVerdicts.same("You're seeing Priya on Thursday.", "You're seeing Priya on Friday."))
        assertFalse(AnswerVerdicts.same("", ""))
    }

    @Test fun `what Nodel says it did with an earlier verdict`() {
        val day = LocalDate.of(2026, 12, 12)
        fun past(verdict: String, by: String = "notes") = AnswerVerdicts.Past("When am I seeing Priya?", "On Friday [2].", verdict, by, setOf(7L), day)
        assertEquals("You confirmed this answer on Sat 12 Dec.", AnswerVerdicts.note(past("up"), sameAnswer = true))
        assertEquals("Earlier you confirmed a different answer on Sat 12 Dec: “On Friday.”", AnswerVerdicts.note(past("up"), sameAnswer = false))
        assertEquals("You said my earlier answer was wrong on Sat 12 Dec, so I looked again and left out where it came from.",
            AnswerVerdicts.note(past("down"), sameAnswer = false, lookedAgain = true))
        assertEquals("You said this answer was wrong on Sat 12 Dec, and I haven't found a better one in your notes.",
            AnswerVerdicts.note(past("down"), sameAnswer = true))
        assertTrue(AnswerVerdicts.note(past("down", by = "plans"), sameAnswer = true)!!.contains("It's what your records say"))
    }
}
