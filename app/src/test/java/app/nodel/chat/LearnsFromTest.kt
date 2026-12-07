package app.nodel.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnsFromTest {
    @Test fun aQuestionTeachesNothing() {
        for (q in listOf("How much was my Netflix subscription?", "What did my Lighthouse Home Store receipt from 14 November come to?",
            "How much did Rosa lend me?", "When is my levetiracetam repeat due?", "Find my blood test letter", "What's my TSH?"))
            assertFalse(q, learnsFrom(q))
    }

    @Test fun aStatementIsLearnedFrom() {
        for (s in listOf("I hate coriander", "I'm learning Japanese because I want to visit Kyoto"))
            assertTrue(s, learnsFrom(s))
    }
}
