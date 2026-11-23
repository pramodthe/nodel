package app.brain2.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.brain2.ai.Source
import app.brain2.extract.ExtractionWriter
import app.brain2.extract.Extractor
import app.brain2.extract.Validator
import app.brain2.pipeline.JobQueue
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

    private fun output(vararg facts: Validator.ValidFact, entities: List<Validator.ValidEntity> = emptyList()) =
        Extractor.Output(Validator.Result(facts.toList(), entities, emptyList()), Source.ON_DEVICE, "llm-test", 1)

    private fun vf(text: String, quote: String, entities: List<String>, type: String = "Event") = text.indexOf(quote).let { i ->
        Validator.ValidFact(type, quote, entities, Validator.Span(i, i + quote.length, true), quote, null, null, null, "medium", false)
    }

    @Test fun ftsFindsNotesAndFollowsUpdates() = runTest {
        val id = note("Coffee with Priya at the Kemp Town café")
        assertEquals(listOf(id), db.notes().search("kemp").map { it.id })
        db.notes().setText(id, "Lunch with Daniel")
        assertTrue(db.notes().search("kemp").isEmpty())
        assertEquals(listOf(id), db.notes().search("daniel").map { it.id })
    }

    @Test fun reExtractionReplacesFactsInsteadOfDuplicating() = runTest {
        val text = "Coffee with Priya. Daniel's sister has a flat in Kemp Town."
        val id = note(text)
        val writer = ExtractionWriter(db)
        val out = output(vf(text, "Coffee with Priya", listOf("Priya")), vf(text, "Daniel's sister has a flat in Kemp Town", listOf("Daniel", "Kemp Town")),
            entities = listOf(Validator.ValidEntity("Priya", "person", "friend"), Validator.ValidEntity("Daniel", "person", null), Validator.ValidEntity("Kemp Town", "place", null)))
        writer.write(id, "2026-10-12", out)
        writer.write(id, "2026-10-12", out)
        assertEquals(2, db.graph().factsForNoteOnce(id).size)
        assertEquals(3, db.graph().allAliases().size)
    }

    @Test fun entitiesAreSharedAcrossNotesAndTwoHopExpands() = runTest {
        val writer = ExtractionWriter(db)
        val t1 = "Walked with Priya on the Downs."; val n1 = note(t1)
        val t2 = "Café with Priya and Daniel."; val n2 = note(t2)
        val t3 = "Daniel's sister lives in Kemp Town."; val n3 = note(t3)
        writer.write(n1, "2026-10-01", output(vf(t1, "Walked with Priya", listOf("Priya"))))
        writer.write(n2, "2026-10-12", output(vf(t2, "Café with Priya and Daniel", listOf("Priya", "Daniel"))))
        writer.write(n3, "2026-10-13", output(vf(t3, "Daniel's sister lives in Kemp Town", listOf("Daniel", "Kemp Town"))))
        val priya = db.graph().allAliases().single { it.normalizedAlias == "priya" }.entityId
        val hops = db.graph().twoHopFacts(listOf(priya)).associate { it.id to it.depth }
        assertEquals("all three facts reachable from Priya within two hops", 3, hops.size)
        assertEquals(listOf(0, 0, 1), hops.values.sorted())
    }

    @Test fun deletingANoteCascadesAndCleansOrphans() = runTest {
        val writer = ExtractionWriter(db)
        val t = "Paid Priya back £40."; val id = note(t)
        writer.write(id, "2026-11-02", output(vf(t, "Paid Priya back £40", listOf("Priya"), "Purchase")))
        JobQueue(db).enqueueExtract(db.notes().get(id)!!)
        db.notes().deleteHard(id)
        db.graph().deleteOrphanModelFacts(); db.graph().deleteOrphanEntities()
        assertTrue(db.graph().factsForNoteOnce(id).isEmpty())
        assertTrue("entity without facts removed", db.graph().allAliases().isEmpty())
        assertTrue("jobs cascade", db.jobs().forNote(id).isEmpty())
    }

    @Test fun dedupeKeyMakesEnqueueIdempotentAndRecoveryResetsRunning() = runTest {
        val q = JobQueue(db)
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
