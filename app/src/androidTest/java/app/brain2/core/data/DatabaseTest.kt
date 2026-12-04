package app.brain2.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.brain2.pipeline.ProcessingQueue
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Task 6.4 / 8.x: cascades, two-hop CTE, FTS, dedupe keys, idempotent re-extraction. */
@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private lateinit var db: Brain2Database

    @Before fun setUp() { db = Brain2Database.inMemory(InstrumentationRegistry.getInstrumentation().targetContext) }
    @After fun tearDown() = db.close()

    private suspend fun note(text: String, date: String = "2026-10-12") =
        db.notes().insert(Note(createdAt = 0, noteDate = date, kind = Note.Kind.TEXT, text = text))

    @Test fun ftsFindsNotesAndFollowsUpdates() = runTest {
        val id = note("Coffee with Priya at the Kemp Town café")
        assertEquals(listOf(id), db.notes().search("kemp").map { it.id })
        db.notes().setText(id, "Lunch with Daniel")
        assertTrue(db.notes().search("kemp").isEmpty())
        assertEquals(listOf(id), db.notes().search("daniel").map { it.id })
    }

    @Test fun dedupeKeyMakesEnqueueIdempotentAndRecoveryResetsRunning() = runTest {
        val q = ProcessingQueue(db)
        val id = note("Call Mum on Thursday")
        val n = db.notes().get(id)!!
        q.enqueueExtract(n); q.enqueueExtract(n)
        assertEquals(1, db.jobs().forNote(id).size)
        val job = q.next("extract")!!
        assertEquals("running", db.jobs().get(job.id)!!.state)
        assertEquals(1, q.recover())   // simulated process death
        assertEquals("pending", db.jobs().get(job.id)!!.state)
        q.enqueueExtract(n.copy(text = "Call Mum on Friday"))   // edited text → new job
        assertEquals(2, db.jobs().forNote(id).size)
    }
}
