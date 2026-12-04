package app.brain2.core.privacy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Symptoms and medicine names count as health, so they stay on the phone and out of cloud requests. */
class HealthWordsSymptomsTest {
    @Test fun symptomsAndMedicines() {
        listOf("I take ibuprofen when my knee hurts after running.", "I've had a headache all day", "sore throat again",
            "my ankle is swollen", "she's on amoxicillin", "started atorvastatin last month", "two paracetamol",
            "I use an inhaler for the gym").forEach { assertTrue(it, HealthWords.matches(it)) }
    }

    @Test fun everydayWordsDoNot() {
        listOf("My favourite ramen place is Ippudo near the station.", "I'm teaching a class in April",
            "We went hiking in the Blue Mountains", "I like apple", "He bought a new bicycle").forEach { assertFalse(it, HealthWords.matches(it)) }
    }
}
