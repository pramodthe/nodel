package app.nodel.retrieval

import app.nodel.agent.Parts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add-on sentences in LFM3's notes answers, from its saved answers (`bench/results/memory/notes-add-ons`). */
class VerifierAddOnsTest {
    @Test fun aSentenceAddedOnWithAlsoIsFound() {
        val a = "You decided not to go for the Kemp Town flat because £1,150 a month on your own is more than half your take‑home pay [1]. " +
            "You also texted Daniel about it but he said no [1]."
        assertEquals(listOf("You also texted Daniel about it but he said no [1]."), Verifier.addOns(a))
        assertEquals(listOf("This also made you feel lighter already [2]."),
            Verifier.addOns("You missed your evening Keppra because you fell asleep on the sofa after a late Halcyon call [1]. This also made you feel lighter already [2]."))
        assertEquals(listOf("Additionally, she needs a £300 holding deposit split between you and Priya by 6 November [6]."),
            Verifier.addOns("You need to return her copy of The Overstory [1]. Additionally, she needs a £300 holding deposit split between you and Priya by 6 November [6]."))
        // "also" as the fourth word.
        assertEquals(1, Verifier.addOns("You missed your evening Keppra last night [2]. Two late doses also occurred on 11 December [5].").size)
    }

    @Test fun aCitationLeftAloneGoesWithItsSentence() {
        // From a phone reply: "…you said yes again [1]. [2]." kept the left-out sentence's citation.
        val a = "You were drained because the Halcyon project kept expanding [1]. The note also mentions you woke up at 1 a.m. [2]."
        assertEquals(listOf("The note also mentions you woke up at 1 a.m.", "[2]."), Verifier.addOns(a))
        assertTrue(Verifier.addOns("You set two alarms at 8:30 p.m. [2].").isEmpty())
    }

    @Test fun theFirstSentenceIsNeverOne() {
        // The note itself says "Also need to return her copy of The Overstory".
        assertTrue(Verifier.addOns("You also need to return her copy of The Overstory [1].").isEmpty())
    }

    @Test fun alsoLaterInTheSentenceIsPartOfTheAnswer() {
        assertTrue(Verifier.addOns("You went to the gig [2]. You and Priya were at Daniel's gig; Rosa was also there [1].").isEmpty())
    }

    @Test fun aTitleOrAnInitialDoesntEndASentence() {
        assertEquals(listOf("Your next appointment with Dr. Okafor is on 12 March 2027 at 10:30 [2].", "She said no driving [4]."),
            Verifier.sentences("Your next appointment with Dr. Okafor is on 12 March 2027 at 10:30 [2]. She said no driving [4]."))
        assertEquals(1, Verifier.sentences("Dr A. Okafor also said no driving until you've been seizure-free for six months [5].").size)
        assertTrue(Verifier.addOns("Dr. Okafor also said no driving until you've been seizure-free for six months [5].").isEmpty())
    }

    @Test fun aQuestionThatAsksTwoThings() {
        assertTrue(Parts.asksTwo("When is my next appointment with Dr. Okafor and what do I want to ask?"))
        assertTrue(Parts.asksTwo("When is the Leeds deck due and what is it for?"))
        assertFalse(Parts.asksTwo("Why did I turn down the Leeds job?"))
        assertFalse(Parts.asksTwo("Did I end up taking the Kemp Town flat, and with whom?"))
    }
}
