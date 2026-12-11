package app.nodel.places

import app.nodel.places.PlaceFinderRules.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Where a place the user names is ([PlaceFinderRules]), with what Maya's (synthetic) memory holds. */
class PlaceFinderRulesTest {
    private val now = LocalDateTime.of(2026, 12, 11, 17, 30)
    private val maya = PlaceFinderRules.Facts(
        saved = listOf(PlaceFinderRules.Saved("Seafront Dental Practice", 50.8208, -0.1452), PlaceFinderRules.Saved("Waitrose", 50.8256, -0.1585)),
        known = listOf(
            PlaceFinderRules.Known("SEAFRONT DENTAL PRACTICE", organisation = true),
            PlaceFinderRules.Known("Boots Pharmacy", organisation = true, at = listOf("Brighton", "North Street")),
            PlaceFinderRules.Known("WAITROSE & PARTNERS", organisation = true, at = listOf("Western Road")),
            PlaceFinderRules.Known("Preston Park Surgery", organisation = true),
            PlaceFinderRules.Known("seafront", organisation = false),
            PlaceFinderRules.Known("Brighton", organisation = false),
        ),
        homes = listOf(
            // Memory ended the old flat the day she wrote about the new one; she lives there until 9 January.
            PlaceFinderRules.Home("user", "Flat 3, 41 Ditchling Rise, Brighton", LocalDate.of(2026, 6, 3), LocalDate.of(2026, 11, 20)),
            PlaceFinderRules.Home("user", "Flat 3", LocalDate.of(2026, 11, 10), null),
            PlaceFinderRules.Home("user", "Flat 2, 14 Marlow Terrace, Brighton", LocalDate.of(2027, 1, 9), null),
            PlaceFinderRules.Home("Aunt Carol", "Hove", LocalDate.of(2026, 4, 23), null),
        ),
        people = listOf(PlaceFinderRules.Person(listOf("Priya")), PlaceFinderRules.Person(listOf("Aunt Carol", "Carol"))),
        appointments = listOf(PlaceFinderRules.Appointment("Appointment card for Maya Hart at SEAFRONT DENTAL PRACTICE", LocalDateTime.of(2026, 12, 29, 10, 0))),
    )

    private fun found(phrase: String) = PlaceFinderRules.find(phrase, maya, now) as Result.Found

    @Test fun `my dentist is the saved practice, by its coordinates`() {
        val r = found("my dentist")
        assertEquals("Seafront Dental Practice", r.label)
        assertEquals("50.820800,-0.145200", r.maps)
    }

    @Test fun `a kind of place memory knows only by name goes with the user's town`() {
        assertEquals("Preston Park Surgery, Brighton", found("my GP").maps)
    }

    @Test fun `a name memory knows takes the places its facts give, street first`() {
        val r = PlaceFinderRules.find("Boots", maya, now) as Result.Found
        assertEquals("Boots Pharmacy, North Street, Brighton", r.maps)
        assertTrue(r.why.contains("from your notes"))
    }

    @Test fun `a saved place stands for the business memory knows under a longer name`() {
        assertEquals("50.825600,-0.158500", found("Waitrose & Partners").maps)
    }

    @Test fun `home is the latest address that started, though memory ended it early`() {
        assertEquals("Flat 3, 41 Ditchling Rise, Brighton", found("home").maps)
        assertEquals("Flat 2, 14 Marlow Terrace, Brighton", found("my new flat").maps)
    }

    @Test fun `the next appointment is at the place its card names`() {
        assertEquals("Seafront Dental Practice", found("my next appointment").label)
        assertNull(PlaceFinderRules.find("my appointment tomorrow", maya, now))
    }

    @Test fun `someone's home without an address is said, not sent to Maps`() {
        assertTrue(PlaceFinderRules.find("Priya's", maya, now) is Result.Missing)
        val carol = found("Carol's house")
        assertEquals("Hove", carol.maps)
        assertTrue(carol.why.contains("not the address"))
    }

    @Test fun `places Nodel doesn't know, or adds nothing to, go to Maps as typed`() {
        assertNull(PlaceFinderRules.find("the Royal Pavilion", maya, now))
        assertNull(PlaceFinderRules.find("McDonald's", maya, now))
        assertNull(PlaceFinderRules.find("the seafront", maya, now))
        assertNull(PlaceFinderRules.find("Brighton", maya, now))
    }
}
