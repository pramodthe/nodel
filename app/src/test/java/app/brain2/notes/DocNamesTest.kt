package app.brain2.notes

import org.junit.Assert.assertEquals
import org.junit.Test

/** Document names: who + what, from the reader's captions and shop names as printed. */
class DocNamesTest {
    private fun n(type: String?, title: String?, merchant: String?) = DocNames.of(type, title, merchant).let { it.title to it.what }

    @Test fun shopPlusKindAndWhatItWasFor() {
        assertEquals("Argos receipt" to "1.7L stainless steel kettle", n("receipt", "Receipt for a 1.7L stainless steel kettle from Argos", "ARGOS"))
        assertEquals("Lighthouse Home Store receipt" to "Desk lamp and bulb", n("receipt", "Receipt for desk lamp and bulb purchase", "LIGHTHOUSE HOME STORE"))
        assertEquals("Lighthouse Home Store warranty" to "Desk lamp", n("warranty", "2-YEAR WARRANTY for a Desk lamp", "LIGHTHOUSE HOME STORE"))
        assertEquals("Waitrose & Partners receipt" to "Groceries", n("receipt", "Receipt for groceries from WAITROSE & PARTNERS", "WAITROSE & PARTNERS"))
        assertEquals("Octopus Energy bill" to "", n("invoice", "Invoice for Octopus Energy", "Octopus Energy"))
        assertEquals("Fernhill Neurology Clinic letter" to "", n("medical", "Medical from Fernhill Neurology Clinic", "Fernhill Neurology Clinic"))
    }

    @Test fun theShopCanComeFromTheCaption() {
        assertEquals("Southern ticket" to "Return journey from Brighton to London Victoria",
            n("ticket", "Southern e-ticket for a return journey from Brighton to London Victoria", "-"))
    }

    @Test fun noShop() {
        assertEquals("Receipt: coffee and cake" to "", n("receipt", "Receipt for coffee and cake", null))
        assertEquals("Lighthouse Home Store" to "", n("photo", "LIGHTHOUSE HOME STORE", null))
        assertEquals("Document" to "", n(null, null, null))
    }

    @Test fun capitalsAreTidiedButShortOnesStay() {
        assertEquals("Boots Pharmacy", DocNames.tidy("BOOTS PHARMACY"))
        assertEquals("NHS Trust", DocNames.tidy("NHS TRUST"))
        assertEquals("McDonald's", DocNames.tidy("McDonald's"))
    }
}
