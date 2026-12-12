package app.nodel.form

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormRulesTest {
    // Maya's synthetic details (testdata/maya); never real ones.
    private val maya = FormProfile(name = "Maya Hart", email = "maya.hart@example.com", phone = "07700 900123",
        address = "Flat 2, 14 Marlow Terrace, Brighton BN2 1AB", ids = mapOf("NHS number" to "485 777 3456"))

    private fun f(label: String, inputType: Int = 0, password: Boolean = false, filled: Boolean = false) =
        FormField("f-$label", label, inputType, password, filled)

    @Test fun aRegistrationFormIsFilledFromTheUsersDetails() {
        val plan = FormRules.plan(listOf(f("Full name"), f("Email address"), f("Mobile number"), f("Address line 1"),
            f("Town / City"), f("Postcode"), f("NHS number")), maya).map { (it as FieldPlan.Fill).slot to it.value }
        assertEquals(listOf(Slot.FULL_NAME to "Maya Hart", Slot.EMAIL to "maya.hart@example.com", Slot.PHONE to "07700 900123",
            Slot.ADDRESS_LINE to "Flat 2, 14 Marlow Terrace", Slot.TOWN to "Brighton", Slot.POSTCODE to "BN2 1AB",
            Slot.NHS to "485 777 3456"), plan)
        assertTrue(Slot.NHS.sensitive)
    }

    @Test fun labelsFromIdsAndInputTypesCount() {
        assertEquals(Slot.FIRST_NAME, FormRules.slotOf(f("com.shop:id/firstName")))
        assertEquals(Slot.LAST_NAME, FormRules.slotOf(f("surname")))
        assertEquals(Slot.EMAIL, FormRules.slotOf(f("Contact", inputType = 0x21)))      // text + email address variation
        assertEquals(Slot.PHONE, FormRules.slotOf(f("Contact", inputType = 3)))         // phone class
        assertEquals(Slot.ADDRESS, FormRules.slotOf(f("Home address")))
        assertEquals(Slot.EMAIL, FormRules.slotOf(f("Your details · E-mail")))
    }

    @Test fun passwordsCardsAndCodesAreNeverFilled() {
        for (label in listOf("Password", "Confirm password", "Card number", "Name on card", "CVV", "Sort code", "IBAN",
                "One-time code", "Bank account number", "PIN")) {
            assertEquals(label, Why.NEVER, (FormRules.plan(listOf(f(label)), maya).single() as FieldPlan.Leave).why)
        }
        assertEquals(Why.NEVER, (FormRules.plan(listOf(f("Email", password = true)), maya).single() as FieldPlan.Leave).why)
        assertEquals(Why.NEVER, (FormRules.plan(listOf(f("Secret word", inputType = 0x81)), maya).single() as FieldPlan.Leave).why)
    }

    @Test fun whatNodelCantPlaceOrDoesntKnowIsLeftEmpty() {
        val plan = FormRules.plan(listOf(f("Favourite colour"), f("Address line 2"), f("Company name"), f("Username"),
            f("Passport number"), f("Email", filled = true)), maya).map { (it as FieldPlan.Leave).why }
        assertEquals(listOf(Why.UNKNOWN, Why.UNKNOWN, Why.UNKNOWN, Why.UNKNOWN, Why.MISSING, Why.FILLED), plan)
        assertEquals(Why.MISSING, (FormRules.plan(listOf(f("Email")), FormProfile()).single() as FieldPlan.Leave).why)
    }

    @Test fun addressesSplitAndNumbersMask() {
        assertEquals(FormRules.Address("Flat 2, 14 Marlow Terrace", "Brighton", "BN2 1AB"), FormRules.splitAddress("Flat 2, 14 Marlow Terrace, Brighton BN2 1AB"))
        assertEquals(FormRules.Address("41 Ditchling Rise", "Brighton", null), FormRules.splitAddress("41 Ditchling Rise, Brighton"))
        assertNull(FormRules.splitAddress("41 Ditchling Rise").town)
        assertEquals("•••• 3456", FormRules.mask("485 777 3456"))
        assertNull(FormRules.valueOf(Slot.LAST_NAME, FormProfile(name = "Maya")))
    }
}
