package app.nodel.agent.loop

import app.nodel.agent.loop.FollowUpFixture.s
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * "Did I keep my promises?" on Maya's outcomes as the app would hold them on 10 December 2026: the follow-up rules over
 * her fixture (as of that day, so later notes count) and the answers of `testdata/maya/outcomes.jsonl`. Writes the
 * development questions' replies and scores to `build/kept-dev.txt` (money questions are Finance's first, so they are
 * asked as the second turn would ask them).
 */
class KeptRulesTest {
    private val today = LocalDate.of(2026, 12, 10)

    private fun outcomes(): List<KeptRules.Kept> {
        val items = FollowUpFixture.items()
        val decided = FollowUpRules.decide(items, FollowUpFixture.said(), today)
        val answers = FollowUpFixture.lines("outcomes.jsonl")
        return decided.mapNotNull { (id, d) ->
            val item = items.first { it.id == id }
            when (d) {
                is FollowUpRules.Decision.Ask -> {
                    val a = answers.firstOrNull { it.s("sentence") == item.sentence && item.what.contains(it.s("what").split(' ').first(), ignoreCase = true) }
                    KeptRules.Kept(d.question.removePrefix("Did you ").removeSuffix("?"), item.sentence, item.written, item.due, d.on,
                        if (a != null) 1 else 0, a?.s("answer"), a?.let { LocalDateTime.parse(it.s("answer_at")).toLocalDate() }, a?.s("how"), null, item.person)
                }
                is FollowUpRules.Decision.Kept -> KeptRules.Kept(item.sentence.trim().trimEnd('.'), item.sentence, item.written, item.due, FollowUpRules.askOn(item),
                    0, "kept", d.date, if (d.source.startsWith("action")) "message" else "note", d.text, item.person)
                else -> null
            }
        }
    }

    @Test fun theDevelopmentQuestions() = score("kept_questions.jsonl", "build/kept-dev.txt")

    // For the report only: the held-out set was run once on the phone; this shows what later changes did to it.
    @Test fun theHeldOutQuestionsNow() = score("kept_questions_heldout.jsonl", "build/kept-heldout-now.txt")

    private fun score(set: String, file: String) {
        val outcomes = outcomes()
        val out = StringBuilder()
        var points = 0.0; var all = 0; var n = 0
        for (q in FollowUpFixture.lines(set)) {
            val question = q.s("question")
            val a = KeptRules.answer(question, outcomes, today)
            val reply = a?.text.orEmpty()
            val said = reply.lowercase().replace(Regex("\\s+"), "").replace('’', '\'')
            val keys = q["key_points"].toString().removeSurrounding("[", "]").split(',').map { it.trim('"', ' ') }.filter { it.isNotEmpty() }
            val mustNot = q["must_not"]?.toString()?.removeSurrounding("[", "]")?.split(',')?.map { it.trim('"', ' ') }?.filter { it.isNotEmpty() }.orEmpty()
            val wrong = mustNot.firstOrNull { it.lowercase().replace(" ", "") in said }
            val found = if (wrong != null) emptyList() else keys.filter { k -> k.lowercase().split('|').any { it.replace(" ", "") in said } }
            if (keys.isNotEmpty()) { n++; points += found.size.toDouble() / keys.size; if (found.size == keys.size) all++ }
            out.append("${q.s("id")} ${if (KeptRules.money(question)) "(money: after Finance) " else ""}${a?.fn ?: "—"} " +
                "${found.size}/${keys.size}${wrong?.let { " says \"$it\"" } ?: ""} · $question → $reply\n")
        }
        out.append("answerable $n: key points ${"%.0f".format(100 * points / n)}%, all of them in $all\n")
        File(file).writeText(out.toString())
    }

    @Test fun aPromiseOnlyMadeIsNeverAnsweredYes() {
        val made = KeptRules.Kept("send the Leeds deck to Tom", "I promised I'd send it Sunday night.", LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 22),
            LocalDate.of(2026, 11, 23), 0, null, null, null, null, "Tom")
        val reply = KeptRules.answer("Did I send Tom the Leeds deck?", listOf(made), today)!!.text
        assertTrue(reply, reply.startsWith("Nothing you've written says you did it"))
    }

    @Test fun aTickedToDoIsSaidAsSuch() {
        val ticked = KeptRules.Kept("send the Leeds deck to Tom", "I promised I'd send it Sunday night.", LocalDate.of(2026, 11, 17),
            LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 23), 0, "kept", LocalDate.of(2026, 11, 21), "todo", "Send Tom the Leeds deck", "Tom")
        assertEquals("Yes: you ticked off the to-do “Send Tom the Leeds deck” on 21 Nov, before it was due on 22 Nov.",
            KeptRules.answer("Did I send Tom the Leeds deck?", listOf(ticked), today)!!.text)
    }

    @Test fun messagesAndPaymentsAreLeftToTheirAgents() {
        val o = outcomes()
        assertNull(KeptRules.answer("Did I email Tom the Leeds deck?", o, today))
        assertTrue(KeptRules.money("Did I pay Priya back for the concert tickets?"))
        assertNull(KeptRules.answer("Did I promise anyone a visit?", o, today))
        assertNull(KeptRules.answer("did I ever reply to Tom", o, today))
        assertEquals("one", KeptRules.answer("Did I call Daniel about the flat like I said?", o, today)?.fn)
        // Only the done-note shares words with these: two that aren't names answer, a name and one word don't.
        assertEquals("one", KeptRules.answer("Did I deliver the brand guidelines on time?", o, today)?.fn)
        assertNull(KeptRules.answer("Did I keep my promise to Priya about Sam?", o, today))
        assertNull(KeptRules.answer("Does Jonah still owe me anything?", o, today))
        assertNull(KeptRules.answer("Did I get paid for the guidelines?", o, today))
    }
}

