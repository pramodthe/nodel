package app.nodel.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mascot's mouth: speech's loudness by the speaker's frame ([SpeechEnvelope]), and the frame it picks ([mouthFor]). */
class SpeechEnvelopeTest {
    // [n] frames of 16-bit little-endian samples at [amplitude].
    private fun pcm(n: Int, amplitude: Int) = ByteArray(n * 2).also { b ->
        for (i in 0 until n) { val v = if (i % 2 == 0) amplitude else -amplitude; b[i * 2] = (v and 0xFF).toByte(); b[i * 2 + 1] = (v shr 8).toByte() }
    }

    @Test fun `loudness follows the speech, read at the speaker's frame`() {
        val e = SpeechEnvelope(24_000)            // 960 frames per 40 ms
        e.add(pcm(960, 0)); e.add(pcm(960, 2500)); e.add(pcm(480, 6000)); e.add(pcm(480, 6000))
        assertEquals(0f, e.at(100), 0.001f)
        assertEquals(0.5f, e.at(1_000), 0.01f)
        assertEquals(1f, e.at(2_000), 0.001f)
        assertEquals(0f, e.at(10_000), 0.001f)   // not made yet
    }

    @Test fun `quiet is closed, loud is wide, and an o now and then`() {
        assertEquals(0, mouthFor(0.01f, 1))
        assertEquals(1, mouthFor(0.1f, 1))
        assertEquals(2, mouthFor(0.25f, 1))
        assertEquals(4, mouthFor(0.25f, 5))
        assertEquals(3, mouthFor(0.6f, 1))
        assertTrue((0..20).map { mouthFor(0.25f, it) }.toSet() == setOf(2, 4))
    }
}
