package app.nodel.spike

import android.content.Context
import android.os.SystemClock
import app.nodel.AppGraph
import app.nodel.chat.ChatViewModel
import app.nodel.chat.Turn
import app.nodel.core.data.Note
import app.nodel.demo.DemoMemoryLoader
import app.nodel.demo.DemoNotes
import app.nodel.live.LiveReplies
import app.nodel.retrieval.AskEngine
import app.nodel.retrieval.AskOutcome
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Debug builds only: Nodel's memory on Maya's 40 demo notes, as a user would meet it. The notes are loaded with the
 * app's own "Try it with Maya's notes" loader (once), Nodel learns them on the phone (this waits until every part is
 * learned), then the 25 questions of `testdata/maya/questions.jsonl` are asked through Ask.
 *
 * An answerable question (20) scores the share of its key points found in the answer ("sound engineer", "priya" for
 * "Who is Daniel?"; "a|b" when either will do), and whether the answer cites a note holding the evidence; an unanswerable one (5: the notes never
 * say it) is right when Nodel says it doesn't know. Started with `--es spike memory`; results in logcat, tag Nodel.
 * Learning 40 notes takes several minutes of LFM3 and d1 on the NPU: run it with the heat guard.
 */
class MemoryBench(private val context: Context, private val log: (String) -> Unit) {
    @Serializable private data class Q(val id: String, val question: String, val answerable: Boolean,
                                       val expected_notes: List<String>, val key_points: List<String>, val type: String)

    suspend fun run() {
        val g = AppGraph.get(context)
        val notes = DemoNotes.load(context)
        val added = DemoMemoryLoader.load(context, g)
        val ids = notes.associate { n -> n.id to (g.db.notes().idWithText(n.text.trim()) ?: g.db.notes().idWithText(n.text)) }
        log("[memory] ${notes.size} demo notes (${added} added now, ${ids.values.count { it == null }} not found)")

        // Wait until every note is saved and every part of it learned.
        val t0 = SystemClock.elapsedRealtime()
        var lastLog = 0L
        while (SystemClock.elapsedRealtime() - t0 < 50 * 60_000L) {
            val unsaved = ids.values.count { id -> id == null || g.db.notes().get(id)?.status !in setOf(Note.Status.PROCESSED, Note.Status.FAILED) }
            val pending = runCatching { g.sources.pending() }.getOrDefault(-1)
            if (unsaved == 0 && pending == 0) break
            val now = SystemClock.elapsedRealtime()
            if (now - lastLog > 60_000) { lastLog = now; log("  [memory] learning: $pending part(s) to go, $unsaved note(s) not processed · ${(now - t0) / 1000} s") }
            delay(5_000)
        }
        log("[memory] learned in ${(SystemClock.elapsedRealtime() - t0) / 1000} s · ${g.noteMemory.currentFacts()} current facts")

        val questions = context.assets.open("spike/questions.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { Json { ignoreUnknownKeys = true }.decodeFromString(Q.serializer(), it) }
        val byNote = ids.entries.mapNotNull { (k, v) -> v?.let { it to k } }.toMap()
        val chat = withContext(Dispatchers.Main) { ChatViewModel(g).also { it.clear() } }   // a fresh conversation, as for a new user
        var points = 0.0; var allPoints = 0; var cited = 0; var refused = 0; val times = mutableListOf<Long>()
        for (q in questions) {
            val t = SystemClock.elapsedRealtime()
            val turn = ask(chat, q.question)
            val ms = SystemClock.elapsedRealtime() - t; times += ms
            val reply = turn?.let(LiveReplies::spoken).orEmpty().replace('’', '\'')
            // The notes the answer cites (not every source it was given).
            val sources = (turn?.outcome as? AskOutcome.Answer)?.let { a -> a.citations.filter { it.n in a.cited } }
                ?.mapNotNull { byNote[it.result.noteId] }.orEmpty().distinct()
            if (q.answerable) {
                // A key point may have alternatives ("26 november|12 march": the next appointment depends on whether
                // Maya's documents are on the phone, her clinic letter giving a later one).
                // Spaces of any kind don't count: "8 pm" (LFM3 writes a narrow no-break space) is the key point "8pm".
                val said = reply.lowercase().replace(SPACES, "")
                val found = q.key_points.filter { kp -> kp.lowercase().split('|').any { it.replace(SPACES, "") in said } }
                points += found.size.toDouble() / q.key_points.size
                if (found.size == q.key_points.size) allPoints++
                val evidence = sources.any { it in q.expected_notes }
                if (evidence) cited++
                log("  [memory] ${q.id} ${if (found.size == q.key_points.size) "✓" else if (found.isNotEmpty()) "~" else "✗"} \"${q.question}\" → \"${reply.take(220)}\" · " +
                    "points ${found.size}/${q.key_points.size} · cites ${sources.ifEmpty { listOf("-") }.joinToString()} (want ${q.expected_notes.joinToString()}) · $ms ms")
            } else {
                val no = turn?.outcome is AskOutcome.NotFound || AskEngine.declined(reply) || NOT_KNOWN.containsMatchIn(reply.lowercase())
                if (no) refused++
                log("  [memory] ${q.id} ${if (no) "✓" else "✗"} (not in the notes) \"${q.question}\" → \"${reply.take(220)}\" · $ms ms")
            }
        }
        val answerable = questions.count { it.answerable }
        log("[memory] answerable $answerable: key points %.0f%%, all points in $allPoints, cited the evidence in $cited · not in the notes ${questions.size - answerable}: said so in $refused · median ${times.sorted()[times.size / 2]} ms"
            .format(100 * points / answerable))
        log("[memory] done")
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
        val NOT_KNOWN = Regex("couldn't find|could not find|don't know|do not know|no record|not in your notes|doesn't say|don't have")
    }
}
