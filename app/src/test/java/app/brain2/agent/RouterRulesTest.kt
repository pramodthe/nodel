package app.brain2.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterRulesTest {
    private val names = listOf("priya", "daniel", "tom", "rosa", "dr okafor", "okafor", "keppra", "leeds")
    private fun r(s: String) = RouterRules.quick(s, names)

    @Test fun deviceCommands() {
        listOf("Turn on the flashlight", "turn on a light", "Set an alarm for 6:30", "What's on my calendar tomorrow?", "Call my mum",
            "Text Daniel I'm running late", "navigate to the station", "pause the music", "write an email to Tom about Friday",
            "Let Priya know I'm 10 minutes late", "ask Tom if he's free on Friday")
            .forEach { assertEquals(it, Intent.DEVICE, r(it)) }
    }

    @Test fun actionsStayWithTheExistingAgent() {
        listOf("Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced", "I've paid Priya back")
            .forEach { assertEquals(it, Intent.BRAIN2_ACTION, r(it)) }
    }

    @Test fun retrievalIsMemoryNeverDevice() {
        listOf("Find the photo of my blood test letter", "Show me the receipt for the kettle", "Where's my Argos receipt",
            "pull up the scan of my prescription", "show me my voice notes from Friday", "open the letter from the clinic")
            .forEach { assertEquals(it, Intent.MEMORY, r(it)) }
        assertEquals(Intent.DEVICE, r("Take a photo"))
        assertEquals(Intent.DEVICE, r("Show Brighton Pier on the map"))
        assertEquals(Intent.DEVICE, r("show me my alarms"))
    }

    @Test fun memoryQuestions() {
        listOf("Why did I turn down the Leeds job?", "Who is Priya?", "When did I call Daniel?", "How is Tom connected to Rosa?",
            "What did I spend money on recently?", "What is Keppra for?")
            .forEach { assertEquals(it, Intent.MEMORY, r(it)) }
    }

    @Test fun generalQuestions() {
        listOf("What's the capital of Peru?", "Tell me a joke", "hi", "Thanks!", "Who invented the telephone?", "how many ml in a cup",
            "Write a poem about the sea", "Translate good morning into Spanish", "12*7")
            .forEach { assertEquals(it, Intent.GENERAL, r(it)) }
    }

    @Test fun ambiguousGoesToTheModel() {
        assertNull(r("When is the dentist?"))
        assertNull("a statement, not a question", r("Priya's birthday is on the 3rd of March"))
        assertEquals(Intent.DEVICE, r("I want to wake up at half six"))
        assertNull(r("Is it going to rain"))
    }
}
