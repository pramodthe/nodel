package app.nodel.memory

import app.nodel.core.ai.AiFailure
import app.nodel.core.data.Note
import app.nodel.core.privacy.HealthWords
import app.nodel.memory.sources.NotesConnector
import app.nodel.memory.sources.SourceSync
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRulesTest {
    @Test fun healthNotesStayOnThePhone() {
        assertTrue(HealthWords.matches("I am allergic to penicillin."))
        assertTrue(HealthWords.matches("Took 500 mg of levetiracetam after the seizure"))
        assertTrue(HealthWords.matches("Dr. Okafor at Riverside Clinic is my doctor."))
        assertTrue(HealthWords.matches("Repeat slip", docType = "prescription"))
        assertTrue(HealthWords.matches("Fernhill letter about results", docType = "medical"))
    }

    @Test fun ordinaryNotesAreNotHealth() {
        assertFalse(HealthWords.matches("My sister Anna lives in Hove and works at Halcyon Design."))
        assertFalse(HealthWords.matches("Changed my mind about the Kemp Town flat. Priya and I are taking it together."))
        assertFalse(HealthWords.matches("Kettle, 24.99", docType = "receipt"))
    }

    @Test fun sessionsMapToNotesAndBack() {
        assertEquals("note-42", NotesConnector.idOf(42))
        assertEquals(42L, NotesConnector.noteOf("note-42"))
        assertNull(NotesConnector.noteOf("chat"))
        assertNull(NotesConnector.noteOf("note-x"))
    }

    @Test fun rateLimitsWaitMinutesAndGrow() {
        assertEquals(120_000L, SourceSync.backoff(AiFailure.BUSY, 1))
        assertEquals(240_000L, SourceSync.backoff(AiFailure.QUOTA, 2))
        assertEquals(15 * 60_000L, SourceSync.backoff(AiFailure.BUSY, 6))
        assertEquals(5_000L, SourceSync.backoff(AiFailure.BACKGROUND_BLOCKED, 3))
        assertEquals(60_000L, SourceSync.backoff(AiFailure.OTHER, 2))
    }

    @Test fun aModelAndroidWontStartInTheBackgroundIsNoFailedTry() {
        // Even at the last try: the part waits for Nodel to be opened, untouched (it was given up before this fix).
        assertEquals(SourceSync.AfterFailure.WAIT_FOR_NODEL, SourceSync.afterFailure(AiFailure.BACKGROUND_BLOCKED, SourceSync.MAX_ATTEMPTS))
        assertEquals(SourceSync.AfterFailure.REST, SourceSync.afterFailure(AiFailure.BUSY, 1))
        assertEquals(SourceSync.AfterFailure.TRY_AGAIN, SourceSync.afterFailure(AiFailure.OTHER, 1))
        assertEquals(SourceSync.AfterFailure.GIVE_UP, SourceSync.afterFailure(AiFailure.OTHER, SourceSync.MAX_ATTEMPTS))
        assertEquals(SourceSync.AfterFailure.GIVE_UP, SourceSync.afterFailure(AiFailure.POLICY, 1))
    }

    @Test fun aNoteDatedTheDayItWasMadeKeepsItsMoment() {
        val zone = ZoneId.of("Europe/London")
        val made = ZonedDateTime.of(2026, 11, 28, 16, 40, 0, 0, zone)
        val note = Note(createdAt = made.toInstant().toEpochMilli(), noteDate = "2026-11-28", kind = Note.Kind.TEXT, text = "x")
        assertEquals(made.toOffsetDateTime(), NotesConnector.writtenAt(note, zone))
    }

    @Test fun aBackdatedNoteIsNoonOfItsDate() {
        val zone = ZoneId.of("Europe/London")
        val made = ZonedDateTime.of(2026, 11, 28, 16, 40, 0, 0, zone)
        val note = Note(createdAt = made.toInstant().toEpochMilli(), noteDate = "2026-03-02", kind = Note.Kind.TEXT, text = "x")
        assertEquals(ZonedDateTime.of(2026, 3, 2, 12, 0, 0, 0, zone).toOffsetDateTime(), NotesConnector.writtenAt(note, zone))
    }
}
