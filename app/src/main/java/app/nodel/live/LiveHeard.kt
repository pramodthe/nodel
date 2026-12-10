package app.nodel.live

import app.nodel.core.ai.AiException
import app.nodel.core.ai.Decider

/**
 * Whether what Live heard is for Nodel. Live's microphone hears everyone in the room, and LFM3-Omni writes down speech
 * in other languages too: Tamil or Kannada as made-up words in Latin letters ("Indrumale nangal sinimagukku
 * oggalama"), Spanish as Spanish, Hindi in its own script. Nodel speaks English, so a turn that isn't English is left
 * unanswered (bench/results/live/live-heard.md). Speech LFM3-Omni translated as it wrote it down (Japanese came back
 * in English) can't be told apart, and neither can English said by someone else in the room.
 */
object LiveHeard {
    /**
     * Why Live leaves [said] unanswered, or null to answer it: [LiveReplies.ignored]'s rules (no words, no English
     * letters, only filler), then, for two words or more, d1's probability that the words are English, below
     * [MIN_ENGLISH]. A single word goes on ("Pue", a misheard question, gets "Sorry, I didn't catch that"), and so does
     * everything when d1 can't answer.
     *
     * @param said What LFM3-Omni wrote down, e.g. "Who is Priya?".
     * @param asked True when Nodel's last line was a question, so "Yes" is an answer to it.
     * @param decider d1; null to skip the language check.
     * @return E.g. "only filler words", "not English (0.03)"; null when Live should answer.
     */
    suspend fun ignored(said: String, asked: Boolean, decider: Decider?): String? {
        LiveReplies.ignored(said, asked)?.let { return it }
        if (decider == null || !decider.isInstalled() || LiveReplies.wordCount(said) < 2) return null
        val p = try { decider.yesNo(said, mapOf("en" to ENGLISH))["en"] } catch (e: AiException) { null } ?: return null
        return if (p < MIN_ENGLISH) "not English (%.2f)".format(p) else null
    }

    /** What d1 is asked about the words. */
    const val ENGLISH = "Is this text written in English?"

    /** Below this probability of English, a turn of two words or more is left unanswered. */
    const val MIN_ENGLISH = 0.5
}
