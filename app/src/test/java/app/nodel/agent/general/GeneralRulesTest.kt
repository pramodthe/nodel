package app.nodel.agent.general

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The general agent shows LFM3 a line only when the message calls for it (bench/results/agent/general-replies.md). */
class GeneralRulesTest {
    @Test fun liveDataQuestions() {
        listOf("What is the temperature of Sydney?", "What's the weather in London tomorrow?", "What's the price of Bitcoin?",
            "Who won the football last night?").forEach { assertTrue(it, GeneralAgent.asksLive(it)) }
        listOf("What's the capital of Peru?", "How far away is the moon?", "What's the boiling point of water in Fahrenheit?")
            .forEach { assertFalse(it, GeneralAgent.asksLive(it)) }
    }

    @Test fun healthQuestions() {
        listOf("Is it safe to take ibuprofen with paracetamol?", "How much water should I drink a day?", "What are the symptoms of flu?",
            "What helps a sore throat?").forEach { assertTrue(it, GeneralAgent.asksHealth(it)) }
        listOf("Tell me a joke", "What's a good name for a cat?", "Is it rude to text after 10pm?")
            .forEach { assertFalse(it, GeneralAgent.asksHealth(it)) }
    }

    @Test fun timeQuestions() {
        listOf("How many days until Christmas?", "Today is Monday.", "How many days until New Year?")
            .forEach { assertTrue(it, GeneralAgent.asksTime(it)) }
        listOf("What is the temperature of Sydney?", "Tell me a joke").forEach { assertFalse(it, GeneralAgent.asksTime(it)) }
    }

    @Test fun followUps() {
        listOf("And in French?", "What about Chile?", "Make it shorter", "Why?", "Tell me more")
            .forEach { assertTrue(it, GeneralAgent.followsOn(it)) }
        listOf("What is the temperature of Sydney?", "Give me a synonym for happy", "What do you think about cats?")
            .forEach { assertFalse(it, GeneralAgent.followsOn(it)) }
    }

    @Test fun aboutTheUser() {
        assertTrue(GeneralAgent.aboutUser("How much water should I drink a day?"))
        assertFalse(GeneralAgent.aboutUser("What's the capital of Peru?"))
    }

    @Test fun promptHasOnlyTheLinesAskedFor() {
        val plain = GeneralPrompts.general("What's the capital of Peru?", history = "")
        listOf("Today is", "live data", "doctor", "make up facts", "notes").forEach { assertFalse(it, it in plain) }
        val all = GeneralPrompts.general("x", history = "User: a\nNodel: b", today = "Thursday 10 December 2026", aboutUser = true,
            live = true, health = true)
        listOf("Today is Thursday 10 December 2026.", "live data", "doctor or pharmacist", "make up facts", "User: a\nNodel: b")
            .forEach { assertTrue(it, it in all) }
        assertEquals("User: x", all.lines().dropLast(1).last())
    }
}
