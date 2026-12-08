package app.nodel.agent

import android.util.Log
import app.nodel.core.ai.LocalLlm

/**
 * An agent's reply written for the question from what its graph query found: Finance and Personal look up their
 * records by code, and LFM3 then answers the question in a sentence or two, the answer first, from that output only
 * ("Which invoice hasn't Halcyon paid?" → "Halcyon hasn't paid invoice #017 for £950; it's due on 14 November 2026.").
 * Health keeps its own replies: they already put the answer first, and rewriting them made LFM3 misstate a medicine's
 * quantity ("2 tablets" for 56 dispensed).
 *
 * The agent's own output stays the source of truth: a reply that changes or adds a number, amount, date, code or email
 * (LFM3 once added an invented "~270 mg/dL" to an HbA1c result), comes back empty, refuses what the output answers, or
 * isn't shorter, is dropped and the agent's own output is shown. Every number in a reply must be a whole number in the
 * output ("2" isn't accepted because "2026" is there). A refusal ("I don't have your passport number…") is
 * shown as it is: LFM3 once turned "I don't have the pharmacy" into a pharmacy. Limits: the check sees values, not
 * meaning; LFM3 can still word the facts around a right value wrongly ("he lent it" for "you lent it to him"), so the
 * agents write who did what plainly and quote the user's notes as "you" ([toYou]). One LFM3 call, a second or two.
 */
class AgentReplyModel(private val llm: LocalLlm) {
    /** The agents that write their reply this way, each with what it looks up. */
    enum class Agent(val label: String, val about: String) {
        FINANCE("Finance", "the user's money: spending, bills, income, invoices, loans, regular payments and savings"),
        PERSONAL("Personal", "the user's personal details: ID numbers, passwords and codes, contact details, addresses, expiry dates"),
    }

    /**
     * A reply.
     *
     * @property written True when LFM3's reply is shown; false when the agent's own output is.
     * @property why Why the agent's own output is shown ("a refusal", "changed: 270"), or "written".
     */
    data class Reply(val text: String, val written: Boolean, val why: String, val ms: Long)

    /**
     * The reply to [question] from what [agent] found.
     *
     * @param facts What it found, one labelled fact a line: who did what, amounts, dates, what each was for, e.g.
     *   "- You lent Jonah £60 on 9 November 2026; for: his train back to Leeds.\n- Jonah owes you £60, due back by 28 November 2026."
     * @param found The agent's own reply, shown when LFM3's fails a check, e.g. "Jonah owes you £60…".
     * @return LFM3's reply when it passes the checks; otherwise [found], with why.
     */
    suspend fun write(agent: Agent, question: String, facts: String, found: String): Reply {
        if (refusal(found)) return Reply(found, false, "a refusal", 0)
        if (!llm.isInstalled()) return Reply(found, false, "no model", 0)
        val g = try {
            llm.generate(system(agent), "Question: $question\n\nWhat you found:\n$facts", null, MAX_TOKENS)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "couldn't write ${agent.label}'s reply", e)
            return Reply(found, false, "failed", 0)
        }
        // Markdown a model adds ("**Hart-Home-5G**") isn't shown as such in Ask.
        val text = g.text.trim().replace("**", "")
        // Every value must be one of the facts' (what LFM3 read), and the reply shorter than the agent's own.
        val why = problem(facts, text) ?: "no shorter".takeIf { text.length >= found.length }
        Log.i(TAG, "${agent.label} in ${g.ms} ms, ${if (why == null) "written" else "kept the agent's ($why)"}: \"$text\"")
        return if (why == null) Reply(text, true, "written", g.ms) else Reply(found, false, why, g.ms)
    }

    companion object {
        const val TAG = "NodelReply"
        private const val MAX_TOKENS = 160

        // Measured on the Mac with the phone's LFM3 file (prompt v1): the answer first in 110 of 111 replies, against 103.
        private fun system(agent: Agent) = """You are Nodel's ${agent.label} agent, on the user's phone. You looked up ${agent.about} to answer their question. Write your reply to the user from what you found.

Rules:
- The first sentence answers exactly what was asked: a "when" question gets the date, a "how much" question the amount, a "which" or "who" question the name.
- At most two sentences.
- Copy every amount, date, number, code, email and name exactly as it is written in what you found.
- Leave out what doesn't answer the question.
- If what you found doesn't answer the question, say you don't have it, and don't guess.
- Speak to the user as "you". No lists, no quotes, no source numbers."""

        // Values a reply must copy exactly: emails, amounts, numbers with digits (dates, phone numbers, codes).
        private val VALUE = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}|(?<![\\w])(?:£?\\d[\\d,.:/\\-‑–]*\\d|£?\\d|[A-Z]{1,4}[-‑]?\\d[\\w\\-‑]*)(?![\\w])")
        private val REFUSES = Regex("(?i)^\\s*(?:I don't have|I don’t have|I couldn't find|I could not find|I don't know)")

        /** True when the agent's output says it doesn't have the answer: it is shown as it is. */
        internal fun refusal(found: String): Boolean = REFUSES.containsMatchIn(found)

        /**
         * [text], a user's own note, as said to them: "Paid Rosa my half" → "Paid Rosa your half", "Priya and I are" →
         * "Priya and you are". A model rewording "my half" took it for someone else's ("her half").
         */
        fun toYou(text: String): String = YOU.fold(text) { t, (mine, yours) ->
            // "I…" is matched as written; "my", "me" in any case. A sentence that began with "I" or "My" begins with "You"/"Your".
            val isI = mine == "I" || mine.startsWith("I'") || mine.startsWith("I ")
            Regex("(?<![\\w'])" + Regex.escape(mine) + "(?![\\w'])", if (isI) emptySet() else setOf(RegexOption.IGNORE_CASE)).replace(t) { m ->
                val starts = t.substring(0, m.range.first).trimEnd().let { it.isEmpty() || it.last() in ".!?—:" }
                if (starts || m.value.first().isUpperCase() && !isI) yours.replaceFirstChar(Char::uppercase) else yours
            }
        }

        private val YOU = listOf("I'm" to "you're", "I am" to "you are", "I was" to "you were", "I've" to "you've", "I'll" to "you'll", "I'd" to "you'd",
            "myself" to "yourself", "mine" to "yours", "my" to "your", "me" to "you", "I" to "you")

        /** The values in [text]: "£950", "14", "2026", "HM-55821-C", "maya.example@example.com". */
        internal fun values(text: String): List<String> = VALUE.findAll(text).map { it.value.trimEnd('.', ',') }.toList()

        /**
         * What is wrong with [reply] as a reply from [found]; null if nothing.
         *
         * @return "empty", "changed: <values>" (a value not written in [found]), "refused" (it says it doesn't have
         *   what [found] holds). The caller compares the length with the agent's own reply.
         */
        internal fun problem(found: String, reply: String): String? {
            if (reply.isBlank()) return "empty"
            val dashes = { s: String -> s.replace('–', '-').replace('‑', '-') }
            // Each value a whole value of the output, not a piece of one.
            val given = values(found).map(dashes).toSet()
            val changed = values(reply).filter { v -> dashes(v) !in given }
            if (changed.isNotEmpty()) return "changed: ${changed.joinToString()}"
            if (refusal(reply)) return "refused"
            return null
        }
    }
}
