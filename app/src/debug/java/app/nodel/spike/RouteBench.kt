package app.nodel.spike

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import app.nodel.AppGraph
import app.nodel.agent.Intent
import app.nodel.agent.RouteMemory
import app.nodel.chat.ChatViewModel
import app.nodel.chat.Turn
import app.nodel.memory.NodelMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Debug builds only: the router's memory of corrections, end to end (`--es spike routes`). A message the router sends
 * to the general agent is asked through Ask, then "corrected" with the same call Ask's "Search my notes" chip makes;
 * then a close rewording should take the corrected route ("precedent"), and a look-alike that needs another route, a
 * question with nothing in common and a phone command should not. Logs each decision, and the stored route traces with
 * their feedback (tag Nodel). Leaves the correction in memory, as a user's would be.
 */
class RouteBench(private val context: Context, private val log: (String) -> Unit) {
    suspend fun run() {
        val g = AppGraph.get(context)
        val first = "what was the name of that ramen place"
        log("[routes] before: \"$first\" → ${g.router.route(first).let { "${it.intent} (${it.by})" }}")
        val chat = withContext(Dispatchers.Main) { ChatViewModel(g) }
        val asked = ask(chat, first, null)
        withTimeoutOrNull(15_000) { while (asked?.routeTrace == null) delay(200) }
        log("[routes] asked in Ask; its route trace: ${asked?.routeTrace ?: "none"}")
        val corrected = ask(chat, first, Intent.MEMORY)   // what "Search my notes" does
        withTimeoutOrNull(15_000) { while (corrected?.routeTrace == null) delay(200) }
        log("[routes] corrected to memory; trace ${corrected?.routeTrace ?: "none"}")

        var right = 0
        val checks = listOf(
            "what was that ramen place called" to true,             // a close rewording: follows the correction
            "what's that ramen place called again" to true,
            "what was the first ramen shop in Japan" to false,      // same shape, another route (scored 0.84)
            "what's a good ramen place in Brighton" to false,       // another shape
            "who wrote Pride and Prejudice" to false,
            "turn on the flashlight" to false,
        )
        for ((q, follows) in checks) {
            val d = g.router.route(q)
            val ok = (d.by == "precedent") == follows && (!follows || d.intent == Intent.MEMORY)
            if (ok) right++
            log("  [routes] ${if (ok) "✓" else "✗"} \"$q\" → ${d.intent} (${d.by}${d.like?.let { ", like \"$it\"" }.orEmpty()})" +
                " · want ${if (follows) "the correction" else "no precedent"}")
        }
        val traces = g.memory.use { m -> m.client.reasoning.recentTraces(NodelMemory.USER, 6) }.filter { it.sessionId == RouteMemory.SESSION }
        traces.forEach { log("  [routes] stored: \"${it.task}\" → ${it.outcome} · feedback ${it.feedback ?: "-"}") }
        log("[routes] $right/${checks.size} right")
        log("[routes] done")
    }

    // Asks [q] in Ask, as typed or as a chip sends it, and waits for the answer (at most two minutes).
    private suspend fun ask(chat: ChatViewModel, q: String, force: Intent?): Turn? = withContext(Dispatchers.Main) {
        if (!chat.ask(q, force)) return@withContext null
        val turn = chat.turns.last()
        withTimeoutOrNull(120_000) { snapshotFlow { turn.busy }.first { !it } }
        turn
    }
}
