package app.brain2.live

import app.brain2.agent.device.DeviceResult
import app.brain2.agent.device.Understanding
import app.brain2.agent.general.GeneralAgent
import app.brain2.agent.tasks.AgentOutcome
import app.brain2.agent.tasks.TextTaskAgent
import app.brain2.chat.DeviceTurn
import app.brain2.chat.Turn
import app.brain2.health.Health
import app.brain2.retrieval.AskOutcome

/**
 * What Nodel says out loud in Live mode: a finished Ask turn as one short spoken reply, and the small text rules
 * around it (no citation marks or markdown, a few sentences at most, whether a question is about what the camera sees).
 * Code only, no model.
 */
object LiveReplies {
    /** Replies longer than this are cut at a sentence, and the rest is left on the Ask screen. */
    const val MAX_CHARS = 320

    /**
     * The spoken reply to a finished [turn], from whichever agent answered it.
     *
     * @return One or a few sentences; "Done." when the agent left nothing to say, and a pointer to the Ask screen when
     *   the user has to tap something (a confirmation, a permission).
     */
    fun spoken(turn: Turn): String {
        turn.device?.let { return device(it) }
        (turn.general?.reply as? GeneralAgent.Reply.Text)?.let { return it.text }
        (turn.general?.reply as? GeneralAgent.Reply.Failed)?.let { return it.reason }
        turn.task?.result?.let { r -> return when (r) { is TextTaskAgent.Result.Done -> r.text; is TextTaskAgent.Result.Failed -> r.why } }
        turn.health?.let { h ->
            h.text?.let { return it }
            h.logged?.let { return it }
            when (val o = h.outcome) {
                is Health.Outcome.Ready -> return "I've worked out that meal. Check it on the Ask screen and log it."
                is Health.Outcome.NotFood -> return "That doesn't look like food."
                is Health.Outcome.Failed -> return o.reason
                null -> {}
            }
        }
        when (val o = turn.outcome) {
            is AskOutcome.Answer -> return o.text
            is AskOutcome.NotFound -> return "I couldn't find that in your notes."
            // The failure's name ("other", "model unavailable") is for the log, not to be spoken.
            is AskOutcome.Failed -> return "I couldn't answer that just now. Try again in a moment."
            is AskOutcome.Found -> return when (o.citations.size) {
                0 -> "I couldn't find any notes about that."
                1 -> "I found one note. It's on the Ask screen."
                else -> "I found ${count(o.citations.size, "note")}. They're on the Ask screen."
            }
            // A detail answered from the document ("came to £84.20") is the reply; otherwise, where to look.
            is AskOutcome.Documents -> return turn.pastReply ?: when (o.docs.size) {
                0 -> "I couldn't find that document."
                1 -> "I found it. It's on the Ask screen."
                else -> "I found ${count(o.docs.size, "document")}. They're on the Ask screen."
            }
            null -> {}
        }
        when (val a = turn.agent) {
            is AgentOutcome.Preview -> return "${a.summary.trimEnd('.')}. Confirm it on the Ask screen."
            is AgentOutcome.Clarify -> return a.question
            is AgentOutcome.Failed -> return a.reason
            else -> {}
        }
        turn.saved?.let { return "Got it. I'll remember that." }
        turn.done?.let { return it }
        turn.pastReply?.let { return it }
        // A form to check and submit (a reminder, a plan): nothing happens until the user taps it.
        turn.screen?.let { return "It's ready on the Ask screen for you to check and confirm." }
        return "Done."
    }

    private fun device(d: DeviceTurn): String = when (val r = d.result) {
        is DeviceResult.Done -> r.message
        is DeviceResult.Opened -> r.message
        is DeviceResult.Failed -> r.reason
        is DeviceResult.NeedsPermission -> "${r.why.trimEnd('.')}. Allow it on the Ask screen."
        is DeviceResult.NeedsAccess -> "${r.why.trimEnd('.')}. Turn it on from the Ask screen."
        DeviceResult.OpenCamera -> "Opening the camera."
        null -> when (val u = d.understanding) {
            is Understanding.Clarify -> u.question
            is Understanding.NotUnderstood -> u.reason
            is Understanding.Ready -> "${u.plan.summary.trimEnd('.')}. Confirm it on the Ask screen."
            null -> "Done."
        }
    }

    /**
     * [text] made fit to say: no citation marks ("[2]"), markdown or links, on one line, and at most [MAX_CHARS]
     * characters, cut after a sentence, with a pointer to the rest.
     */
    fun forSpeech(text: String): String {
        val clean = text.replace(Regex("\\s*\\[\\d+(?:,\\s*\\d+)*]"), "").replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_#`>|]"), "").replace(Regex("\\s+"), " ").trim()
        if (clean.length <= MAX_CHARS) return clean.ifEmpty { "Done." }
        val cut = sentences(clean).fold("") { acc, s -> if ((acc + " " + s).trim().length <= MAX_CHARS) (acc + " " + s).trim() else return@fold acc }
        return (cut.ifEmpty { clean.take(MAX_CHARS).substringBeforeLast(' ') + "…" }) + " The rest is on the Ask screen."
    }

    /** [text] split into sentences, for speaking one at a time; a text without an end mark is one sentence. */
    fun sentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }

    private val ABOUT_VIEW = Regex("(?i)\\b(this|that|these|those|here|see|seeing|look|looking|holding|in front of me|camera|picture|" +
        "read (?:it|this|that)|what does (?:it|this|that) say|what colou?r|describe)\\b")

    /** True when [said] asks about what the camera sees ("what is this?", "read this", "what colour is it?"). */
    fun asksAboutWhatItSees(said: String): Boolean = ABOUT_VIEW.containsMatchIn(said)

    private fun count(n: Int, noun: String) = if (n == 1) "one $noun" else "$n ${noun}s"
}
