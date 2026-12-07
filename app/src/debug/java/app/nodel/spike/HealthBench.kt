package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import app.nodel.AppGraph
import app.nodel.chat.ChatViewModel
import app.nodel.chat.Turn
import app.nodel.live.LiveReplies
import app.nodel.retrieval.AskEngine
import app.nodel.retrieval.AskOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Debug builds only: Nodel's health answers on Maya's health documents (4 lab reports, a prescription label, a repeat
 * slip, a clinic letter; add them with `--es spike maya-docs` first). The 25 questions of
 * `testdata/maya/health_questions.jsonl` are asked through Ask, as typed: values, trends, results out of range, which
 * lab or pharmacy, medicine details, and 5 the documents don't answer ("What was my TSH in 2025?").
 *
 * An answerable question (20) scores the share of its key points found in the reply's text; "a|b" when either will do,
 * spaces of any kind ignored. What the card adds is scored apart ("with the card"): its data holds every value it can
 * draw, so a short key point ("4", "28") can be found there by chance. A question the
 * documents don't answer is right when the reply says Nodel doesn't have it. Started with `--es spike health`, or
 * `--es spike health-heldout` for 16 questions written after Health answered from the graph; results in logcat, tag Nodel.
 */
class HealthBench(private val context: Context, private val log: (String) -> Unit, private val heldOut: Boolean = false) {
    @Serializable private data class Q(val id: String, val question: String, val answerable: Boolean, val key_points: List<String>, val type: String)

    suspend fun run() {
        val g = AppGraph.get(context)
        val questions = context.assets.open(if (heldOut) "spike/health_questions_heldout.jsonl" else "spike/health_questions.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { Json { ignoreUnknownKeys = true }.decodeFromString(Q.serializer(), it) }
        val chat = withContext(Dispatchers.Main) { ChatViewModel(g).also { it.clear() } }
        log("[health] ${questions.size} questions · ${g.labs.all().size} lab reports, ${g.medicines.current().size} medicines on the phone")
        var points = 0.0; var allPoints = 0; var cardPoints = 0.0; var refused = 0; val times = mutableListOf<Long>()
        for (q in questions) {
            val t = SystemClock.elapsedRealtime()
            val turn = ask(chat, q.question)
            val ms = SystemClock.elapsedRealtime() - t; times += ms
            val text = turn?.let { listOfNotNull(LiveReplies.spoken(it), it.pastReply).distinct().joinToString(" ") }.orEmpty().replace('’', '\'')
            val said = text.lowercase().replace(SPACES, "")
            val shown = said + turn?.screen?.messages?.toString().orEmpty().lowercase().replace(SPACES, "")
            if (q.answerable) {
                fun inside(where: String) = q.key_points.filter { kp -> kp.lowercase().split('|').any { it.replace(SPACES, "") in where } }
                val found = inside(said)
                points += found.size.toDouble() / q.key_points.size
                cardPoints += inside(shown).size.toDouble() / q.key_points.size
                if (found.size == q.key_points.size) allPoints++
                val mark = if (found.size == q.key_points.size) "✓" else if (found.isNotEmpty()) "~" else "✗"
                log("  [health] ${q.id} $mark ${q.type} \"${q.question}\" → \"${text.take(300)}\" · points ${found.size}/${q.key_points.size} " +
                    "(with the card ${inside(shown).size}) · $ms ms")
            } else {
                val no = turn?.outcome is AskOutcome.NotFound || AskEngine.declined(text) || NOT_KNOWN.containsMatchIn(text.lowercase())
                if (no) refused++
                log("  [health] ${q.id} ${if (no) "✓" else "✗"} (not in the documents) \"${q.question}\" → \"${text.take(200)}\" · $ms ms")
            }
        }
        val answerable = questions.count { it.answerable }
        log("[health] answerable $answerable: key points %.0f%% in the reply (%.0f%% with the card), all points in $allPoints · not in the documents ${questions.size - answerable}: said so in $refused · median ${times.sorted()[times.size / 2]} ms"
            .format(100 * points / answerable, 100 * cardPoints / answerable))
        log("[health] done")
    }

    // Asks [question] through Ask's conversation, as typed there, and waits for its answer (at most three minutes).
    private suspend fun ask(chat: ChatViewModel, question: String): Turn? = withContext(Dispatchers.Main) {
        if (!chat.ask(question)) return@withContext null
        val turn = chat.turns.last()
        withTimeoutOrNull(180_000) { snapshotFlow { turn.busy }.first { !it } }
        turn
    }

    private companion object {
        val SPACES = Regex("[\\s\\p{Z}]+")
        val NOT_KNOWN = Regex("couldn't find|could not find|don't know|do not know|no record|not in your|doesn't say|don't have|" +
            "no (?:\\w+ )?(?:result|reading|record|report|measurement)s?\\b|isn't (?:on|in) |not (?:recorded|listed|measured|tested)|none of your")
    }
}
