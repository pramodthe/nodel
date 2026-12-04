package app.brain2.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LabRulesTest {
    private val tests = listOf(
        "tsh" to listOf("Thyroid Stimulating Hormone (TSH)", "Thyroid Stimulating Hormone", "TSH"),
        "vitamind" to listOf("Vitamin D, 25-Hydroxy", "Vitamin D", "vitamin D"),
        "sodium" to listOf("Sodium"),
    )

    @Test fun recognisesLabQuestions() {
        assertEquals(LabRules.Ask.Report, LabRules.parse("Show my blood test results", tests))
        assertEquals(LabRules.Ask.Report, LabRules.parse("how were my bloods?", tests))
        assertEquals(LabRules.Ask.Test("tsh"), LabRules.parse("What's my TSH?", tests))
        assertEquals(LabRules.Ask.Test("tsh"), LabRules.parse("Show my Thyroid Stimulating Hormone (TSH) result", tests))
        assertEquals(LabRules.Ask.Explain("vitamind"), LabRules.parse("Explain my vitamin D result", tests))
    }

    @Test fun leavesOtherQuestionsAlone() {
        assertNull(LabRules.parse("How much sodium did I eat today?", tests))
        assertNull(LabRules.parse("Who is Priya?", tests))
        assertNull(LabRules.parse("What do I need to do this week?", tests))
    }
}
