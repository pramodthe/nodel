package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/** A fact reads as what happened, not as a label for what kind of fact it is. */
class FactTextDisplayTest {
    @Test fun noKindLabelInFront() {
        assertEquals("Send the Leeds deck by Thursday night", FactText.display("Promise to send the Leeds deck by Thursday night."))
        assertEquals("Take Levetiracetam 500 mg tablets twice daily", FactText.display("Instruction to take Levetiracetam 500 mg tablets twice daily"))
        assertEquals("Lunch with Tom at Bincho", FactText.display("Lunch with Tom at Bincho"))
    }

    @Test fun numericDatesReadAsWords() {
        assertEquals("Repeat medication on 18 Dec", FactText.display("Commitment to repeat medication on 18/12/2026", thisYear = 2026))
        assertEquals("Due 3 Jan 2027", FactText.display("Due 3/1/2027", thisYear = 2026))
        assertEquals("Code 45/12/2026 stays", FactText.display("Code 45/12/2026 stays", thisYear = 2026))
    }
}
