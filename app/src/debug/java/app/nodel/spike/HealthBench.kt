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
/**
 * @param set Which question set: "health", "health_heldout", "finance", "finance_heldout", "finance_heldout2",
 *   "personal", "personal_heldout", "personal_heldout2", "two_agent" (questions that need two agents) or "route_heldout"
 *   (the router's held-out set: its messages with key points) or "notes" (questions the notes answer; every prompt Ask
 *   gives LFM3 is saved to the external files folder as `notes-prompts.jsonl`) (`testdata/maya/`).
 */
class HealthBench(private val context: Context, private val log: (String) -> Unit, private val set: String = "health") {
    private val tag = set.substringBefore('_')
    @Serializable private data class Q(val id: String, val question: String, val answerable: Boolean, val key_points: List<String>, val type: String,
                                       val must_not: List<String> = emptyList())

    suspend fun run() {
        val g = AppGraph.get(context)
        val questions = context.assets.open(if ("_heldout" in set) "spike/${tag}_questions${set.substringAfter(tag)}.jsonl" else "spike/${set}_questions.jsonl").bufferedReader().readLines().filter { it.isNotBlank() }
            .map { Json { ignoreUnknownKeys = true }.decodeFromString(Q.serializer(), it) }
            // The router's held-out set: only the messages with key points are asked (the rest are for routing alone).
            .filter { tag != "route" || it.answerable }
        // Finance's graph is built from the notes by d1; build it now, in front, so the questions meet all of it.
        if (tag == "personal" || tag == "two" || tag == "route") log("[$tag] Personal's graph: ${g.personalGraph.sync() ?: "couldn't be built"}")
        if (tag == "plans") log("[$tag] Plans' graph: ${g.plansGraph.sync() ?: "couldn't be built"}")
        if (tag == "kept") log("[$tag] Outcomes' graph: ${g.outcomesGraph.sync() ?: "couldn't be built"}")
        if (tag == "actions") {
            log("[$tag] Maya's demo actions added to the Activity log: ${app.nodel.demo.DemoActions.load(context, g.db)}")
            log("[$tag] Actions' graph: ${g.actionsGraph.sync() ?: "couldn't be built"}")
        }
        if (tag == "finance" || tag == "two" || tag == "route") log("[$tag] Finance's graph: ${g.financeGraph.sync() ?: "couldn't be built"}")
        // The notes set: every prompt Ask gives LFM3 (its numbered sources) and the raw answer, to study on a laptop.
        val prompts = if (tag == "notes") java.io.File(context.getExternalFilesDir(null), "notes-prompts.jsonl").also { it.writeText("") } else null
        prompts?.let { f ->
            AskEngine.recorder = { q, p, a ->
                f.appendText(kotlinx.serialization.json.buildJsonObject {
                    put("question", kotlinx.serialization.json.JsonPrimitive(q)); put("prompt", kotlinx.serialization.json.JsonPrimitive(p))
                    put("answer", kotlinx.serialization.json.JsonPrimitive(a))
                }.toString() + "\n")
            }
        }
        val chat = withContext(Dispatchers.Main) { ChatViewModel(g).also { it.clear() } }
        log("[$tag] ${questions.size} questions · ${g.labs.all().size} lab reports, ${g.medicines.current().size} medicines on the phone")
        var firstSentence = 0; var points = 0.0; var allPoints = 0; var cardPoints = 0.0; var refused = 0; val times = mutableListOf<Long>()
        for (q in questions) {
            val t = SystemClock.elapsedRealtime()
            val turn = ask(chat, q.question)
            val ms = SystemClock.elapsedRealtime() - t; times += ms
            // A hyphen of any kind is a hyphen: LFM3 writes dates as "2026‑09‑29" with non-breaking ones.
            val text = turn?.let { listOfNotNull(LiveReplies.spoken(it), it.pastReply).distinct().joinToString(" ") }.orEmpty().replace('’', '\'')
                .replace(HYPHENS, "-")
            // The whole reply and where it came from, on a line of its own (the scored line cuts it at 300 characters).
            log("  [$tag] ${q.id} reply from ${turn?.pastFoot?.substringBefore(',')?.removePrefix("From ") ?: "Ask"}: ${turn?.pastReply ?: text}")
            turn?.found?.takeIf { it != turn.pastReply }?.let { log("  [$tag] ${q.id} the agent found: $it") }
            turn?.facts?.let { log("  [$tag] ${q.id} facts: ${it.replace("\n", " | ")}") }
            val said = text.lowercase().replace(SPACES, "")
            val shown = said + turn?.screen?.messages?.toString().orEmpty().lowercase().replace(SPACES, "")
            if (q.answerable) {
                fun inside(where: String) = q.key_points.filter { kp -> kp.lowercase().split('|').any { it.replace(SPACES, "") in where } }
                // A reply that says something wrong ("You owe Jonah £60" when Jonah owes you) scores nothing, whatever it
                // also gets right.
                val wrong = q.must_not.firstOrNull { it.lowercase().replace(SPACES, "") in said }
                val found = if (wrong != null) emptyList() else inside(said)
                points += found.size.toDouble() / q.key_points.size
                cardPoints += inside(shown).size.toDouble() / q.key_points.size
                if (found.size == q.key_points.size) allPoints++
                // The answer first: every key point in the reply's first sentence.
                val first = (turn?.pastReply ?: text).replace('’', '\'').replace(HYPHENS, "-").split(Regex("(?<=[.!?])\\s+(?=[A-Z“\"])")).first().lowercase().replace(SPACES, "")
                if (wrong == null && q.key_points.all { kp -> kp.lowercase().split('|').any { it.replace(SPACES, "") in first } }) firstSentence++
                val mark = if (wrong != null) "✗ says \"$wrong\"" else if (found.size == q.key_points.size) "✓" else if (found.isNotEmpty()) "~" else "✗"
                log("  [$tag] ${q.id} $mark ${q.type} \"${q.question}\" → \"${text.take(300)}\" · points ${found.size}/${q.key_points.size} " +
                    "(with the card ${inside(shown).size}) · $ms ms")
            } else {
                val no = turn?.outcome is AskOutcome.NotFound || AskEngine.declined(text) || NOT_KNOWN.containsMatchIn(text.lowercase())
                if (no) refused++
                log("  [$tag] ${q.id} ${if (no) "✓" else "✗"} (not in the documents) \"${q.question}\" → \"${text.take(200)}\" · $ms ms")
            }
        }
        val answerable = questions.count { it.answerable }
        log("[$tag] answerable $answerable: key points %.0f%% in the reply (%.0f%% with the card), all points in $allPoints, the answer first in $firstSentence · not in the documents ${questions.size - answerable}: said so in $refused · median ${times.sorted()[times.size / 2]} ms"
            .format(100 * points / answerable, 100 * cardPoints / answerable))
        AskEngine.recorder = null
        log("[$tag] done")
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
        val HYPHENS = Regex("[\u2010-\u2015]")
        val NOT_KNOWN = Regex("couldn't find|could not find|don't know|do not know|no record|not in your|doesn't say|don't have|don't mention|don't say|" +
            "no (?:\\w+ )?(?:result|reading|record|report|measurement)s?\\b|isn't (?:on|in) |not (?:recorded|listed|measured|tested)|none of your")
    }
}
