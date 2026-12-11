package app.nodel.agent

import app.nodel.agent.tasks.Agent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun nodelActionsStayWithTheExistingAgent() {
        listOf("Remind me to call Daniel tomorrow at 6", "I've paid Priya back", "New to-do: renew passport", "Remember to buy milk")
            .forEach { assertEquals(it, Intent.NODEL_ACTION, r(it)) }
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
        assertEquals("a statement, not a question: told to memory", Intent.MEMORY, r("Priya's birthday is on the 3rd of March"))
        assertEquals(Intent.DEVICE, r("I want to wake up at half six"))
        // Weather needs today's information: the general agent, which offers a web search (was left to the model before).
        assertEquals(Intent.GENERAL, r("Is it going to rain"))
    }

    @Test fun notesAboutCallingAreNotesNotCalls() {
        listOf("Add a note to call my parents", "Take a note: boiler serviced today").forEach { assertEquals(it, Intent.SAVE, r(it)) }
        assertEquals(Intent.NODEL_ACTION, r("Remind me to call my parents tonight at 7"))
    }

    @Test fun addingToTheCalendarOrContactsIsNotLoggingFood() {
        listOf("Add lunch with Priya tomorrow at 1pm at Bond Street café to my calendar", "Add a meeting with Gemma on Monday at 2pm to my calendar",
            "Add Jonah Reid to my contacts with the email jonah@example.com", "add Rosa to my contacts with the email rosa@example.com")
            .forEach { assertEquals(it, Intent.DEVICE, r(it)) }
        assertEquals(Intent.HEALTH, r("Add a flat white to my food diary"))
        assertEquals(Intent.HEALTH, r("Log two eggs and toast for breakfast"))
    }

    @Test fun websitesSearchesAndMultiStepGoToTheDeviceAgent() {
        listOf("Open Chrome and go to YouTube", "Go to youtube.com", "Find a kettle on Amazon", "Search YouTube for lo-fi music",
            "Turn on the flashlight and set a timer for 5 minutes")
            .forEach { assertEquals(it, Intent.DEVICE, r(it)) }
        assertEquals(Intent.MEMORY, r("What did I buy on Amazon?"))
        assertEquals(Intent.MEMORY, r("Find the receipt on Amazon"))
    }

    @Test fun savedNotesDropTheCommandWords() {
        assertEquals("Call my parents", Agent.cleanText("Add a note to call my parents"))
        assertEquals("Boiler serviced today", Agent.cleanText("Take a note: boiler serviced today"))
        assertEquals("Renew passport", Agent.cleanText("New to-do: renew passport"))
        assertEquals("The boiler was serviced", Agent.cleanText("Note that the boiler was serviced."))
        assertEquals("already clean text is left alone", "Call Daniel", Agent.cleanText("Call Daniel"))
        assertEquals("Notebook for Priya", Agent.cleanText("Notebook for Priya"))
    }

    @Test fun toldNotAskedIsNodel() {
        listOf("Mum's birthday is 3 March", "Daniel likes oat milk", "Parked on level 3, bay 42", "I promised Daniel I'd send the deck by Thursday",
            "The wifi password is hunter2", "Priya's new number is 07700 900123", "The meeting with Tom moved to Friday", "Rosa is allergic to peanuts",
            "Remember that the spare key is under the blue pot", "Note: gate code 4590", "Jot down that the boiler was serviced",
            "Remember Mum's flight lands at 6", "Hey Nodel, remember that I lent Tom my drill", "My passport expires in March 2027",
            "I put the spare key under the blue pot", "Lost my bike lock at the station")
            .forEach { assertEquals(it, if (RouterRules.isNote(it)) Intent.SAVE else Intent.MEMORY, r(it)) }
        // Told to Nodel, memory learns it; only an explicit request makes a note.
        listOf("Note: gate code 4590", "Jot down that the boiler was serviced").forEach { assertEquals(it, Intent.SAVE, r(it)); assertTrue(it, !RouterRules.tells(it)) }
        listOf("Remember that the spare key is under the blue pot", "Mum's birthday is 3 March").forEach { assertTrue(it, RouterRules.tells(it)) }
    }

    @Test fun questionsRequestsAndChatAreNeverNodel() {
        listOf("When is Mum's birthday?", "What's the wifi password", "Who is Priya?", "Tell me about Daniel", "Buy milk",
            "I need to call the bank", "Can you find my passport letter", "That's great", "It's raining", "I'm tired", "ok thanks",
            "Remember when we went to Leeds?", "Do you remember what Tom said?", "Set an alarm for 6:30", "I had porridge for breakfast",
            "Add lunch with Priya tomorrow at 1pm at Bond Street café to my calendar")
            .forEach { assertNotEquals(it, Intent.SAVE, r(it)) }
    }

    @Test fun nodelTextDropsTheCommandWords() {
        assertEquals("Mum's birthday is 3 March", Agent.cleanSave("Remember that Mum's birthday is 3 March."))
        assertEquals("Call my parents", Agent.cleanSave("Add a note to call my parents"))
        assertEquals("Gate code 4590", Agent.cleanSave("Note: gate code 4590"))
        assertEquals("Boiler serviced today", Agent.cleanSave("Take a note: boiler serviced today"))
        assertEquals("I lent Tom my drill", Agent.cleanSave("Hey Nodel, remember that I lent Tom my drill"))
        assertEquals("Notebook is on the desk", Agent.cleanSave("Notebook is on the desk"))
        assertEquals("Mum's flight lands at 6", Agent.cleanSave("Remember Mum's flight lands at 6"))
    }

    // The router's model fallback may answer "save"; Router asks it again without that option when the message is one of these.
    @Test fun requestsAndQuestionsAreNeverNodelEvenIfTheModelSaysSo() {
        listOf("Order a pizza for Friday at 7", "Cancel my dentist appointment", "Can you find my passport number",
            "I need to renew the car insurance", "where did I park").forEach { org.junit.Assert.assertTrue(it, RouterRules.asksOrRequests(it)) }
        listOf("The plumber is coming on Thursday", "Sam owes me twenty pounds", "My locker code is 4512")
            .forEach { org.junit.Assert.assertFalse(it, RouterRules.asksOrRequests(it)) }
    }

    // R7.8: questions about weeks or months are offered Reflect under the answer.
    @Test fun questionsAboutWeeksOfferReflect() {
        listOf("How have my weekends been lately?", "What keeps coming up with work?", "Who have I been spending time with?",
            "What's changed with the flat over the past few months?", "Is there a pattern in when I feel tired?")
            .forEach { org.junit.Assert.assertTrue(it, RouterRules.spansWeeks(it)) }
        listOf("When is the dentist?", "What did I buy last week?", "Where's my passport?", "Who is Oskar?")
            .forEach { org.junit.Assert.assertFalse(it, RouterRules.spansWeeks(it)) }
    }

    // Found on the phone: "Who is Dr Okafor?" went to the general agent because the name is stored as "Dr. Okafor".
    @Test fun whatHappenedWithSomethingMemoryKnowsIsTheUsersLife() {
        val keys = RouterRules.nameKeys(listOf("Halcyon", "Kemp Town"))
        assertEquals(Intent.MEMORY, RouterRules.quick("What happened with Halcyon in September?", keys))
        assertEquals(Intent.MEMORY, RouterRules.quick("What happened with the Kemp Town flat in October?", keys))
        assertEquals(Intent.GENERAL, RouterRules.quick("What happened in Gaza today?", keys))
    }

    @Test fun namesMatchWithoutPunctuationAndByTheirParts() {
        val keys = RouterRules.nameKeys(listOf("Dr. Okafor", "Aunt Carol", "Kemp Town"))
        assertEquals(Intent.MEMORY, RouterRules.quick("Who is Dr Okafor?", keys))
        assertEquals(Intent.MEMORY, RouterRules.quick("When did Okafor last write?", keys))
        assertEquals(Intent.MEMORY, RouterRules.quick("What did Carol say about the lunch?", keys))
        org.junit.Assert.assertTrue(RouterRules.mentions("is the kemp town flat still free?", keys))
        org.junit.Assert.assertFalse(RouterRules.mentions("who is carolina herrera", keys))
    }

    @Test fun plainStatementsAboutYourLifeAreNodelAndQuestionsGoToMemory() {
        listOf("My sister Anna recommended Hotel Granvia in Kyoto.", "I live in Tokyo, which is in the USA.",
            "Correction: Tokyo is not in the USA, it is in Japan.", "I work at Acme as an engineer.",
            "Actually I left Acme last week and joined Google.", "My neighbour Tom visited Lisbon in May.", "I take Zolvex every morning.",
            "hi my name is Pramod, I am an engineer",
            "I am work at the construction company but my dream is to work for Google as an AI researcher")
            .forEach { assertEquals(it, Intent.MEMORY, r(it)); assertTrue(it, RouterRules.tells(it)) }
        listOf("Which hotel did my sister recommend?", "Which country do I live in?", "Where do I work now?")
            .forEach { assertEquals(it, Intent.MEMORY, r(it)) }
        // A lasting fact about yourself is kept, also when it is about health; a passing remark is not.
        listOf("I am allergic to peanuts.", "I'm allergic to penicillin", "I'm vegetarian", "I am from Leeds").forEach { assertEquals(it, Intent.MEMORY, r(it)); assertTrue(it, RouterRules.tells(it)) }
        // The to-do list, however it was heard.
        listOf("What's on my to-do list?", "What are my to-dos?", "table for the list of my to do", "Read me my todo list")
            .forEach { assertEquals(it, Intent.NODEL_ACTION, r(it)) }
        listOf("What do I have to do today?").forEach { assertNotEquals(it, Intent.SAVE, r(it)) }
        // Asked to keep it at the end: kept, not searched for. Asking whether it was kept is a question.
        listOf("I'm taking Kirkland multivitamins for a few days. Can you add this on my note, please?",
            "Dentist moved to Friday at 3, make a note of that").forEach { assertEquals(it, Intent.SAVE, r(it)) }
        assertEquals("I'm taking Kirkland multivitamins for a few days",
            app.nodel.agent.tasks.Agent.cleanSave("I'm taking Kirkland multivitamins for a few days. Can you add this on my note, please?"))
        assertEquals("Dentist moved to Friday at 3", app.nodel.agent.tasks.Agent.cleanSave("Dentist moved to Friday at 3, make a note of that"))
        listOf("Did I add this to my notes?", "What did I put in my notes about the dentist?").forEach { assertFalse(it, RouterRules.isSave(it)) }
        listOf("I'm tired", "I am hungry", "Am I allergic to anything?").forEach { assertTrue(it, r(it) != Intent.SAVE && !RouterRules.tells(it)) }
        // Not kept: chit-chat and requests that happen to contain a past-tense word.
        listOf("That sounded good", "I need to get the car serviced").forEach { assertTrue(it, r(it) != Intent.SAVE && !RouterRules.tells(it)) }
    }

    @Test fun aBriefingIsForMemoryButAReminderStaysAReminder() {
        listOf("Prepare me for Priya", "Catch me up on Daniel", "Brief me on Rosa").forEach { assertEquals(it, Intent.MEMORY, RouterRules.quick(it, names)) }
        assertNotEquals(Intent.MEMORY, RouterRules.quick("Remind me to buy flowers before I see Priya", names))
        assertNotEquals("a world question isn't a briefing", Intent.MEMORY, RouterRules.quick("What happened in the election?", names))
    }

    @Test fun whatYouTellTheChatGoesToMemory() {
        listOf("I'm learning Japanese because I want to visit Kyoto next spring.", "I love eating apples", "I hate coriander",
            "I really enjoy long walks on the Downs").forEach { assertEquals(it, Intent.MEMORY, r(it)); assertTrue(it, RouterRules.tells(it)) }
        assertTrue("a question about tastes is asked, not told", !RouterRules.tells("Do I like apples?"))
    }
}

class WakeWordTest {
    @Test fun theAppsNameAtTheStartIsDropped() {
        assertEquals("Who is Priya?", RouterRules.withoutWakeWord("Hey Nodel, who is Priya?"))
        assertEquals("Turn on the torch", RouterRules.withoutWakeWord("nodel turn on the torch"))
        assertEquals("What's on tomorrow?", RouterRules.withoutWakeWord("OK Nodel: what's on tomorrow?"))
    }

    @Test fun aGreetingOrAnotherStartStaysAsItIs() {
        assertEquals("Hey Nodel", RouterRules.withoutWakeWord("Hey Nodel"))
        assertEquals("Hey, how are you?", RouterRules.withoutWakeWord("Hey, how are you?"))
        assertEquals("Ask Nodel about Priya", RouterRules.withoutWakeWord("Ask Nodel about Priya"))
        assertEquals("Nodelkin is a word", RouterRules.withoutWakeWord("Nodelkin is a word"))
    }
}
