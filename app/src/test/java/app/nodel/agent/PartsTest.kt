package app.nodel.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartsTest {
    private val people = listOf("Rosa", "Daniel", "Priya", "Jonah", "Dr. Okafor", "Gemma")

    @Test fun twoQuestionsSplitAndTheSecondGetsTheName() {
        assertEquals(listOf("What's Rosa's number?", "How much did I pay Rosa?"),
            Parts.of("What's Rosa's number, and how much did I pay her?", people))
        assertEquals(listOf("Who is Daniel?", "What's Daniel's sister's number?"),
            Parts.of("Who is Daniel, and what's his sister's number?", people))
        assertEquals(listOf("What did Priya lend me?", "Have I paid Priya back for the concert?"),
            Parts.of("What did Priya lend me, and have I paid her back for the concert?", people))
    }

    @Test fun aFamilyWordIsThePerson() {
        assertEquals(listOf("What's Mum's number?", "When am I visiting Mum?"), Parts.of("What's Mum's number and when am I visiting her?", people))
    }

    @Test fun herBeforeANounIsWhose() {
        assertEquals(listOf("When did Rosa write?", "What is Rosa's email?"), Parts.of("When did Rosa write and what is her email?", people))
    }

    @Test fun aLeadInAndNoCommaStillSplit() {
        assertEquals(listOf("I'm filling in a form at the surgery: what's my NHS number?", "What medicines am I on?"),
            Parts.of("I'm filling in a form at the surgery: what's my NHS number and what medicines am I on?", people))
    }

    @Test fun twoPeopleNamedLeaveThePronoun() {
        assertEquals(listOf("Did Priya or Rosa call?", "What did she say?"), Parts.of("Did Priya or Rosa call, and what did she say?", people))
    }

    @Test fun oneQuestionStaysWhole() {
        assertNull(Parts.of("What's my blood type and my donor number?", people))
        assertNull(Parts.of("Is my vitamin D getting better or worse?", people))
        assertNull(Parts.of("Did I end up taking the Kemp Town flat, and with whom?", people))
        assertNull(Parts.of("Remind me to call Daniel and ask about the flat", people))
        // A part that leans on the other can't be asked alone.
        assertNull(Parts.of("When is the Leeds deck due and what is it for?", people))
        assertNull(Parts.of("What will my new address be, and what's my share of the rent there?", people))
        // Not a question first: a statement with "and" stays whole.
        assertNull(Parts.of("I paid Rosa and what a relief that was", people))
    }
}
