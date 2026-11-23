package app.brain2.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifierTest {
    private val src = mapOf(
        1 to "(2026-11-02, Purchase) Paid Priya back £40 for the concert — \"Paid Priya back the £40\"",
        2 to "(2026-08-21, Instruction) Take 750mg by 9pm — \"take it by 9pm\"",
        3 to "(2026-05-06, Purchase) Invoice for brand guidelines, £1,800 fixed fee",
        4 to "(2026-11-17, Event) Jonah pays me back on the 28th",
    )

    @Test fun supportedNumbersPass() {
        assertTrue(Verifier.check("You paid Priya back £40 [1]. Take it by 9pm [2].", src).isEmpty())
        assertTrue(Verifier.check("The fee was £1,800 [3].", src).isEmpty())
        assertTrue(Verifier.check("He pays you back on the 28th [4].", src).isEmpty())
        assertTrue(Verifier.check("You paid on 2026-11-02 [1].", src).isEmpty())
    }

    @Test fun unsupportedAmountIsFlagged() = assertEquals(listOf("£45"), Verifier.check("You paid Priya £45 [1].", src))

    @Test fun numberMustBeInTheCitedSourceNotAnother() = assertEquals(listOf("£1,800"), Verifier.check("You paid Priya £1,800 [1].", src))

    @Test fun leftoverTokensAreFlagged() = assertEquals(listOf("[PERSON_3]"), Verifier.check("[PERSON_3] called you [1].", src))

    @Test fun uncitedSentencesAreIgnored() = assertTrue(Verifier.check("Nice to hear from you.", src).isEmpty())
}
