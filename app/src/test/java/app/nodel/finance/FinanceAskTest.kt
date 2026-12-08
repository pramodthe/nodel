package app.nodel.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinanceAskTest {
    private val names = listOf("Jonah", "Priya", "Halcyon", "Rosa", "Argos", "Lighthouse Home Store", "Octopus Energy")
    private fun args(q: String) = FinanceAsk.args(q.lowercase(), names)

    @Test fun aQuestionNamesWhoItIsAboutFromTheGraph() {
        assertEquals("Jonah", args("When will Jonah pay me back?").who)
        assertEquals("Halcyon", args("How much has Halcyon paid me so far?").who)
        assertEquals("Lighthouse Home Store", args("What did my Lighthouse Home Store receipt from 14 November come to?").who)
        assertEquals(11, args("What did my Lighthouse Home Store receipt from 14 November come to?").month)
    }

    @Test fun anUnknownPlaceAnInvoiceAndATopic() {
        assertEquals("Tesco", args("How much did I spend at Tesco?").placeAsked)
        assertNull(args("How much did I spend at Argos?").placeAsked)
        assertEquals("017", args("When was invoice #017 due?").invoice)
        assertEquals("015", args("How much was invoice #015?").invoice)
        assertEquals(listOf("thank-you", "book"), args("How much did the thank-you book cost?").topic)
        assertTrue("water" in args("When is my water bill due?").topic)
        assertEquals(listOf("kemp", "town"), args("What will my share of the Kemp Town rent be?").topic)
    }

    @Test fun theWordsSayWhichWayADebtRuns() {
        for (q in listOf("is anyone due to pay me back?", "who owes me money?", "how much did i lend priya?", "when will jonah pay me back?"))
            assertTrue(q, FinanceAsk.TO_ME.containsMatchIn(q) && !FinanceAsk.BY_ME.containsMatchIn(q))
        for (q in listOf("did i pay priya back for the concert tickets?", "how much do i owe rosa?"))
            assertTrue(q, FinanceAsk.BY_ME.containsMatchIn(q) && !FinanceAsk.TO_ME.containsMatchIn(q))
        for (q in listOf("am i owed anything by jonah?", "is money owed to me?"))
            assertTrue(q, FinanceAsk.TO_ME.containsMatchIn(q) && !FinanceAsk.BY_ME.containsMatchIn(q))
        val either = "have i settled up with priya?"
        assertTrue(!FinanceAsk.TO_ME.containsMatchIn(either) && !FinanceAsk.BY_ME.containsMatchIn(either))
    }

    @Test fun contractionsAndMoneyWordsAreNotTheTopic() {
        assertEquals(listOf("phone"), args("What's my phone bill?").topic)
        assertEquals(listOf("website", "icons"), args("What was the fee for the website icons?").topic)
    }

    @Test fun moneyWordsMarkAMoneyQuestion() {
        assertTrue(FinanceAsk.MONEY.containsMatchIn("who owes me money?"))
        assertTrue(FinanceAsk.MONEY.containsMatchIn("which regular payments have i cancelled?"))
        assertTrue(!FinanceAsk.MONEY.containsMatchIn("what's my tsh?"))
    }

    @Test fun beingPaidIsIncomeButBeingPaidBackIsADebt() {
        assertTrue(FinanceAsk.EARNING.containsMatchIn("did i get paid for the guidelines?"))
        assertTrue(FinanceAsk.EARNING.containsMatchIn("have i been paid for the website icons?"))
        assertTrue(!FinanceAsk.EARNING.containsMatchIn("have i been paid back by jonah?"))
    }

    @Test fun aShareSaysEachOrWhoseHalf() {
        assertTrue(FinanceAsk.SHARED.containsMatchIn("priya and i are going to take it together — £575 each is fine"))
        assertTrue(FinanceAsk.SHARED.containsMatchIn("paid rosa my half of the holding deposit, £150."))
        assertTrue(!FinanceAsk.SHARED.containsMatchIn("£1,150 a month on my own is more than half my take-home pay"))
    }
}
