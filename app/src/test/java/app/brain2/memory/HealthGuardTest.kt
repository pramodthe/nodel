package app.brain2.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/** What leaves out health notes from text bound for the cloud. */
class HealthGuardTest {
    private val guard = HealthGuard(listOf("Rx: Zolvex", "Take one each morning with food"), listOf("Zolvex"))

    @Test fun aHealthNotesLinesAreLeftOutWhereverTheyComeBack() {
        val result = """
            [2026-11-29 | note-3 #0] user: I live in Tokyo
            [2026-11-29 | note-7 #0] user: Rx: Zolvex
            Take one each morning with food.
            [2026-11-29 | note-4 #0] user: My sister is Anna
        """.trimIndent()
        assertEquals("[2026-11-29 | note-3 #0] user: I live in Tokyo\n[2026-11-29 | note-4 #0] user: My sister is Anna", guard.strip(result))
    }

    @Test fun healthWordsAndNamesOnlyHealthNotesMentionAreLeftOut() {
        assertEquals("- user RESIDES_AT Tokyo", guard.strip("- user RESIDES_AT Tokyo\n- user TAKES zolvex\n- user ALLERGIC_TO peanuts"))
        // Short or ordinary lines that happen to share words stay.
        assertEquals("Take a walk", guard.strip("Take a walk"))
    }

    @Test fun aPreferenceUnderAHealthCategoryIsLeftOut() {
        val prefs = "- [diet_health] takes Keppra in the evening, since 2026-09-09\n- [transport] prefers walking to work"
        assertEquals("- [transport] prefers walking to work", guard.strip(prefs))
    }

    @Test fun aNameOtherNotesMentionIsNotHealthOnly() {
        val others = listOf("About me: I'm Maya Hart. I live in Brighton.", "Lunch with Priya")
        assertEquals(listOf("Keppra"), HealthGuard.healthOnly(listOf("Keppra", "Maya Hart"), others))
    }

    @Test fun withoutHealthNotesOnlyHealthWordsAreLeftOut() {
        assertEquals("Anna lives in Lewes", HealthGuard.WORDS_ONLY.strip("Anna lives in Lewes\nMy GP is Dr Shah"))
    }
}
