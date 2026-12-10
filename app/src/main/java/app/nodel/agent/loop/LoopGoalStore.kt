package app.nodel.agent.loop

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.nodel.core.data.Outcome
import app.nodel.core.ui.LocalTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Where Nodel keeps its goal's state ([LoopGoal.State]) on this phone: the loop's preferences, so it outlives the loop's
 * own database (started afresh when its schema changes). Also the switch that lets the user stop Nodel changing how it
 * asks, and the promises the goal is scored on, read from Nodel's outcomes.
 */
object LoopGoalStore {
    private const val PREFS = "loop_goal"

    /** True unless the user stopped Nodel changing how it asks. */
    fun on(context: Context) = prefs(context).getBoolean("on", true)

    /** Lets Nodel change how it asks, or stops it: off undoes every change now and logs that the user stopped it. */
    @Synchronized
    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        if (!on) {
            val s = load(context)
            val today = LocalDate.now()
            save(context, s.copy(on = emptySet(), trial = null,
                log = s.log + s.on.map { LoopGoal.Change(today, it, "undone", "you stopped Nodel changing how it asks") }))
        }
    }

    /** The changes in force: none while the user has stopped them. */
    fun levers(context: Context): Set<LoopGoal.Lever> = if (on(context)) load(context).on else emptySet()

    /** Reads the state; an empty one if none was kept or it can't be read. */
    @Synchronized
    fun load(context: Context): LoopGoal.State = runCatching {
        val j = JSONObject(prefs(context).getString("state", null) ?: return LoopGoal.State())
        fun lever(s: String) = LoopGoal.Lever.valueOf(s)
        val on = j.optJSONArray("on")?.let { a -> (0 until a.length()).map { lever(a.getString(it)) }.toSet() }.orEmpty()
        val trial = j.optJSONObject("trial")?.let { t ->
            LoopGoal.Trial(lever(t.getString("lever")), LocalDate.parse(t.getString("from")),
                LoopGoal.Score(t.getInt("closed"), t.getInt("total")))
        }
        val undone = j.optJSONObject("undone")?.let { u -> u.keys().asSequence().associate { lever(it) to LocalDate.parse(u.getString(it)) } }.orEmpty()
        val log = j.optJSONArray("log")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { c ->
                LoopGoal.Change(LocalDate.parse(c.getString("on")), lever(c.getString("lever")), c.getString("action"), c.getString("why"))
            }
        }.orEmpty()
        LoopGoal.State(on, trial, undone, log, j.optString("lastWeek", "").takeIf { it.isNotEmpty() }?.let(LocalDate::parse))
    }.getOrDefault(LoopGoal.State())

    /** Keeps the state (the last 30 changes of the log). */
    @Synchronized
    fun save(context: Context, s: LoopGoal.State) {
        val j = JSONObject()
        j.put("on", JSONArray(s.on.map { it.name }))
        s.trial?.let { t -> j.put("trial", JSONObject().put("lever", t.lever.name).put("from", t.from.toString()).put("closed", t.baseline.closed).put("total", t.baseline.total)) }
        j.put("undone", JSONObject().apply { s.undone.forEach { (l, d) -> put(l.name, d.toString()) } })
        j.put("log", JSONArray(s.log.takeLast(30).map { c -> JSONObject().put("on", c.on.toString()).put("lever", c.lever.name).put("action", c.action).put("why", c.why) }))
        s.lastWeek?.let { j.put("lastWeek", it.toString()) }
        prefs(context).edit().putString("state", j.toString()).apply()
    }

    /** Every promise check-ins follow, as the goal scores them: its day, askings and answer, and when it was closed. */
    fun promises(rows: List<Outcome>): List<LoopGoal.Promise> {
        val zone = ZoneId.systemDefault()
        return rows.mapNotNull { o ->
            val askOn = runCatching { LocalDate.parse(o.askOn) }.getOrNull() ?: return@mapNotNull null
            val answered = o.evidenceDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: o.answerAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            LoopGoal.Promise(askOn, o.asks, o.answer, answered)
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * "Nodel's goal": the goal check-ins work toward, this week's score, what Nodel may change, each change it made with
 * why (and Undo on those in force), and the switch that stops it.
 *
 * @param outcomes Nodel's outcomes, read for the score.
 */
@Composable
fun LoopGoalDialog(outcomes: app.nodel.core.data.OutcomeDao, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(LoopGoal.State()) }
    var score by remember { mutableStateOf<LoopGoal.Score?>(null) }
    var on by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            state = LoopGoalStore.load(ctx); on = LoopGoalStore.on(ctx)
            score = LoopGoal.current(LoopGoalStore.promises(outcomes.all()), LocalDate.now())
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Nodel's goal") },
        text = {
            LazyColumn(Modifier.heightIn(max = 540.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("No promise you write down slips by.", style = MaterialTheme.typography.titleMedium) }
                item {
                    val s = score
                    Text(when {
                        s == null -> "Working it out…"
                        s.total == 0 -> "No promises came due in the weeks it looks at yet."
                        else -> "${s.closed} of ${s.total} promises closed within a week of their day (${s.pct}%). The aim is ${LoopGoal.TARGET}%."
                    }, style = MaterialTheme.typography.bodyMedium)
                }
                item {
                    Text("When it falls short, Nodel changes one thing in how it asks, for the way promises slipped most: questions before " +
                        "other check-ins, an unanswered question asked once more, or asking again the next day after \"Not yet\". After two " +
                        "weeks it keeps the change if it helped, and undoes it if not. Never more notifications than the day's limit.",
                        style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Let Nodel change how it asks", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(on, { v -> on = v; scope.launch(Dispatchers.IO) { LoopGoalStore.setOn(ctx, v); state = LoopGoalStore.load(ctx) } })
                    }
                }
                item { Text("What Nodel changed", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp)) }
                if (state.log.isEmpty()) item { Text("Nothing yet.", style = MaterialTheme.typography.bodySmall, color = t.muted) }
                items(state.log.reversed()) { c ->
                    Column {
                        Text("${c.on.format(DAY)} · ${when (c.action) { "on" -> "Started"; "kept" -> "Kept"; else -> "Undone" }}: ${c.lever.says}",
                            style = MaterialTheme.typography.bodyMedium)
                        Text(c.why.replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.bodySmall, color = t.muted)
                        if (c.action != "undone" && c.lever in state.on && state.log.last { it.lever == c.lever } == c) Row {
                            Spacer(Modifier.width(0.dp))
                            TextButton({ scope.launch(Dispatchers.IO) {
                                val s = LoopGoal.undo(LoopGoalStore.load(ctx), c.lever, LocalDate.now()); LoopGoalStore.save(ctx, s); state = s
                            } }) { Text("Undo") }
                        }
                    }
                }
            }
        },
    )
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
