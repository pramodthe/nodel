package app.nodel.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cues on the gold sets' own sentences (kept) and on Maya's false facts (dropped). */
class FactCuesTest {
    private fun ok(text: String, s: String, t: String, o: String) = FactCues.supports(text, s, t, o)

    @Test fun theGoldSetsFactsKeepTheirCues() {
        assertTrue(ok("Big news: I left Acme last week and joined Google.", "user", "EMPLOYED_BY", "Google"))
        assertTrue(ok("Kenji quit Sony and now works for Nintendo.", "Kenji", "EMPLOYED_BY", "Nintendo"))
        assertTrue(ok("My friend Ingrid works there.", "Ingrid", "EMPLOYED_BY", "Bluefin Labs"))
        assertTrue(ok("My sister Anna said the Kyoto National Museum is worth a visit.", "Anna", "RECOMMENDED", "Kyoto National Museum"))
        assertTrue(ok("I gave the Kindle to my brother Sam.", "Sam", "OWNS", "Kindle"))
        assertTrue(ok("I gave the Kindle to my brother Sam.", "Sam", "SIBLING_OF", "user"))
        assertTrue(ok("I take metformin every morning.", "user", "USES", "metformin"))
        assertTrue(ok("My daughter Lily goes to Greenfield Primary School.", "user", "PARENT_OF", "Lily"))
        assertTrue(ok("Alex is my partner now.", "Alex", "PARTNER_OF", "user"))
        assertTrue(ok("That's my sister Anna.", "Anna", "SIBLING_OF", "user"))
        assertTrue(ok("We booked the Granvia for 5 nights.", "user", "BOOKED", "Granvia"))
        assertTrue(ok("Actually I love spicy food now.", "user", "LIKES", "spicy food"))
        assertTrue(ok("Honestly I don't like sushi anymore.", "user", "DISLIKES", "sushi"))
        assertTrue(ok("I moved to Bristol in October.", "user", "RESIDES_AT", "Bristol"))
        assertTrue(ok("My cousin Luca lives in Milan.", "Luca", "RESIDES_AT", "Milan"))
        assertTrue(ok("Mrs Okoye at number 39 has the spare key, in case I lock myself out again.", "Mrs Okoye", "RESIDES_AT", "number 39"))
        assertTrue(ok("Lily changed schools; she's at Oakwood Academy now.", "Lily", "MEMBER_OF", "Oakwood Academy"))
        assertTrue(ok("Dr. Patel at Northgate Surgery is my GP.", "Dr. Patel", "MEMBER_OF", "Northgate Surgery"))
        assertTrue(ok("Registered properly with Preston Park Surgery.", "user", "MEMBER_OF", "Preston Park Surgery"))
        assertTrue(ok("My wife Priya and I visited Paris in May.", "user", "VISITED", "Paris"))
        assertTrue(ok("This winter we want to visit Vienna.", "user", "PLANS_TO_VISIT", "Vienna"))
        assertTrue(ok("Dr. Okafor at Riverside Clinic is my doctor.", "Dr. Okafor", "EMPLOYED_BY", "Riverside Clinic"))
        assertTrue(ok("Dr. Patel at Northgate Surgery is my GP.", "Dr. Patel", "EMPLOYED_BY", "Northgate Surgery"))
    }

    @Test fun mayasFalseFactsLoseThem() {
        val lab = "SAMPLE REPORT - fictional data. Not a real patient.\nSussex Pathology\nBlood Sciences, Royal Sussex County Hospital, Brighton\nSodium | 139 | mmol/L | 133 - 146"
        assertFalse(ok(lab, "user", "EMPLOYED_BY", "Sussex Pathology"))
        assertFalse(ok(lab, "user", "EMPLOYED_BY", "Royal Sussex County Hospital"))
        assertFalse(ok(lab, "user", "OWNS", "Sodium"))
        assertFalse(ok("Cancelled the gym. I'll walk to work along the seafront instead. Bike's in for a service at pedal works.", "user", "EMPLOYED_BY", "pedal works"))
        assertFalse(ok("Woke up on the bathroom floor around 7, Mum says it was probably a seizure. Messaged Tom that I'd be offline until tomorrow.", "user", "PARENT_OF", "Tom"))
        assertFalse(ok("Daniel rang. His sister is called Rosa.", "Rosa", "RELATIVE_OF", "user"))
        assertFalse(ok("Tom was really kind about Wednesday.", "user", "RECOMMENDED", "Tom"))
        assertFalse(ok("Bilirubin | 9 | umol/L | (0-21)", "user", "GAVE", "Bilirubin"))
        assertFalse(ok("Cancelled the gym. I'll walk to work along the seafront instead.", "user", "EMPLOYED_BY", "pedal works"))
        assertFalse(ok("Kettle 1.7L stainless £32.00", "user", "BOOKED", "kettle"))
        assertFalse(ok("Tom took the Leeds answer better than I expected.", "Jonah", "LIKES", "Tom"))
        assertFalse(ok("Halloween on the sofa with soup, very rock and roll.", "Halloween", "INVOLVED", "soup"))
        assertFalse(ok("Blood Sciences, Royal Sussex County Hospital, Brighton", "Sussex Pathology", "PARTNER_WITH", "Blood Sciences"))
        assertFalse(ok("Brighton Health Diagnostics\nHaematology & Clinical Chemistry\nName: HART, Maya", "user", "MEMBER_OF", "Brighton Health Diagnostics"))
        assertFalse(ok("UREA & ELECTROLYTES | | | |\nSodium | 140 | mmol/L", "user", "WORKS_IN", "UREA & ELECTROLYTES"))
        assertFalse(ok("Vitamin D, 25-Hydroxy | 38 | nmol/L | 50 - 125", "user", "INTERESTED_IN", "Vitamin D"))
        assertFalse(ok("Woke up on the bathroom floor around 7.", "user", "VISITED", "bathroom floor"))
        assertFalse(ok("Dr A. Okafor, Consultant Neurologist, Fernhill Neurology Clinic", "user", "EMPLOYED_BY", "Fernhill Neurology Clinic"))
    }

    @Test fun mayasTrueFactsKeepThem() {
        assertTrue(ok("Northlight is opening a Leeds studio in the summer and he wants me to go up and lead the design team.", "user", "EMPLOYED_BY", "Northlight"))
        assertTrue(ok("Aunt Carol, Mum's younger sister, wants to throw Mum a surprise lunch.", "Aunt Carol", "RELATIVE_OF", "user"))
        assertTrue(ok("Gave blood for the first time at the donor centre.", "user", "GAVE", "blood"))
        assertTrue(ok("Took my Keppra late, at 11 instead of 8.", "user", "OWNS", "Keppra"))
        assertTrue(ok("Told HR I'm allergic to penicillin.", "user", "ALLERGIC_TO", "penicillin"))
        assertTrue(ok("Coffee at the Bond Street café with Priya. Her friend Daniel joined us — he's a sound engineer, really funny.", "user", "LIKES", "Daniel"))
        assertTrue(ok("Priya and I are going to take it together — £575 each is fine, and living with my best friend will be fun.", "user", "LIKES", "Priya"))
        assertTrue(ok("Maya Hart, Flat 3, 41 Ditchling Rise, Brighton", "user", "RESIDES_AT", "Flat 3"))
        assertTrue(ok("SEAFRONT DENTAL PRACTICE\nAppointment card\nDentist: Dr L. Mensah\nTo change your appointment, call", "Dr Mensah", "EMPLOYED_BY", "SEAFRONT DENTAL PRACTICE"))
    }
}
