package app.brain2.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Note titles from the first sentence: never cut inside a word, and capitalised (voice notes come in lowercase). */
class NoteTitleTest {
    @Test fun aShortFirstSentenceTakesTheNextOne() {
        val (title, rest) = noteTitle("Mum called. Her hip is better and she wants a visit on the 29th. Bring the photos.")
        assertEquals("Mum called. Her hip is better and she wants a visit on the 29th", title)
        assertEquals("Bring the photos.", rest)
    }

    @Test fun noSentenceEndCutsAtAWord() {
        val (title, rest) = noteTitle("daniel's gig last night was brilliant he was doing sound for a folk band at the old boathouse")
        assertEquals("Daniel's gig last night was brilliant he was doing sound for", title)
        assertEquals("a folk band at the old boathouse", rest)
    }

    @Test fun aShortNoteIsItsOwnTitle() = assertEquals("I don't know" to "", noteTitle("I don't know"))

    // Lists: one line, cut at a word, never ending on "and" / "the"; the rest is the second line.
    @Test fun listTitlesFitOneLine() {
        assertEquals("Mum called" to "Her hip is better and she wants a visit on the 29th.", shortNoteTitle("Mum called. Her hip is better and she wants a visit on the 29th."))
        assertEquals("Daniel's gig last night" to "was brilliant he was doing sound", shortNoteTitle("daniel's gig last night was brilliant he was doing sound"))
        assertEquals("Finally finished" to "The Overstory and cried", shortNoteTitle("Finally finished The Overstory and cried"))
    }

    // Found on the phone: "Went through the sleep log for Dr" (the title stopped at the full stop of "Dr.").
    @Test fun abbreviationsDontEndTheTitle() {
        assertEquals("Went through the sleep log for Dr. Okafor", noteTitle("Went through the sleep log for Dr. Okafor. Averaging about seven hours.").first)
        assertEquals("Took 2.5 mg as usual tonight", noteTitle("Took 2.5 mg as usual tonight. Slept well.").first)
    }
}
