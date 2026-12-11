package app.nodel.places

import app.nodel.agent.loop.LoopRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** What's said on arriving at a place ([PlaceRules]), with records like Maya's. */
class PlaceRulesTest {
    private val now = LocalDateTime.of(2026, 12, 11, 17, 30)
    private val items = LoopRules.Items(
        appointments = listOf(LoopRules.Appointment(148, "Next check-up", LocalDateTime.of(2026, 12, 29, 10, 0), "medical",
            "Appointment card for Maya Hart at SEAFRONT DENTAL PRACTICE")),
        repeats = listOf(
            LoopRules.Repeat("med:lev", "Levetiracetam", LocalDate.of(2026, 12, 18), ordered = false, pharmacy = "BOOTS PHARMACY | North Street"),
            LoopRules.Repeat("med:vitd", "Colecalciferol", LocalDate.of(2027, 2, 20), ordered = false, pharmacy = "Boots Pharmacy"),
        ),
    )

    @Test fun aRepeatDueFromThatPharmacy() {
        val m = PlaceRules.message(1, "Boots Pharmacy", items, emptyList(), now)!!
        assertEquals("place:1:2026-12-11", m.key)
        assertEquals("You're near Boots Pharmacy", m.title)
        // The one due within two weeks, not February's.
        assertEquals("Your Levetiracetam repeat is due on Fri 18 Dec.", m.text)
    }

    @Test fun anAppointmentThereAndToDosThatNameIt() {
        assertEquals("Your next appointment here: Next check-up, on Tue 29 Dec at 10 am.",
            PlaceRules.message(2, "Seafront Dental Practice", items, emptyList(), now)!!.text)
        assertEquals("To do here: buy a spare bulb at Lighthouse.",
            PlaceRules.message(3, "Lighthouse Home Store", items, listOf("buy a spare bulb at Lighthouse", "call Mum"), now)!!.text)
    }

    @Test fun nothingDueThereSaysNothing() {
        assertNull(PlaceRules.message(4, "Waitrose", items, listOf("call Mum"), now))
        // An ordered repeat is in hand.
        val ordered = items.copy(repeats = items.repeats.map { it.copy(ordered = true) })
        assertNull(PlaceRules.message(1, "Boots Pharmacy", ordered, emptyList(), now))
    }

    @Test fun aPlaceIsNamedByItsDistinctiveWords() {
        assertTrue(PlaceRules.names("Boots Pharmacy", "BOOTS PHARMACY | North Street, Brighton"))
        assertTrue(PlaceRules.names("Seafront Dental Practice", "Appointment card at SEAFRONT DENTAL PRACTICE"))
        assertFalse(PlaceRules.names("Boots Pharmacy", "Lloyds Pharmacy"))       // "pharmacy" alone isn't Boots
        // A limit: a word is a word, so a to-do "buy new boots for winter" would be said at Boots Pharmacy too.
        assertTrue(PlaceRules.names("Boots Pharmacy", "new boots for winter"))
    }

    @Test fun aPlaceReminderGoesWhenTheBudgetIsSpentButNotInQuietHours() {
        fun msg(job: String) = app.nodel.agent.loop.OutboxMessage(key = "$job:1", job = job, title = job, text = "", actLabel = "", act = "",
            actTitle = "", why = "", createdAt = 0)
        val queued = listOf(msg("repeat"), msg(app.nodel.agent.loop.Loop.PLACE))
        val evening = LocalDateTime.of(2026, 12, 11, 17, 30)
        assertEquals(listOf("place"), app.nodel.agent.loop.Pacing.decide(queued, evening, 1, sentToday = 3, budget = 3).post.map { it.job })
        assertTrue(app.nodel.agent.loop.Pacing.decide(queued, LocalDateTime.of(2026, 12, 11, 23, 0), 1, sentToday = 3, budget = 3).post.isEmpty())
    }
}
