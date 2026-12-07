package app.brain2.agent.general

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PleasantryTest {
    @Test fun thanksAndGreetingsAreAnsweredWithoutTheModel() {
        assertEquals("You're welcome.", GeneralAgent.pleasantry("Thank you"))
        assertEquals("You're welcome.", GeneralAgent.pleasantry("Thanks, Nodel!"))
        assertEquals("You're welcome.", GeneralAgent.pleasantry("thank you so much."))
        assertEquals("You're welcome.", GeneralAgent.pleasantry("Cheers"))
        assertEquals("Hi! What can I do for you?", GeneralAgent.pleasantry("Hello"))
        assertEquals("Hi! What can I do for you?", GeneralAgent.pleasantry("Good morning, Nodel."))
    }

    @Test fun anythingMoreGoesToTheModel() {
        assertNull(GeneralAgent.pleasantry("Thanks, and what's 2 + 2?"))
        assertNull(GeneralAgent.pleasantry("Hello, how do I boil an egg?"))
        assertNull(GeneralAgent.pleasantry("How are you?"))
        assertNull(GeneralAgent.pleasantry("Thailand"))
    }
}
