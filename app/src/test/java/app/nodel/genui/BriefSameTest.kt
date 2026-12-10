package app.nodel.genui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Home's "maybe the same" card ([BriefRules.same]): its question and why, as Maya's memory flagged them. */
class BriefSameTest {
    @Test fun peopleByNameOtherThingsInQuotes() {
        val p = BriefRules.same("e1", "e2", "Tom", "Tom Baker", "person", "Both are linked to Acme.", listOf("Tom Baker works at Acme", "Tom: nothing else known yet"))
        assertEquals("same:e1|e2", p.key)
        assertEquals("Is Tom the same person as Tom Baker?", p.title)
        assertEquals("Both are linked to Acme.\nTom Baker works at Acme\nTom: nothing else known yet", p.reason)
        val e = BriefRules.same("e3", "e4", "appointment", "November appointment", "event", "Both are linked to Dr Okafor.",
            listOf("you took part in appointment", "Okafor's clinic took part in November appointment"))
        assertEquals("Is “appointment” the same event as “November appointment”?", e.title)
        assertEquals("Both are linked to Dr Okafor.\nYou took part in appointment\nOkafor's clinic took part in November appointment", e.reason)
    }
}
