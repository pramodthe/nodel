package app.brain2.core.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalLlmTest {
    @Test fun `the answer is what follows LFM3's end-of-thought mark`() {
        assertEquals("Mercury", LocalLlm.answerOnly("Mercury</think>Mercury"))
        assertEquals("{\"a\":1}", LocalLlm.answerOnly("<think>\nfirst a thought\n</think>\n\n{\"a\":1}"))
    }

    @Test fun `an answer without thinking is kept as it is, trimmed`() {
        assertEquals("ready", LocalLlm.answerOnly("  ready\n"))
        assertEquals("", LocalLlm.answerOnly(""))
    }

    @Test fun `the time limit grows with the answer's length`() {
        assertEquals(30_000L + 100L * 1500, LocalLlm.timeLimitMs(1500))
    }
}
