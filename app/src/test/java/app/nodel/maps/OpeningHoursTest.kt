package app.nodel.maps

import app.nodel.maps.OpeningHours.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** OpenStreetMap's opening hours ([OpeningHours]): open or closed at a time, and when that changes. */
class OpeningHoursTest {
    // Monday 14 December 2026 … Sunday 20 December 2026.
    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private fun say(hours: String, t: LocalDateTime) = OpeningHours.status(hours, t)?.let { OpeningHours.say(it, t) }

    @Test fun `days, times and a day off`() {
        val h = "Mo-Fr 08:00-18:00; Sa 09:00-17:00; Su off"
        assertEquals(Status(true, at(14, 18)), OpeningHours.status(h, at(14, 12)))
        assertEquals("open now, until 18:00", say(h, at(14, 12)))
        assertEquals("closed now; it opens at 08:00 tomorrow", say(h, at(14, 19)))
        assertEquals("closed now; it opens at 09:00 today", say(h, at(19, 7)))
        assertEquals("closed now; it opens at 08:00 on Monday", say(h, at(19, 18)))
        assertEquals("closed now; it opens at 08:00 tomorrow", say(h, at(20, 12)))
    }

    @Test fun `two spans a day, a lunch break, and a later rule replacing an earlier one`() {
        val h = "Mo-Sa 09:00-12:30,13:30-17:30; We 09:00-12:30"
        assertEquals("closed now; it opens at 13:30 today", say(h, at(14, 13)))
        assertEquals("closed now; it opens at 09:00 tomorrow", say(h, at(16, 14)))
    }

    @Test fun `past midnight, around the clock, and holidays left out`() {
        val pub = "Mo-Th 12:00-23:00; Fr-Sa 12:00-02:00; Su 12:00-22:30"
        assertEquals("open now, until 02:00", say(pub, at(18, 23, 30)))
        assertEquals("open now, until 02:00", say(pub, at(19, 1)))
        assertEquals("closed now; it opens at 12:00 today", say(pub, at(19, 3)))
        assertEquals("open now, all day and night", say("24/7", at(14, 3)))
        assertEquals("open now, all day and night", say("Mo-Su 00:00-24:00", at(16, 3)))
        assertEquals("open now, until 17:30", say("Mo-Fr 09:00-17:30; PH off", at(14, 10)))
        assertEquals("open now, until 17:00", say("Mo-Fr, PH 09:00 - 17:00", at(14, 10)))
    }

    @Test fun `hours it can't read`() {
        assertNull(OpeningHours.status("Mo-Fr 09:00-17:00, Sa 10:00-16:00", at(14, 10)))
        assertNull(OpeningHours.status("sunrise-sunset", at(14, 10)))
        assertNull(OpeningHours.status("Dec 24 off", at(14, 10)))
        assertNull(OpeningHours.status("", at(14, 10)))
        assertNull(OpeningHours.openNow(null))
    }

    @Test fun `the follow-up's reply`() {
        val p = Maps.Near("Ross Pharmacy", "pharmacy", 0.0, 0.0, 500.0, 580.0, "Mo-Fr 09:00-18:00; Sa 09:00-13:00")
        assertEquals("By its hours on your map, Ross Pharmacy is closed now; it opens at 09:00 on Monday. They're OpenStreetMap's, so they " +
            "can be out of date.", NearbyFollowRules.open(p, at(19, 14)))
        assertEquals("Your map has no opening hours for Ross Pharmacy, so I can't tell whether it's open. Ask for directions and Google Maps " +
            "shows its hours, when you're online.", NearbyFollowRules.open(p.copy(hours = null), at(19, 14)))
        assertEquals("Your map has Ross Pharmacy's hours as “by appointment”, but I can't tell from them whether it's open now.",
            NearbyFollowRules.open(p.copy(hours = "by appointment"), at(19, 14)))
    }
}
