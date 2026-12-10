package app.nodel.agent.loop

import app.nodel.agent.loop.FollowUpFixture.s
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Ticked to-dos that close Maya's promises (`testdata/maya/todos.jsonl`, labelled before the rule was written): six
 * that close one, five that mustn't (unrelated, another verb, one of three things to do, never ticked). Decided as the
 * check-in loop does on 10 December 2026, with her notes and texts. Writes every to-do's result to `build/todos.txt`.
 */
class FollowUpTodosTest {
    private val today = LocalDate.of(2026, 12, 10)

    @Test fun theLabelledToDos() {
        val items = FollowUpFixture.items()
        val said = FollowUpFixture.said()
        val todos = FollowUpFixture.lines("todos.jsonl")
        val ticked = todos.filter { it.s("done").isNotEmpty() && it.s("done") != "null" }
            .map { FollowUpRules.Said("todo-${it.s("id")}", LocalDate.parse(it.s("done")), it.s("text")) }
        val before = FollowUpRules.decide(items, said, today)
        val after = FollowUpRules.decide(items, said, today, ticked)
        // Each item's decision, following Same to its group's primary.
        fun of(d: Map<String, FollowUpRules.Decision>, id: String): FollowUpRules.Decision? =
            when (val x = d[id]) { is FollowUpRules.Decision.Same -> d[x.primary]; else -> x }
        val out = StringBuilder()
        var closed = 0; var already = 0; var wrong = 0
        val positives = todos.count { it.s("closes").let { c -> c.isNotEmpty() && c != "null" } }
        for (t in todos) {
            val id = "todo-${t.s("id")}"
            val closes = t.s("closes").takeIf { it.isNotEmpty() && it != "null" }
            val by = items.filter { (of(after, it.id) as? FollowUpRules.Decision.Kept)?.source == id }.map { it.id }
            val result = when {
                closes != null && of(before, closes) is FollowUpRules.Decision.Kept -> { already++; "already closed by a note" }
                closes != null && closes in by -> { closed++; "closes $closes" }
                closes != null -> "MISSED $closes (${of(after, closes)})"
                by.isNotEmpty() -> { wrong++; "WRONGLY closes $by" }
                else -> "closes nothing, right"
            }
            out.append("${t.s("id")} \"${t.s("text")}\" → $result\n")
        }
        out.append("closed $closed, already closed by a note $already, of $positives; wrongly closed $wrong\n")
        File("build/todos.txt").writeText(out.toString())
        assertEquals("a to-do closed a promise it isn't about:\n$out", 0, wrong)
    }

    @Test fun aToDoTickedBeforeThePromiseDoesntCount() {
        val item = FollowUpRules.Item("x", FollowUpRules.Kind.PROMISE, "send the Leeds deck", "me", "Tom", LocalDate.of(2026, 11, 22),
            false, "n1", LocalDate.of(2026, 11, 17), "I promised I'd send it Sunday night.")
        val early = FollowUpRules.Said("todo-1", LocalDate.of(2026, 11, 10), "Send Tom the Leeds deck")
        assertTrue(FollowUpRules.decide(listOf(item), emptyList(), today, listOf(early))["x"] is FollowUpRules.Decision.Ask)
        val onTime = early.copy(date = LocalDate.of(2026, 11, 21))
        assertEquals("todo-1", (FollowUpRules.decide(listOf(item), emptyList(), today, listOf(onTime))["x"] as FollowUpRules.Decision.Kept).source)
    }
}
