package app.brain2.chat

import app.brain2.core.ai.Source
import app.brain2.retrieval.AskOutcome
import app.brain2.retrieval.Citation
import app.brain2.retrieval.RankedResult
import app.brain2.retrieval.RetrievalTrace
import app.brain2.retrieval.SourceRef
import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The conversation survives a restart: what was asked and answered comes back as it was shown. */
class ConversationStoreTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private fun roundTrip(t: Turn): Turn {
        val text = json.encodeToString(listOf(ConversationStore.store(t)))
        return ConversationStore.restore(json.decodeFromString<List<ConversationStore.Stored>>(text).single())
    }

    @Test fun anAnswerComesBackWithItsCitations() {
        val cite = Citation(2, RankedResult(SourceRef(SourceRef.Kind.CHUNK, 9), 41, LocalDate.of(2026, 11, 2),
            app.brain2.core.data.ChunkSource(9, 41, "Paid Theo back the £40", "2026-11-02"), RetrievalTrace(emptyMap(), 1.0)), "[2] paid Theo back")
        val t = Turn("Did I pay Theo back?", at = 1_000L).apply {
            busy = false; outcome = AskOutcome.Answer("Yes, £40 on 2 Nov [2].", Source.ON_DEVICE, listOf(cite), setOf(2), emptyMap(), 0)
        }
        val back = roundTrip(t)
        val a = back.outcome as AskOutcome.Answer
        assertEquals("Did I pay Theo back?", back.question); assertEquals(1_000L, back.at)
        assertEquals("Yes, £40 on 2 Nov [2].", a.text); assertEquals(setOf(2), a.cited)
        assertEquals(41L, a.citations.single().result.noteId); assertEquals(LocalDate.of(2026, 11, 2), a.citations.single().result.date)
        assertTrue(back.restored)
    }

    @Test fun aBrain2NoteAndAMarkerComeBack() {
        val kept = roundTrip(Turn("My locker code is 4512", at = 2L).apply { busy = false; saved = SavedTurn(77, "My locker code is 4512") })
        assertEquals(77L, kept.saved!!.noteId)
        val marker = roundTrip(Turn("", at = 3L).apply { busy = false; marker = "Asking about this note: Lunch with Tom" })
        assertEquals("Asking about this note: Lunch with Tom", marker.marker)
    }

    @Test fun anUnconfirmedOfferComesBackAsARecord() {
        val t = Turn("Remind me to call Ines at 6", at = 4L).apply {
            busy = false
            agent = app.brain2.agent.tasks.AgentOutcome.Preview("p", app.brain2.agent.tasks.Tool.ADD_ACTION, app.brain2.agent.tasks.PlanArgs(text = "Call Ines"), "Add to-do: Call Ines", null, "rules")
        }
        assertEquals("Offered: Add to-do: Call Ines (not confirmed)", roundTrip(t).pastReply)
    }

    @Test fun aSavedCardIsDrawnOnlyIfItsComponentsStillExist() {
        fun card(component: String) = listOf(
            """{"version":"v0.9","createSurface":{"surfaceId":"s","catalogId":"c"}}""",
            """{"version":"v0.9","updateComponents":{"surfaceId":"s","components":[{"id":"root","component":"Column","children":["p0"]},{"id":"p0","component":"$component"}]}}""")
        val names = setOf("Column", "LabReport")
        assertTrue(ConversationStore.drawable(card("LabReport"), names))
        assertFalse(ConversationStore.drawable(card("PromiseList"), names))
        assertFalse(ConversationStore.drawable(listOf("not json"), names))
    }

    @Test fun aProfileCardUsesOnlyThePersonCardAndKeepsTheWords() {
        val p = app.brain2.memory.WhoIs.Profile("Priya", listOf("best friend"), listOf("Priya knows you" to "Priya is my best friend", "Priya lent you" to null), 2)
        val card = app.brain2.genui.PersonSurface.messages(p)
        assertTrue(ConversationStore.drawable(card, setOf("Column", "PersonCard")))
        assertFalse(ConversationStore.drawable(card, setOf("Column", "LabReport")))
        val data = card[1]
        listOf("\"name\":\"Priya\"", "\"subtitle\":\"Your best friend\"", "\"quote\":\"Priya is my best friend\"", "\"more\":2").forEach {
            assertTrue("card data has $it", it in data)
        }
    }

    @Test fun aFormComesBackAsItsRecordNotAsButtons() {
        val d = app.brain2.genui.Dataset(kotlinx.serialization.json.buildJsonObject {
            put("r", kotlinx.serialization.json.buildJsonObject { put("kind", kotlinx.serialization.json.JsonPrimitive("draft.reminder")) })
        })
        val form = app.brain2.genui.GenUiEngine.Screen(app.brain2.genui.GenUiEngine.compile(listOf(app.brain2.genui.Part("p", "ReminderForm", "d.r", null)), d))
        val offered = roundTrip(Turn("Remind me to call Priya at 6", at = 5L).apply { busy = false; screen = form })
        assertNull(offered.screen)
        assertEquals("Offered a form; it wasn't submitted.", offered.pastReply)
        val done = roundTrip(Turn("Log £12.50 for lunch", at = 6L).apply { busy = false; screen = form; this.done = "Logged £12.50 for lunch." })
        assertNull(done.screen)
        assertEquals("Logged £12.50 for lunch.", done.pastReply)
    }
}
