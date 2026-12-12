package app.nodel.graph

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.core.ui.Fur
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.RoundButton
import app.nodel.core.ui.pageWash
import app.nodel.core.ui.softCard
import kotlin.math.hypot
import kotlinx.coroutines.launch

/** What one run of a query gave: a graph to draw, or rows of values, or the error it failed with. */
private data class QueryOutcome(val view: MemoryMap.View?, val rows: Int, val values: List<String>, val error: String?, val changed: Boolean = false)

/** Memory: a graph browser over long-term memory (a Cypher query and the graph it returns). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(graph: AppGraph, onBack: () -> Unit, onOpenNote: (Long) -> Unit = {}) {
    val t = LocalTokens.current
    var onScreen by remember { mutableStateOf(0 to 0) }
    var hiddenKinds by remember { mutableStateOf(emptySet<String>()) }
    var labelCounts by remember { mutableStateOf(emptyList<Triple<String, Color, Int>>()) }
    var relCounts by remember { mutableStateOf(emptyList<Pair<String, Int>>()) }
    var view by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("graph") }

    Column(Modifier.fillMaxSize().pageWash(t).statusBarsPadding().navigationBarsPadding()) {
        // One slim row (back, title, the two views), so the graph keeps the screen: relate-memory's graph viewer, and a
        // Cypher browser over the same memory.
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack); Spacer(Modifier.width(10.dp))
            Text("Memory", style = MaterialTheme.typography.titleLarge, maxLines = 1,
                modifier = Modifier.weight(1f).semantics { heading() })
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                StartChip("Graph", view == "graph") { view = "graph" }
                StartChip("Cypher", view == "cypher") { view = "cypher" }
            }
        }
        if (view == "cypher") Text("${onScreen.first} nodes · ${onScreen.second} ${if (onScreen.second == 1) "relationship" else "relationships"}",
            style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
        if (view == "graph") MemoryViewer(graph, Modifier.weight(1f)) else run {
            // A small graph browser over memory: a Cypher query, and the nodes and relationships it returns, as stored.
            var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MemoryQueries.presets.first().second) }
            var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MemoryQueries.presets.first().second) }
            var runs by remember { mutableIntStateOf(0) }
            val scope = rememberCoroutineScope()
            val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            // A query that changes memory runs only after the user confirms it below; [confirmed] holds that one query.
            var confirmed by remember { mutableStateOf<String?>(null) }
            var asking by remember { mutableStateOf<String?>(null) }   // the write clause being asked about, e.g. "DELETE"
            val outcome by produceState<QueryOutcome?>(null, query, runs) {
                value = null
                value = try {
                    val writes = app.nodel.memory.MemoryQuery.writeClause(query) != null
                    val started = System.currentTimeMillis()
                    val r = app.nodel.memory.MemoryQuery.run(graph.memory, query, allowWrites = writes && confirmed == query)
                    val ran = System.currentTimeMillis()
                    if (writes) confirmed = null   // one confirmation runs the query once
                    QueryOutcome(MemoryMap.of(r), r.rows, r.values, null, changed = writes).also {
                        android.util.Log.i("NodelGraph", "query: ${r.rows} rows, ${r.nodes.size} nodes, ${r.relationships.size} relationships; " +
                            "run and read ${ran - started} ms, view ${System.currentTimeMillis() - ran} ms")
                    }
                } catch (e: Exception) {
                    android.util.Log.w("NodelGraph", "query failed: ${e.message ?: e.javaClass.simpleName}")
                    QueryOutcome(null, 0, emptyList(), e.message ?: e.javaClass.simpleName)
                }
            }
            fun run(text: String) { asking = null; draft = text; query = text; runs++; hiddenKinds = emptySet(); keyboard?.hide() }
            /** Run from the box: a query that would change memory is asked about first. */
            fun runTyped() {
                val clause = app.nodel.memory.MemoryQuery.writeClause(draft)
                if (clause == null) run(draft) else { asking = clause; keyboard?.hide() }
            }

            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(
                    value = draft, onValueChange = { draft = it }, maxLines = 5,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = t.text),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(t.text),
                    // A web-address keyboard: phone keyboards ignore "no autocorrect" on ordinary text fields and would turn
                    // ToolCall into "Tool call", but they neither correct nor capitalise an address.
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false,
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(t.card).padding(horizontal = 14.dp, vertical = 12.dp)
                        .semantics { contentDescription = "Cypher query" },
                )
                Spacer(Modifier.width(8.dp))
                Text("Run", style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button) { runTyped() }.padding(horizontal = 18.dp, vertical = 12.dp))
            }
            asking?.let { clause ->
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp).clip(RoundedCornerShape(16.dp)).background(t.dangerBg)
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This query changes memory ($clause). It happens at once and can't be undone. Nodel's notes are not touched, but facts you change here may lose their evidence or history.",
                        style = MaterialTheme.typography.bodySmall, color = t.danger)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Run it", style = MaterialTheme.typography.labelLarge, color = Color.White,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(t.danger).clickable(role = Role.Button) { confirmed = draft; run(draft) }.padding(horizontal = 16.dp, vertical = 10.dp))
                        Text("Cancel", style = MaterialTheme.typography.labelLarge, color = t.text,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button) { asking = null }.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                }
            }
            // Ready-made queries, to start from.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MemoryQueries.presets.forEach { (name, text) -> StartChip(name, query == text) { run(text) } }
            }
            // Results overview: node labels and relationship types with counts. Tap a label to hide or show it.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labelCounts.forEach { (label, color, n) ->
                    val off = label in hiddenKinds
                    Text("$label ($n)", style = MaterialTheme.typography.labelMedium, color = if (off) t.muted else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (off) t.fill2 else color)
                            .clickable(role = Role.Switch, onClickLabel = if (off) "Show $label" else "Hide $label") { hiddenKinds = if (off) hiddenKinds - label else hiddenKinds + label }
                            .padding(horizontal = 10.dp, vertical = 5.dp))
                }
                relCounts.forEach { (label, n) ->
                    Text("$label ($n)", style = MaterialTheme.typography.labelMedium, color = t.text, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.fill2).padding(horizontal = 8.dp, vertical = 5.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp).softCard(t)) {
                val o = outcome
                val view = o?.view
                // A result with no graph (values, nothing, or an error) clears the overview of the one before.
                androidx.compose.runtime.LaunchedEffect(o) { if (o != null && (o.view == null || o.view.nodes.isEmpty())) { labelCounts = emptyList(); relCounts = emptyList(); onScreen = 0 to 0 } }
                when {
                    o == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    o.error != null -> Text(o.error, color = t.danger, style = MaterialTheme.typography.bodyMedium,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.align(Alignment.TopStart).padding(18.dp))
                    view == null || view.nodes.isEmpty() -> Column(Modifier.align(Alignment.TopStart).padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // A query that returns values, not a graph: show the rows.
                        Text(if (o.changed && o.rows == 0) "Done. Memory was changed; the query returned nothing to draw." else if (o.rows == 0) "The query returned nothing." else "${o.rows} ${if (o.rows == 1) "row" else "rows"}, no nodes to draw.",
                            style = MaterialTheme.typography.bodyMedium, color = t.muted)
                        o.values.forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
                    }
                    else -> GraphExplorer(view, hiddenKinds,
                        neighbours = { id -> MemoryMap.of(app.nodel.memory.MemoryQuery.run(graph.memory, MemoryQueries.NEIGHBOURS, mapOf("id" to id))) },
                        onOpenMessage = { messageId -> scope.launch { graph.noteMemory.noteOfMessage(messageId)?.let(onOpenNote) } },
                        onSummary = { ex ->
                            labelCounts = ex.nodes.values.groupBy { it.label }.map { (l, ns) -> Triple(l, ns.first().color, ns.size) }.sortedByDescending { it.third }
                            relCounts = ex.edges.values.groupingBy { it.label }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
                            onScreen = ex.nodes.size to ex.edges.size
                        })
                }
            }
        }
    }
}

@Composable
private fun StartChip(label: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (selected) t.ink else t.card).clickable(role = Role.Button, onClick = onClick)
        .padding(start = if (dot != null) 6.dp else 14.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Box(Modifier.size(18.dp).clip(CircleShape).background(dot), contentAlignment = Alignment.Center) {
            Text(app.nodel.graph.PersonText.initial(label), style = MaterialTheme.typography.labelSmall, color = Color.White) }; Spacer(Modifier.width(6.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) t.inkLabel else t.text)
    }
}

internal fun segDist(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a; val len2 = ab.x * ab.x + ab.y * ab.y
    if (len2 == 0f) return (p - a).getDistance()
    val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * ab.x), p.y - (a.y + t * ab.y))
}

