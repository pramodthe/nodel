package app.nodel.memory.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class NotesConnectorTest {
    @Test fun aSampleBannerIsNotLearnedTheRestIs() {
        val report = "SAMPLE REPORT - fictional data made for the Maya demo. Not a real patient.\nSussex Pathology\nSodium | 139 | mmol/L"
        assertEquals("Sussex Pathology\nSodium | 139 | mmol/L", NotesConnector.learnable(report))
        assertEquals("Dentist: Dr L. Mensah\n", NotesConnector.learnable("Dentist: Dr L. Mensah\nSample for the Maya demo.\n"))
        assertEquals("Next check-up: Tuesday\n", NotesConnector.learnable("Next check-up: Tuesday\nSample for demonstration only."))
        assertEquals("SAMPLE slip text", NotesConnector.learnable("SAMPLE - fictional repeat slip made for the Maya demo. Not a real patient.\nSAMPLE slip text"))
    }

    @Test fun aNoteThatMentionsASampleIsLeftAlone() {
        val note = "Dropped off a urine sample at the surgery.\nDemo day for the Halcyon icons went well."
        assertEquals(note, NotesConnector.learnable(note))
    }
}
