package app.nodel.health

import app.nodel.agent.Intent
import app.nodel.agent.RouterRules
import app.nodel.health.HealthRequest.Period
import app.nodel.health.HealthRequest.What
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthRulesTest {
    private fun p(s: String) = HealthRules.parse(s)

    @Test fun loggingFood() {
        assertEquals(HealthRequest.LogFood("two eggs and toast", "breakfast"), p("Log two eggs and toast for breakfast"))
        assertEquals(HealthRequest.LogFood("a slice of pepperoni pizza", "lunch"), p("I had a slice of pepperoni pizza for lunch"))
        assertEquals(HealthRequest.LogFood("a banana", null), p("I just ate a banana"))
        assertEquals(HealthRequest.LogFood("a latte", null), p("track a latte"))
        assertEquals(HealthRequest.LogFood("a chicken salad", "dinner"), p("For dinner I had a chicken salad"))
        assertEquals(HealthRequest.LogFood("a flat white", null), p("Add a flat white to my food diary"))
        assertEquals(HealthRequest.LogFood("porridge with a banana", "breakfast"), p("I had porridge with a banana for breakfast"))
        assertEquals(HealthRequest.LogFood("chicken with rice", null), p("I ate chicken with rice"))
    }

    @Test fun loggingWeight() {
        assertEquals(HealthRequest.LogWeight(68.4), p("I weigh 68.4 kg"))
        assertEquals(HealthRequest.LogWeight(70.0), p("my weight is 70 kilos today"))
        assertEquals(HealthRequest.LogWeight(68.0), p("I weigh 150 lbs"))
    }

    @Test fun questions() {
        assertEquals(HealthRequest.Query(What.CALORIES, Period.TODAY), p("How many calories have I had today?"))
        assertEquals(HealthRequest.Query(What.CALORIES, Period.YESTERDAY), p("how many calories did I eat yesterday"))
        assertEquals(HealthRequest.Query(What.STEPS, Period.TODAY), p("How many steps today?"))
        assertEquals(HealthRequest.Query(What.STEPS, Period.WEEK), p("Did I hit my step goal this week?"))
        assertEquals(HealthRequest.Query(What.BURNED, Period.TODAY), p("How many calories have I burned?"))
        assertEquals(HealthRequest.Query(What.PROTEIN, Period.TODAY), p("How much protein have I had?"))
        assertEquals(HealthRequest.Query(What.MEALS, Period.YESTERDAY), p("What did I eat yesterday?"))
        // "What did I…" about the user's life is the notes' ("gym" made it Health's, which answered with today's step goal);
        // what they ate or weighed stays Health's.
        assertFalse(HealthRules.isHealthTopic("What did I decide about the gym in October?"))
        assertTrue(HealthRules.isHealthTopic("What did I eat on Monday?"))
        assertTrue(HealthRules.isHealthTopic("What did I have for dinner on Monday?"))
        assertTrue(HealthRules.isHealthTopic("How many calories did I burn at the gym?"))
        assertEquals(HealthRequest.Query(What.GOAL, Period.TODAY), p("Am I on track with my calories?"))
        assertEquals(HealthRequest.Query(What.WEIGHT, Period.TODAY), p("Have I lost any weight?"))
        assertEquals(HealthRequest.Open, p("open health"))
    }

    @Test fun lifeQuestionsAndNotesAreNotHealth() {
        listOf("I had lunch with Priya", "I had a meeting for lunch", "What did I eat at Dishoom with Priya?", "What's the next step for the Leeds deck?",
            "Am I on track with the Leeds deck?", "Did I lose my keys?", "Did I walk the dog?", "add a reminder to buy eggs", "Log my mood",
            "Why did I turn down the Leeds job?", "I ate with Tom at the pub", "I had pizza with Priya for dinner", "I ate with my sister", "What are the steps to renew a passport?")
            .forEach { assertNull(it, p(it)) }
    }

    @Test fun addingThingsThatArentFood() {
        listOf("Add milk to my shopping list", "Add lunch with Priya to my calendar tomorrow at 1", "Add Rosa to my contacts", "add a banana to my basket",
            "Record a voice note", "Add this song to my playlist")
            .forEach { assertNull(it, p(it)) }
        assertEquals(HealthRequest.LogFood("a banana", "snack"), p("Add a banana for a snack"))
    }

    @Test fun routerSendsHealthToTheHealthAgent() {
        val names = listOf("priya", "tom", "leeds")
        listOf("How many calories today?", "I had pizza for lunch", "I weigh 68 kg", "How many steps today?")
            .forEach { assertEquals(it, Intent.HEALTH, RouterRules.quick(it, names)) }
        listOf("Remind me to call Daniel tomorrow at 6", "Turn on the flashlight", "Find my blood test letter", "What did I eat at Dishoom with Priya?")
            .forEach { assertNotEquals(it, Intent.HEALTH, RouterRules.quick(it, names)) }
    }

    @Test fun openHealthQuestionsGoToTheHealthAgentWithItsLog() {
        val names = listOf("priya", "tom", "leeds", "mum")
        listOf("What should I have for dinner?", "Is pizza healthy?", "How's my diet this week?", "Give me a high protein snack idea",
            "Am I eating enough fibre?", "How can I lose weight faster?", "Was my lunch too big?")
            .forEach { assertEquals(it, Intent.HEALTH, RouterRules.quick(it, names)) }
        listOf("When did I last go to the gym?", "What did Priya eat at the party?", "Did I have lunch with Mum on Sunday?",
            "Did I walk the dog?", "Remind me to eat at 1pm", "Who did I have dinner with on Friday?")
            .forEach { assertNotEquals(it, Intent.HEALTH, RouterRules.quick(it, names)) }
    }

    // When or where a meal is, and a family member's meal, is an event: not the user's food.
    @Test fun aMealAsAnEventIsNotFood() {
        assertFalse(HealthRules.isHealthTopic("When is Mum's 60th lunch?"))
        assertFalse(HealthRules.isHealthTopic("Where is dinner on Friday?"))
        assertFalse(HealthRules.isHealthTopic("What do I need to bring to Mum's birthday lunch?"))
        assertTrue(HealthRules.isHealthTopic("How many calories were in my lunch?"))
        assertTrue(HealthRules.isHealthTopic("What should I eat for dinner to hit my protein goal?"))
    }
}
