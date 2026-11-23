package app.brain2.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.brain2.AppGraph
import app.brain2.data.EntityStat
import app.brain2.data.FactSource
import app.brain2.data.Relation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The memory explorer: the context graph as the Neo4j Browser shows it. Start from one node; tap a node to select it
 * (a ring offers expand, open and hide); double-tap or "expand" brings in its neighbours: for a person, place or
 * thing its typed relationships and the memories it appears in; for a memory, who it involves, the memories it is
 * linked to (replaces, led to, because, fulfils) and the note it came from; for a note, the memories in it.
 * A live force layout settles the graph; drag a node to move and pin it.
 */

internal data class XNode(
    val key: String, val kind: Kind, val id: Long, val label: String, val caption: String, val color: Color,
    val date: String, val props: List<String>, val detail: String? = null, val weight: Int = 0, val noteId: Long? = null,
) { enum class Kind { ENTITY, FACT, NOTE } }

internal data class XEdge(val from: String, val to: String, val label: String, val directed: Boolean, val relation: Relation? = null) {
    val key get() = "$from|$label|$to"
}

/** Graph state, positions, physics and camera. Plain collections; [version] and [frame] trigger redraws. */
internal class Explorer(val density: Float) {
    val nodes = LinkedHashMap<String, XNode>()
    val edges = LinkedHashMap<String, XEdge>()
    val pos = HashMap<String, Offset>()
    private val vel = HashMap<String, Offset>()
    val pinned = HashSet<String>()
    val expanded = LinkedHashSet<String>()
    val more = HashMap<String, String>()
    var selected by mutableStateOf<String?>(null)
    var version by mutableIntStateOf(0)
    var frame by mutableIntStateOf(0)
    var kick by mutableIntStateOf(0)
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var alpha = 0f
    var seededFor: StartPoint? = null
    private val link = 105f * density
    var autoFit = false
    /** A node the camera is gliding to (after expand or a breadcrumb tap). */
    var follow: String? = null

    /** Moves the camera a step towards [follow], keeping it in the upper part of the canvas (the panel sits below). */
    fun followStep(size: IntSize) {
        val k = follow ?: return
        val p = pos[k] ?: run { follow = null; return }
        val target = -p * scale + Offset(0f, -size.height * 0.18f)
        val d = target - pan
        if (d.getDistance() < 2f) { pan = target; follow = null; return }
        pan += d * 0.14f
        frame++
    }
    private val rnd = java.util.Random(7)

    fun clear() { nodes.clear(); edges.clear(); pos.clear(); vel.clear(); pinned.clear(); expanded.clear(); more.clear(); selected = null; version++ }

    fun radius(n: XNode) = when (n.kind) {
        XNode.Kind.ENTITY -> (24f + 2.2f * sqrt(n.weight.coerceAtMost(30).toFloat())) * density
        XNode.Kind.FACT -> 25f * density
        XNode.Kind.NOTE -> 19f * density
    }

    fun add(n: XNode, near: String?) {
        if (n.key in nodes) return
        nodes[n.key] = n
        val c = near?.let { pos[it] } ?: Offset.Zero
        val a = rnd.nextDouble() * Math.PI * 2
        pos[n.key] = if (near == null && nodes.size == 1) Offset.Zero else c + Offset((cos(a) * link).toFloat(), (sin(a) * link).toFloat())
        vel[n.key] = Offset.Zero
    }

    fun connect(e: XEdge) { if (e.from in nodes && e.to in nodes && e.key !in edges) edges[e.key] = e }

    fun neighbours(key: String) = edges.values.mapNotNull { if (it.from == key) it.to else if (it.to == key) it.from else null }.toSet()

    fun degree(key: String) = edges.values.count { it.from == key || it.to == key }

    fun reheat(a: Float = 0.9f) { alpha = max(alpha, a); kick++ }

    /** Remove the neighbours that only hang off this node (Neo4j's collapse). */
    fun collapse(key: String) {
        neighbours(key).filter { it !in expanded && degree(it) <= 1 }.forEach { remove(it) }
        expanded -= key; more -= key; version++; reheat(0.5f)
    }

    fun remove(key: String) {
        nodes -= key; pos -= key; vel -= key; pinned -= key; expanded -= key; more -= key
        edges.entries.removeAll { it.value.from == key || it.value.to == key }
        if (selected == key) selected = null
        version++
    }

    /** One step of a d3-style force layout: charge, links, collision and a weak pull to the centre. */
    fun step(visible: Set<String>) {
        val keys = nodes.keys.filter { it in visible }
        val f = HashMap<String, Offset>(); keys.forEach { f[it] = Offset.Zero }
        for (i in keys.indices) for (j in i + 1 until keys.size) {
            val a = keys[i]; val b = keys[j]
            val d = pos.getValue(a) - pos.getValue(b)
            val dist = max(d.getDistance(), 1f)
            if (dist > link * 3.5f) continue
            val minD = radius(nodes.getValue(a)) + radius(nodes.getValue(b)) + 16f * density
            // Short-range charge (falls off with distance squared) plus hard collision.
            var push = link * link * link * 0.09f / (dist * dist)
            if (dist < minD) push += (minD - dist) * 2.5f
            val u = d / dist
            f[a] = f.getValue(a) + u * push; f[b] = f.getValue(b) - u * push
        }
        edges.values.forEach { e ->
            if (e.from !in visible || e.to !in visible) return@forEach
            val d = pos.getValue(e.to) - pos.getValue(e.from)
            val dist = max(d.getDistance(), 1f)
            val pull = (dist - link) * 0.22f
            val u = d / dist
            f[e.from] = f.getValue(e.from) + u * pull; f[e.to] = f.getValue(e.to) - u * pull
        }
        keys.forEach { k ->
            if (k in pinned) { vel[k] = Offset.Zero; return@forEach }
            val g = -pos.getValue(k) * 0.02f
            var v = (vel.getValue(k) + (f.getValue(k) + g) * 0.08f * alpha) * 0.6f
            val sp = v.getDistance(); val cap = 40f * density
            if (sp > cap) v = v / sp * cap
            vel[k] = v; pos[k] = pos.getValue(k) + v
        }
        alpha *= 0.975f
        frame++
    }

    fun nodeAt(world: Offset, visible: Set<String>): String? =
        nodes.values.filter { it.key in visible }.lastOrNull { (pos.getValue(it.key) - world).getDistance() <= radius(it) + 6f * density }?.key

    /** Zoom and centre so every visible node fits, above the properties panel when one is open. */
    fun fit(size: IntSize, visible: Set<String>) {
        val ps = visible.mapNotNull { pos[it] }
        if (ps.isEmpty() || size.width == 0) { scale = 1f; pan = Offset.Zero; return }
        val minX = ps.minOf { it.x }; val maxX = ps.maxOf { it.x }; val minY = ps.minOf { it.y }; val maxY = ps.maxOf { it.y }
        val padding = 90f * density
        val inset = if (selected != null) 190f * density else 0f
        scale = min(size.width / (maxX - minX + padding), (size.height - inset) / (maxY - minY + padding)).coerceIn(0.3f, 1.4f)
        pan = -Offset((minX + maxX) / 2f, (minY + maxY) / 2f) * scale - Offset(0f, inset / 2f)
        follow = null; frame++
    }
}

/** Builds nodes from Room (the record) and expands them. */
internal class ExplorerData(private val g: AppGraph) {
    private val factLimit = 6

    suspend fun entity(id: Long, stats: Map<Long, EntityStat>): XNode? {
        val e = g.db.memory().entity(id) ?: return null
        val self = e.attributesJson.contains("\"self\":true")
        val n = stats[id]?.facts ?: 0
        return XNode("e:$id", XNode.Kind.ENTITY, id, labelOf(e.type), if (self) "You" else e.canonicalName, typeColor(e.type), e.firstSeen.take(10),
            listOfNotNull("$n memories", relationshipOf(e.attributesJson), "since ${short(e.firstSeen)}", "last ${short(e.lastSeen)}"), weight = n)
    }

    fun fact(f: FactSource) = XNode("f:${f.id}", XNode.Kind.FACT, f.id, f.type, f.summary, factColor(f.type, false),
        (f.factDate ?: f.noteDate).take(10), listOf(short(f.factDate ?: f.noteDate)), detail = f.summary, noteId = f.noteId)

    suspend fun note(id: Long): XNode? {
        val n = g.db.notes().get(id) ?: return null
        return XNode("n:$id", XNode.Kind.NOTE, id, "Note", short(n.noteDate), Color(0xFF8A919C), n.noteDate.take(10),
            listOf(kindLabel(n.kind), short(n.noteDate)), detail = n.text.take(180))
    }

    suspend fun expand(ex: Explorer, key: String, relations: List<Relation>, stats: Map<Long, EntityStat>) {
        val n = ex.nodes[key] ?: return
        when (n.kind) {
            XNode.Kind.ENTITY -> {
                relations.filter { it.subjectId == n.id || it.objectId == n.id }.forEach { r ->
                    val other = if (r.subjectId == n.id) r.objectId else r.subjectId
                    entity(other, stats)?.let { ex.add(it, key) }
                    ex.connect(XEdge("e:${r.subjectId}", "e:${r.objectId}", relationLabel(r), r.predicate !in app.brain2.graph.Ontology.SYMMETRIC, r))
                }
                val facts = g.db.memory().factsForEntity(n.id)
                facts.take(factLimit).forEach { f -> ex.add(fact(f), key); ex.connect(XEdge("f:${f.id}", key, "involves", true)) }
                if (facts.size > factLimit) ex.more[key] = "Showing the ${factLimit} newest of ${facts.size} memories"
            }
            XNode.Kind.FACT -> {
                g.db.retrieval().entitiesForFacts(listOf(n.id)).distinctBy { it.entityId }.forEach { fe ->
                    entity(fe.entityId, stats)?.let { ex.add(it, key) }
                    ex.connect(XEdge(key, "e:${fe.entityId}", "involves", true))
                }
                val links = g.db.graph().linksTouching(listOf(n.id))
                val others = links.map { if (it.fromFactId == n.id) it.toFactId else it.fromFactId }.distinct()
                if (others.isNotEmpty()) g.db.retrieval().facts(others).forEach { ex.add(fact(it), key) }
                links.forEach { l -> ex.connect(XEdge("f:${l.fromFactId}", "f:${l.toFactId}", linkLabel(l.relation), true)) }
                n.noteId?.let { nid -> note(nid)?.let { ex.add(it, key); ex.connect(XEdge(key, it.key, "from note", true)) } }
            }
            XNode.Kind.NOTE -> {
                val ids = g.db.graph().observeFactsForNote(n.id).first().filter { it.state != app.brain2.data.Fact.State.REJECTED }.map { it.id }
                if (ids.isNotEmpty()) g.db.retrieval().facts(ids).forEach { f -> ex.add(fact(f), key); ex.connect(XEdge(fact(f).key, key, "from note", true)) }
            }
        }
        ex.expanded += key; ex.follow = key; ex.version++; ex.reheat()
    }

    /** "Everyone": every entity with a typed relationship, and those relationships. */
    suspend fun everyone(ex: Explorer, relations: List<Relation>, stats: Map<Long, EntityStat>) {
        relations.flatMap { listOf(it.subjectId, it.objectId) }.distinct().forEach { id -> entity(id, stats)?.let { ex.add(it, null) } }
        relations.forEach { r -> ex.connect(XEdge("e:${r.subjectId}", "e:${r.objectId}", relationLabel(r), r.predicate !in app.brain2.graph.Ontology.SYMMETRIC, r)) }
        ex.version++; ex.reheat(1f)
    }

    companion object {
        fun short(d: String) = runCatching { java.time.LocalDate.parse(d.take(10)).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK)) }.getOrDefault(d)
        fun linkLabel(kind: String) = when (kind) { "supersedes" -> "replaces"; "led_to" -> "led to"; "because" -> "because"; "fulfils" -> "fulfils"; else -> kind.replace('_', ' ') }
    }
}

/**
 * The explorer canvas plus its overlays: breadcrumb, zoom controls, the selected node's properties and actions.
 * [start] is the entity to begin from (null = the most connected person).
 */
@Composable
internal fun GraphExplorer(
    graph: AppGraph, relations: List<Relation>, stats: List<EntityStat>, start: StartPoint, asOf: String,
    onOpenEntity: (Long) -> Unit, onOpenNote: (Long) -> Unit, onRelation: (Relation) -> Unit, onSummary: (Explorer) -> Unit,
) {
    val t = LocalTokens.current
    val density = LocalDensity.current.density
    val ex = remember { Explorer(density) }
    val data = remember { ExplorerData(graph) }
    val scope = rememberCoroutineScope()
    val statMap = remember(stats) { stats.associateBy { it.id } }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var loading by remember { mutableStateOf(true) }
    val measurer = rememberTextMeasurer()
    val icExpand = rememberVectorPainter(Icons.Outlined.Hub)
    val icCollapse = rememberVectorPainter(Icons.Outlined.UnfoldLess)
    val icOpen = rememberVectorPainter(Icons.Outlined.OpenInNew)
    val icHide = rememberVectorPainter(Icons.Outlined.VisibilityOff)

    // Seed whenever the start point changes.
    LaunchedEffect(start) {
        if (ex.nodes.isNotEmpty() && start == ex.seededFor) return@LaunchedEffect
        loading = true
        ex.clear(); ex.seededFor = start
        when (start) {
            is StartPoint.Everyone -> data.everyone(ex, relations, statMap)
            is StartPoint.Entities -> {
                val ids = start.ids.ifEmpty {
                    val self = graph.db.graph().selfEntity()?.id
                    listOfNotNull(self?.takeIf { s -> relations.any { it.subjectId == s || it.objectId == s } }
                        ?: stats.filter { it.type == "person" }.maxByOrNull { it.facts }?.id)
                }
                ids.forEach { id -> data.entity(id, statMap)?.let { ex.add(it, null) } }
                ids.forEach { data.expand(ex, "e:$it", relations, statMap) }
            }
        }
        ex.scale = 1f; ex.pan = Offset.Zero; ex.autoFit = true; ex.selected = null
        loading = false
        onSummary(ex)
    }
    // Physics: runs while the layout is warm, then sleeps until the next kick.
    LaunchedEffect(ex.kick) {
        while (ex.alpha > 0.01f || ex.follow != null) {
            withFrameNanos { }
            if (ex.alpha > 0.01f) ex.step(visibleKeys(ex, relations, asOf))
            ex.followStep(size)
            if (ex.autoFit && ex.alpha < 0.12f) { ex.fit(size, visibleKeys(ex, relations, asOf)); ex.autoFit = false }
        }
    }
    LaunchedEffect(ex.version) { onSummary(ex) }

    fun expandOrCollapse(key: String) {
        if (key in ex.expanded) ex.collapse(key) else scope.launch { data.expand(ex, key, relations, statMap) }
    }
    fun open(key: String) {
        val n = ex.nodes[key] ?: return
        when (n.kind) { XNode.Kind.ENTITY -> onOpenEntity(n.id); XNode.Kind.FACT -> n.noteId?.let(onOpenNote); XNode.Kind.NOTE -> onOpenNote(n.id) }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        @Suppress("UNUSED_VARIABLE") val redraw = ex.frame + ex.version
        Canvas(
            Modifier.fillMaxSize().pointerInput(relations, asOf) {
                var lastTap = ""; var lastTapAt = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val c = Offset(size.width / 2f, size.height / 2f)
                    fun world(p: Offset) = (p - c - ex.pan) / ex.scale
                    fun screen(w: Offset) = c + ex.pan + w * ex.scale
                    val visible = visibleKeys(ex, relations, asOf)
                    // Ring buttons around the selected node come first.
                    val ringHit = ex.selected?.takeIf { it in visible }?.let { sel ->
                        ringButtons(ex, sel, density).withIndex().firstOrNull { (_, b) -> (screen(ex.pos.getValue(sel)) + b - down.position).getDistance() < 20f * density }?.index
                    }
                    val hit = if (ringHit == null) ex.nodeAt(world(down.position), visible) else null
                    var moved = false
                    val slop = viewConfiguration.touchSlop
                    if (ringHit != null) {
                        do { val ev = awaitPointerEvent() } while (ev.changes.any { it.pressed })
                        val sel = ex.selected ?: return@awaitEachGesture
                        when (ringHit) { 0 -> expandOrCollapse(sel); 1 -> open(sel); 2 -> ex.remove(sel) }
                        return@awaitEachGesture
                    }
                    if (hit != null) {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            if (!moved && (ch.position - down.position).getDistance() > slop) moved = true
                            if (moved) {
                                ex.pos[hit] = ex.pos.getValue(hit) + (ch.position - ch.previousPosition) / ex.scale
                                ex.pinned += hit; ex.reheat(0.3f); ex.frame++
                                ch.consume()
                            }
                        }
                        if (!moved) {
                            val now = System.currentTimeMillis()
                            if (lastTap == hit && now - lastTapAt < 320) { expandOrCollapse(hit); lastTap = "" }
                            else { ex.selected = hit; lastTap = hit; lastTapAt = now }
                        }
                    } else {
                        var travel = 0f
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.none { it.pressed }) break
                            val zoom = ev.calculateZoom(); val p = ev.calculatePan()
                            travel += p.getDistance() + kotlin.math.abs(zoom - 1f) * 200f
                            if (travel > slop) moved = true
                            if (moved) {
                                val centroid = ev.changes.filter { it.pressed }.map { it.position }.let { ps -> ps.fold(Offset.Zero) { a, b -> a + b } / ps.size.toFloat() }
                                val newScale = (ex.scale * zoom).coerceIn(0.3f, 3f)
                                val k = newScale / ex.scale
                                ex.pan = (ex.pan - (centroid - c)) * k + (centroid - c) + p
                                ex.scale = newScale
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (!moved) {
                            // A tap on a typed relationship opens it; anywhere else clears the selection.
                            val tap = down.position
                            val rel = ex.edges.values.filter { it.relation != null && it.from in visible && it.to in visible }
                                .minByOrNull { segDist(tap, screen(ex.pos.getValue(it.from)), screen(ex.pos.getValue(it.to))) }
                                ?.takeIf { segDist(tap, screen(ex.pos.getValue(it.from)), screen(ex.pos.getValue(it.to))) < 22f * density }
                            if (rel?.relation != null) onRelation(rel.relation) else ex.selected = null
                        }
                    }
                }
            },
        ) {
            redraw.hashCode()
            val c = Offset(size.width / 2f, size.height / 2f)
            fun screen(w: Offset) = c + ex.pan + w * ex.scale
            // Dot grid that moves with the camera.
            val step = 24.dp.toPx() * ex.scale.coerceIn(0.6f, 1.6f)
            val ox = ((c.x + ex.pan.x) % step + step) % step; val oy = ((c.y + ex.pan.y) % step + step) % step
            var gx = ox
            while (gx < size.width) { var gy = oy; while (gy < size.height) { drawCircle(Color(0xFFE3E6EA), 1.3f, Offset(gx, gy)); gy += step }; gx += step }

            val visible = visibleKeys(ex, relations, asOf)
            val sel = ex.selected?.takeIf { it in visible }
            val focus = sel?.let { ex.neighbours(it) + it }.orEmpty()
            val edgeGrey = Color(0xFFA5ABB6)
            ex.edges.values.forEach { e ->
                if (!edgeVisible(e, visible, asOf)) return@forEach
                val na = ex.nodes.getValue(e.from); val nb = ex.nodes.getValue(e.to)
                val pa = screen(ex.pos.getValue(e.from)); val pb = screen(ex.pos.getValue(e.to))
                val d = pb - pa; val len = d.getDistance(); if (len < 1f) return@forEach
                val u = d / len
                val start = pa + u * ex.radius(na) * ex.scale; val end = pb - u * ex.radius(nb) * ex.scale
                val hot = sel != null && (e.from == sel || e.to == sel)
                val faded = sel != null && !hot
                val col = when { hot -> e.relation?.let { relationColor(it.predicate).copy(red = relationColor(it.predicate).red * 0.8f) } ?: Color(0xFF4B5361); faded -> edgeGrey.copy(alpha = 0.35f); else -> edgeGrey }
                drawLine(col, start, end, strokeWidth = (if (hot) 2.4f else 1.6f) * density)
                if (e.directed) {
                    val nrm = Offset(-u.y, u.x); val al = 9f * density; val aw = 4.5f * density
                    drawPath(Path().apply {
                        moveTo(end.x, end.y); lineTo(end.x - u.x * al + nrm.x * aw, end.y - u.y * al + nrm.y * aw)
                        lineTo(end.x - u.x * al - nrm.x * aw, end.y - u.y * al - nrm.y * aw); close()
                    }, col)
                }
                if ((end - start).getDistance() > 56f * density && ex.scale > 0.55f) {
                    val lab = measurer.measure(e.label, TextStyle(color = if (faded) col else if (hot) col else Color(0xFF6B7078), fontSize = 9.5.sp, fontFamily = Inter, fontWeight = FontWeight.Medium))
                    var deg = Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat()
                    if (deg > 90f) deg -= 180f; if (deg < -90f) deg += 180f
                    val mid = (start + end) / 2f
                    rotate(deg, mid) {
                        drawRoundRect(Color.White, topLeft = mid - Offset(lab.size.width / 2f + 4f, lab.size.height / 2f),
                            size = Size(lab.size.width + 8f, lab.size.height.toFloat()), cornerRadius = CornerRadius(6f))
                        drawText(lab, topLeft = mid - Offset(lab.size.width / 2f, lab.size.height / 2f))
                    }
                }
            }
            ex.nodes.values.forEach { n ->
                if (n.key !in visible) return@forEach
                val p = screen(ex.pos.getValue(n.key)); val r = ex.radius(n) * ex.scale
                val faded = sel != null && n.key !in focus
                val a = if (faded) 0.3f else 1f
                if (n.key == sel) {
                    // Neo4j's ring: a grey donut with the actions on it.
                    drawCircle(Color(0xFFE6E8EC), r + 24f * density, p, style = Stroke(36f * density))
                }
                if (n.kind == XNode.Kind.NOTE) {
                    drawRoundRect(n.color.copy(alpha = a), p - Offset(r, r), Size(r * 2, r * 2), CornerRadius(r * 0.35f))
                } else {
                    drawCircle(n.color.copy(alpha = a), r, p)
                    drawCircle(Color(n.color.red * 0.75f, n.color.green * 0.75f, n.color.blue * 0.75f, a), r, p, style = Stroke(1.5f * density))
                }
                if (n.key in ex.expanded) drawCircle(Color.White.copy(alpha = 0.9f * a), 3f * density, p + Offset(0f, r - 6f * density))
                if (n.key in ex.pinned) drawCircle(Color(0xFF16181D).copy(alpha = a), 3.5f * density, p + Offset(r * 0.7f, -r * 0.7f))
                val text = if (n.kind == XNode.Kind.FACT) n.caption.split(' ').take(4).joinToString(" ") else n.caption
                val one = ' ' !in text.trim()
                val cap = measurer.measure(text, TextStyle(color = Color.White.copy(alpha = if (faded) 0.6f else 1f), fontSize = (if (n.kind == XNode.Kind.ENTITY) 10f else 8.5f).sp * ex.scale.coerceIn(0.7f, 1.6f),
                    fontFamily = Inter, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                    overflow = TextOverflow.Ellipsis, maxLines = if (one) 1 else if (n.kind == XNode.Kind.FACT) 3 else 2, softWrap = !one,
                    constraints = Constraints(maxWidth = (r * 1.75f).toInt().coerceAtLeast(1)))
                drawText(cap, topLeft = p - Offset(cap.size.width / 2f, cap.size.height / 2f))
            }
            sel?.let { s ->
                val p = screen(ex.pos.getValue(s))
                val icons = listOf(if (s in ex.expanded) icCollapse else icExpand, icOpen, icHide)
                ringButtons(ex, s, density).forEachIndexed { i, b ->
                    val bc = p + b
                    drawCircle(Color(0xFF16181D), 17f * density, bc)
                    val isz = 18f * density
                    translate(bc.x - isz / 2, bc.y - isz / 2) { with(icons[i]) { draw(Size(isz, isz), colorFilter = ColorFilter.tint(Color.White)) } }
                }
            }
        }

        if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center))

        // Breadcrumb: the nodes you expanded, in order. Tap one to fly to it.
        if (ex.expanded.isNotEmpty()) Row(Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp, end = 60.dp).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically) {
            ex.version.hashCode()
            ex.expanded.toList().forEachIndexed { i, k ->
                val n = ex.nodes[k] ?: return@forEachIndexed
                if (i > 0) Text("›", style = MaterialTheme.typography.labelLarge, color = t.faint, modifier = Modifier.padding(horizontal = 4.dp))
                Row(Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable {
                    ex.selected = k; ex.follow = k; ex.kick++
                }.padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(n.color)); Spacer(Modifier.width(6.dp))
                    Text(n.caption.take(18), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        Column(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CanvasButton(Icons.Outlined.Add, "Zoom in") { ex.scale = (ex.scale * 1.25f).coerceAtMost(3f); ex.pan = ex.pan * 1.25f }
            CanvasButton(Icons.Outlined.Remove, "Zoom out") { ex.scale = (ex.scale / 1.25f).coerceAtLeast(0.3f); ex.pan = ex.pan / 1.25f }
            CanvasButton(Icons.Outlined.CenterFocusStrong, "Fit to screen") { ex.fit(size, visibleKeys(ex, relations, asOf)) }
        }

        // Properties of the selected node, with the same actions as the ring.
        val sel = ex.selected?.let { ex.nodes[it] }
        if (sel != null) NodePanel(sel, sel.key in ex.expanded, ex.more[sel.key], Modifier.align(Alignment.BottomCenter).padding(10.dp),
            onExpand = { expandOrCollapse(sel.key) }, onOpen = { open(sel.key) }, onHide = { ex.remove(sel.key) }, onClose = { ex.selected = null })
        else if (!loading) Text("Tap a node to select it. Double-tap to expand it. Drag to move.", style = MaterialTheme.typography.labelMedium, color = t.muted,
            textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(50)).background(t.card)
                .padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

/** Where the explorer starts. */
internal sealed interface StartPoint {
    data class Entities(val ids: List<Long>) : StartPoint
    data object Everyone : StartPoint
}

/** Visible nodes as of a date: entities by first mention, memories by their date, typed relationships by validity. */
private fun visibleKeys(ex: Explorer, @Suppress("UNUSED_PARAMETER") relations: List<Relation>, asOf: String): Set<String> =
    ex.nodes.values.filter { it.date.isBlank() || it.date <= asOf }.map { it.key }.toSet()

private fun edgeVisible(e: XEdge, visible: Set<String>, asOf: String) = e.from in visible && e.to in visible &&
    (e.relation == null || ((e.relation.validFrom).take(10) <= asOf && (e.relation.validTo == null || e.relation.validTo.take(10) > asOf)))

/** Offsets (from the node centre, in px) of the three ring buttons: expand (top), open (lower right), hide (lower left). */
private fun ringButtons(ex: Explorer, key: String, density: Float): List<Offset> {
    val r = ex.radius(ex.nodes.getValue(key)) * ex.scale + 24f * density
    return listOf(-90.0, 30.0, 150.0).map { a -> Offset((cos(Math.toRadians(a)) * r).toFloat(), (sin(Math.toRadians(a)) * r).toFloat()) }
}

@Composable
private fun CanvasButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(38.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(t.card).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun NodePanel(n: XNode, expanded: Boolean, more: String?, modifier: Modifier,
                      onExpand: () -> Unit, onOpen: () -> Unit, onHide: () -> Unit, onClose: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x22000000), spotColor = Color(0x3316181D))
        .clip(RoundedCornerShape(24.dp)).background(t.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n.label, style = MaterialTheme.typography.labelMedium, color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(n.color).padding(horizontal = 10.dp, vertical = 4.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (n.kind == XNode.Kind.FACT) n.props.firstOrNull().orEmpty() else n.caption, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box(Modifier.size(32.dp).clip(CircleShape).background(t.fill).clickable(onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, "Close", tint = t.text, modifier = Modifier.size(16.dp))
            }
        }
        n.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        if (n.kind == XNode.Kind.ENTITY) Text(n.props.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
        more?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelAction(if (expanded) Icons.Outlined.UnfoldLess else Icons.Outlined.Hub, if (expanded) "Collapse" else "Expand", Modifier.weight(1.2f), primary = true, onClick = onExpand)
            PanelAction(Icons.Outlined.OpenInNew, "Open", Modifier.weight(1f), onClick = onOpen)
            PanelAction(Icons.Outlined.VisibilityOff, "Hide", Modifier.weight(1f), onClick = onHide)
        }
    }
}

@Composable
private fun PanelAction(icon: ImageVector, label: String, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(modifier.clip(RoundedCornerShape(50)).background(if (primary) t.ink else t.fill).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (primary) t.inkLabel else t.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (primary) t.inkLabel else t.text)
    }
}
