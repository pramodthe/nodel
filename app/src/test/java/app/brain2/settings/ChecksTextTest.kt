package app.brain2.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a ledger entry's leak checks read. */
class ChecksTextTest {
    @Test fun passedChecksReadAsWords() {
        assertEquals("all passed (no names, no contact details, size OK)", checksText("[]"))
        assertEquals("3 of 3 parts passed (no names, no contact details, size OK)", checksText("[[],[],[]]"))
        assertEquals("[[\"A1 alias leaked: C…\"]]", checksText("[[\"A1 alias leaked: C…\"]]"))
    }
}
