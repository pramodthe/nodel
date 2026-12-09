package app.nodel.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentReplyModelTest {
    private val invoices = "Halcyon paid you £1,800: £1,800 on 28 July 2026. You invoiced Halcyon £2,750 in total: #014 £1,800 (paid 28 July 2026) " +
        "and #017 £950 (unpaid, due 14 November 2026)."

    @Test fun aReplyThatCopiesTheValuesPasses() {
        // A name from the question the facts don't hold (phone run, 9 December 2026).
        val deposit = "- You paid Rosa £150 on 4 November 2026; for: Your half of the holding deposit."
        val people = listOf("Daniel", "Rosa", "Tom", "Dr Okafor")
        assertEquals("named: Daniel", AgentReplyModel.problem(deposit, "Daniel told Rosa that you paid £150 on 4 November 2026 for your half of the holding deposit.",
            "What did Daniel tell Rosa about the deposit?", people))
        // Not people: a place, a day, a title, the question's first word.
        assertNull(AgentReplyModel.problem("- Your share of the rent: £575 a month.", "Your share of the Kemp Town rent is £575.", "What's my share of the Kemp Town rent?", people))
        assertNull(AgentReplyModel.problem("- Rosa promised you: hold it for you, by Saturday 31 October 2026.", "Rosa said she would hold the flat until Saturday 31 October 2026.",
            "Until when did Rosa say she'd hold the flat?", people))
        assertNull(AgentReplyModel.problem(deposit, "You paid Rosa £150 on 4 November 2026 for your half of the holding deposit.", "How much did I pay Rosa?"))
        assertNull(AgentReplyModel.problem(invoices, "Halcyon hasn't paid invoice #017 for £950; it's due on 14 November 2026."))
    }

    @Test fun aChangedOrAddedValueFails() {
        val hba1c = "Your HbA1c was 39 mmol/mol on 11 November 2026 (Sussex Pathology), inside the lab's range (20–41)."
        assertEquals("changed: 270", AgentReplyModel.problem(hba1c, "Yes, 39 mmol/mol is within 20–41 (about 270 mg/dL)."))
        val lock = "Your lock combination is four seven one nine (4719) (from your note of 21 June 2026)."
        assertTrue(AgentReplyModel.problem(lock, "Your bike lock combination is 4-7-1-9.")!!.startsWith("changed"))
        assertTrue(AgentReplyModel.problem(invoices, "You invoiced Halcyon £3,650 in total.")!!.startsWith("changed"))
    }

    @Test fun aRefusalIsKeptAndNotIntroduced() {
        assertTrue(AgentReplyModel.refusal("I don't have the pharmacy that dispensed your Colecalciferol: it is on a prescription from Preston Park Surgery."))
        assertEquals("refused", AgentReplyModel.problem(invoices, "I don't have that in your records."))
        assertEquals("empty", AgentReplyModel.problem(invoices, " "))
    }

    @Test fun aNumberMustBeAWholeNumberOfTheOutput() {
        val found = "Levetiracetam 500 mg tablets: “Take one tablet twice daily”. 56 dispensed on 20 November 2026 by Boots Pharmacy."
        assertEquals("changed: 2", AgentReplyModel.problem(found, "You got 2 levetiracetam tablets last time, with 56 dispensed."))
        assertNull(AgentReplyModel.problem(found, "You got 56 tablets on 20 November 2026."))
    }

    @Test fun aNoteIsSaidToTheUser() {
        assertEquals("Paid Rosa your half of the holding deposit, £150.", AgentReplyModel.toYou("Paid Rosa my half of the holding deposit, £150."))
        assertEquals("Priya and you are going to take it together. You'll walk to work.", AgentReplyModel.toYou("Priya and I are going to take it together. I'll walk to work."))
        assertEquals("He says he'll pay you back on payday, the 28th.", AgentReplyModel.toYou("He says he'll pay me back on payday, the 28th."))
        assertEquals("Your NHS number. Mum and Emma met you.", AgentReplyModel.toYou("My NHS number. Mum and Emma met me."))
    }

    @Test fun valuesAreWholeTokens() {
        assertEquals(listOf("39", "11", "2026"), AgentReplyModel.values("Your HbA1c was 39 on 11 November 2026."))
        assertEquals(listOf("HM-55821-C", "maya.example@example.com"), AgentReplyModel.values("Policy HM-55821-C, email maya.example@example.com."))
    }
}
