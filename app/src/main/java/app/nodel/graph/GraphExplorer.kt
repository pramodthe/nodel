package app.nodel.graph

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodel.core.ui.Inter
import app.nodel.core.ui.LocalTokens
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * The memory browser's canvas: the nodes and relationships a Cypher query returned, drawn as a graph database browser
 * draws them. A node is a circle coloured by its label, captioned with one of its properties; a relationship is an
 * arrow labelled with its type. Tap a node or a relationship to see its details (labels or type, id, properties).
 * Double-tap a node, or "Expand", to bring in the nodes it is connected to. A live force layout settles the graph;
 * drag a node to move and pin it.
 */

internal data class XNode(
    val key: String, val kind: Kind, val id: Long, val label: String, val caption: String, val color: Color,
    val date: String, val props: List<String>, val detail: String? = null, val weight: Int = 0, val noteId: Long? = null,
    /** The node's labels and stored properties, for the details panel. */
    val labels: List<String> = listOf(label), val table: List<Pair<String, String>> = emptyList(),
) { enum class Kind { ENTITY, FACT, NOTE } }

/** A relationship drawn as an arrow: its type as the label, and its id and stored properties for the details panel. */
internal data class XEdge(val from: String, val to: String, val label: String, val directed: Boolean, val ended: Boolean = false,
                          val id: String = "", val table: List<Pair<String, String>> = emptyList()) {
    val key get() = id.ifEmpty { "$from|$label|$to" }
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
    /** Node labels the user switched off ("Place"): those nodes and their lines are not drawn. */
    var hidden: Set<String> = emptySet()
    private val link = 100f * density
    var autoFit = false
    /** A node the camera is gliding to (after expand or a breadcrumb tap). */
    var follow: String? = null
    /** True while an arrangement ([conversations], [levels]) is the layout: the force layout leaves it alone. */
    var arranged = false
    /** The width of the newest conversation's column, while [conversations] is the layout; 0 otherwise. */
    private var firstColumn = 0f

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
        // Small dots, as Obsidian and Bloom draw a whole memory: size says how connected a node is, not how loud.
        XNode.Kind.ENTITY -> (7f + 1.3f * sqrt(n.weight.coerceAtMost(40).toFloat())) * density
        XNode.Kind.FACT -> 9f * density
        XNode.Kind.NOTE -> 7f * density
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

    fun reheat(a: Float = 0.9f) { arranged = false; firstColumn = 0f; alpha = max(alpha, a); kick++ }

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
            if (dist > link * 4f) continue
            val minD = radius(nodes.getValue(a)) + radius(nodes.getValue(b)) + 14f * density
            // Short-range charge (falls off with distance squared) plus hard collision.
            var push = link * link * link * 0.12f / (dist * dist)
            if (dist < minD) push += (minD - dist) * 3f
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
            val g = -pos.getValue(k) * (if (keys.size > 15) 0.018f else 0.035f)
            var v = (vel.getValue(k) + (f.getValue(k) + g) * 0.08f * alpha) * 0.6f
            val sp = v.getDistance(); val cap = 40f * density
            if (sp > cap) v = v / sp * cap
            vel[k] = v; pos[k] = pos.getValue(k) + v
        }
        alpha *= 0.985f
        frame++
    }

    /**
     * The room a dot takes with its labels, at 1:1 zoom: its type above, its caption below (cut to 18 letters), as
     * wide as the wider of the two.
     */
    fun box(n: XNode): Size {
        val text = max(n.caption.take(18).length.toFloat(), n.label.length * 0.8f) * 6.5f * density + 8f * density
        return Size(max(radius(n) * 2f, text), radius(n) * 2f + 30f * density)
    }

    /**
     * Pushes apart any dots whose labels still overlap after the layout cools, along the shorter way out, so the end
     * state can be read.
     */
    fun separate(visible: Set<String>, iterations: Int = 40) {
        val keys = nodes.keys.filter { it in visible }
        repeat(iterations) {
            var moved = false
            for (i in keys.indices) for (j in i + 1 until keys.size) {
                val a = keys[i]; val b = keys[j]
                val pa = pos.getValue(a); val pb = pos.getValue(b)
                val ba = box(nodes.getValue(a)); val bb = box(nodes.getValue(b))
                val ox = (ba.width + bb.width) / 2f + 6f * density - kotlin.math.abs(pb.x - pa.x)
                val oy = (ba.height + bb.height) / 2f + 4f * density - kotlin.math.abs(pb.y - pa.y)
                if (ox <= 0f || oy <= 0f) continue
                // Out along whichever way is shorter; a tie (same spot) goes sideways.
                val shift = if (oy < ox) Offset(0f, if (pb.y >= pa.y) oy / 2f else -oy / 2f)
                    else Offset(if (pb.x >= pa.x) ox / 2f else -ox / 2f, 0f)
                if (a !in pinned) pos[a] = pa - shift
                if (b !in pinned) pos[b] = pb + shift
                moved = true
            }
            if (!moved) return@repeat
        }
        frame++
    }

    fun nodeAt(world: Offset, visible: Set<String>): String? {
        // Dots are tiny at fit scale; keep the tap target at least ~14 dp on screen.
        val reach = 14f * density / scale.coerceAtLeast(0.3f)
        return nodes.values.filter { it.key in visible }.lastOrNull { (pos.getValue(it.key) - world).getDistance() <= max(radius(it), reach) }?.key
    }

    /**
     * Keeps the graph in reach while dragging: its centre can move at most about half a screen past each edge, so a
     * stray swipe can't fling every node out of view.
     */
    fun clampPan(size: IntSize, visible: Set<String>) {
        val ps = visible.mapNotNull { pos[it] }
        if (ps.isEmpty() || size.width == 0) return
        val cx = (ps.minOf { it.x } + ps.maxOf { it.x }) / 2f * scale; val cy = (ps.minOf { it.y } + ps.maxOf { it.y }) / 2f * scale
        val hx = size.width * 0.5f; val hy = size.height * 0.5f
        pan = Offset((pan.x).coerceIn(-cx - hx, -cx + hx), (pan.y).coerceIn(-cy - hy, -cy + hy))
    }

    /**
     * Zoom and centre so every visible node fits in the room the canvas leaves: clear of the zoom buttons on the right,
     * with room for the captions, and above the details panel (or the hint) at the bottom.
     */
    fun fit(size: IntSize, visible: Set<String>) {
        val ps = visible.mapNotNull { pos[it] }
        if (ps.isEmpty() || size.width == 0) { scale = 1f; pan = Offset.Zero; return }
        val minX = ps.minOf { it.x }; val maxX = ps.maxOf { it.x }; val minY = ps.minOf { it.y }; val maxY = ps.maxOf { it.y }
        // Room on screen, in pixels, whatever the zoom: margins stay the same size.
        // Sideways the margin is wider: a caption is centred under its dot and can be wider than the dot.
        val marginX = 64f * density
        val marginY = 36f * density
        val buttons = 60f * density
        val bottom = (if (selected != null) 190f else 40f) * density
        val roomX = (size.width - 2 * marginX - buttons).coerceAtLeast(1f)
        val roomY = (size.height - 2 * marginY - bottom).coerceAtLeast(1f)
        scale = min(roomX / (maxX - minX).coerceAtLeast(1f), roomY / (maxY - minY).coerceAtLeast(1f)).coerceIn(0.3f, 2.5f)
        // The centre of the room is left of the middle by half the buttons and above it by half the bottom.
        pan = -Offset((minX + maxX) / 2f, (minY + maxY) / 2f) * scale - Offset(buttons / 2f, bottom / 2f)
        follow = null; frame++
    }

    /**
     * Bloom's hierarchical arrangement: each connected group is laid out as bands by distance from its most
     * connected node, each band a compact block of dots in breadth-first order (so parents sit near their children),
     * and disconnected groups and loose dots sit apart below. Stops the force layout, because the bands are the
     * layout now.
     */
    fun levels(visible: Set<String>) {
        val keys = nodes.keys.filter { it in visible }.toSet()
        if (keys.isEmpty()) return
        val level = HashMap<String, Int>()
        val groups = ArrayList<List<String>>()
        for (start in keys.sortedByDescending { degree(it) }) {
            if (start in level) continue
            val group = ArrayList<String>()
            val queue = ArrayDeque<String>(); queue.add(start); level[start] = 0
            while (queue.isNotEmpty()) {
                val k = queue.removeFirst(); group += k
                neighbours(k).filter { it in keys }.sortedByDescending { degree(it) }.forEach { nb ->
                    if (nb !in level) { level[nb] = level.getValue(k) + 1; queue.add(nb) }
                }
            }
            groups += group
        }
        val cell = 39f * density       // a dot's cell in the overview; captions only appear once zoomed
        val loose = ArrayList<String>()
        var y = 0f
        for (g in groups.filter { it.size > 1 }.sortedByDescending { it.size }) {
            var bandY = y
            // One column width for the whole group, so a child sits below its parent's column and edges stay short.
            val perRow = ceil(sqrt(g.size * 1.15f)).toInt().coerceAtLeast(2)
            g.groupBy { level[it] ?: 0 }.toSortedMap().values.forEach { band ->
                band.chunked(perRow).forEachIndexed { r, line ->
                    val x0 = -(line.size - 1) * cell / 2f + if (r % 2 == 1) cell / 2f else 0f
                    line.forEachIndexed { i, k -> pos[k] = Offset(x0 + i * cell, bandY + r * cell) }
                }
                bandY += ceil(band.size.toFloat() / perRow).toInt() * cell + cell * 0.35f
            }
            y = bandY + cell * 0.6f
        }
        groups.filter { it.size == 1 }.forEach { loose += it }
        if (loose.isNotEmpty()) {
            val perRow = 8
            loose.chunked(perRow).forEachIndexed { r, line ->
                val x0 = -(line.size - 1) * cell / 2f
                line.forEachIndexed { i, k -> pos[k] = Offset(x0 + i * cell, y + r * cell) }
            }
        }
        alpha = 0f; follow = null; arranged = true; firstColumn = 0f
        frame++
    }

    /**
     * The first view of a result: for conversations, the newest chat from its top at a size where its captions read
     * (older chats are to the right, and Fit to screen shows them all); for anything else, everything ([fit]).
     */
    fun start(size: IntSize, visible: Set<String>) {
        val ps = visible.mapNotNull { pos[it] }
        if (firstColumn <= 0f || ps.isEmpty() || size.width == 0) return fit(size, visible)
        val margin = 24f * density
        val buttons = 60f * density
        scale = ((size.width - 2 * margin - buttons - 64f * density) / (firstColumn * 1.15f)).coerceIn(0.3f, 1.6f)
        // Top left of the layout at the top left of the canvas (screen = centre + pan + world × scale), with room for
        // half a caption on the left: captions are centred under their dots and keep their size when zoomed.
        val halfCaption = 64f * density
        pan = Offset(margin + halfCaption - size.width / 2f - ps.minOf { it.x } * scale, margin - size.height / 2f - ps.minOf { it.y } * scale)
        follow = null; frame++
    }

    /**
     * Lays out short-term memory the way it reads: the user at the top, each conversation a column under it (newest on
     * the left), its messages down the column in conversation order (FIRST_MESSAGE, then each NEXT_MESSAGE), and each
     * message's chunks in a row to its right. When the result has what the messages taught (Message -STATES-> Fact),
     * each message's facts sit to its right and their people, places and things in a column beyond, each placed once.
     * Anything else goes in rows below. Stops the force layout.
     *
     * @return False, changing nothing, if there is no conversation on the canvas.
     */
    fun conversations(visible: Set<String>): Boolean {
        val keys = nodes.keys.filter { it in visible }.toSet()
        // "chat-<time>": the newest conversation first.
        val convs = keys.filter { "Conversation" in nodes.getValue(it).labels }.sortedByDescending { nodes.getValue(it).caption }
        if (convs.isEmpty()) return false
        val out = HashMap<String, MutableList<XEdge>>()
        edges.values.forEach { e -> if (e.from in keys && e.to in keys) out.getOrPut(e.from) { mutableListOf() } += e }
        fun next(k: String, type: String) = out[k]?.firstOrNull { it.label == type }?.to
        fun chunks(m: String) = out[m].orEmpty().filter { it.label == "HAS_CHUNK" }.map { it.to }
        val into = HashMap<String, MutableList<XEdge>>()
        edges.values.forEach { e -> if (e.from in keys && e.to in keys) into.getOrPut(e.to) { mutableListOf() } += e }
        // What a message taught, and each fact's two ends (Entity -SUBJECT_OF-> Fact -OBJECT-> Entity).
        fun stated(m: String) = out[m].orEmpty().filter { it.label == "STATES" }.map { it.to }.distinct()
        fun ends(f: String) = into[f].orEmpty().filter { it.label == "SUBJECT_OF" }.map { it.from } +
            out[f].orEmpty().filter { it.label == "OBJECT" }.map { it.to }
        val cell = 39f * density
        val chunkStep = cell * 0.55f
        val chains = convs.map { c ->
            val chain = ArrayList<String>()
            var m = next(c, "FIRST_MESSAGE")
            while (m != null && m !in chain) { chain += m; m = next(m, "NEXT_MESSAGE") }
            c to chain
        }
        // Each column has room for a message's caption (about 18 letters, centred under its dot) and its row of chunks.
        // When the view is about what chats taught, the chats that taught something come first (newest first among them).
        val columns = chains.sortedByDescending { (_, chain) -> chain.any { stated(it).isNotEmpty() } }
        val maxChunks = columns.map { (_, chain) -> chain.maxOfOrNull { chunks(it).size } ?: 0 }
        val taught = columns.map { (_, chain) -> chain.any { stated(it).isNotEmpty() } }
        val widths = columns.mapIndexed { i, _ -> cell * 3.4f + chunkStep * maxChunks[i] + if (taught[i]) cell * 6.6f else 0f }
        val placed = HashSet<String>()
        var x = 0f
        columns.forEachIndexed { i, (c, chain) ->
            val cx = x + cell * 1.7f
            pos[c] = Offset(cx, cell * 1.9f); placed += c
            val factX = cx + cell * 3.4f + chunkStep * maxChunks[i]
            val entityX = factX + cell * 3.2f
            var entityY = Float.NEGATIVE_INFINITY
            // A row has room for the type above a dot and the caption below it, and for the facts the message stated.
            var y = cell * 3.8f
            chain.forEach { msg ->
                pos[msg] = Offset(cx, y); placed += msg
                chunks(msg).forEachIndexed { j, k -> pos[k] = Offset(cx + cell * 0.9f + j * chunkStep, y); placed += k }
                val facts = stated(msg).filter { it !in placed }
                facts.forEachIndexed { k, f ->
                    val fy = y + k * cell * 1.7f
                    pos[f] = Offset(factX, fy); placed += f
                    ends(f).filter { it !in placed }.forEach { e ->
                        val ey = max(fy, entityY + cell * 1.5f)
                        pos[e] = Offset(entityX, ey); placed += e; entityY = ey
                    }
                }
                y += max(cell * 1.8f, facts.size * cell * 1.7f + cell * 0.4f)
            }
            x += widths[i]
        }
        // The user above the newest chat, the one the view starts on.
        keys.filter { "User" in nodes.getValue(it).labels }.forEachIndexed { i, u -> pos[u] = Offset(cell * 1.7f + i * cell, 0f); placed += u }
        val bottom = (placed.mapNotNull { pos[it]?.y }.maxOrNull() ?: 0f) + cell * 1.5f
        (keys - placed).chunked(8).forEachIndexed { r, line ->
            line.forEachIndexed { i, k -> pos[k] = Offset(-(line.size - 1) * cell / 2f + i * cell, bottom + r * cell) }
        }
        alpha = 0f; follow = null; arranged = true; firstColumn = widths.first()
        frame++
        return true
    }
}

/** Holds what the queries returned so far, and puts it on the canvas. */
internal class ExplorerData(view: MemoryMap.View) {
    private val nodes = LinkedHashMap<String, MemoryMap.Node>()
    private val edges = LinkedHashMap<String, MemoryMap.Edge>()
    init { take(view) }

    private fun take(view: MemoryMap.View) {
        view.nodes.forEach { nodes.putIfAbsent(it.id, it) }
        view.edges.forEach { edges.putIfAbsent(it.id, it) }
    }

    private fun degree(id: String) = edges.values.count { it.from == id || it.to == id }

    fun node(id: String): XNode? {
        val n = nodes[id] ?: return null
        return XNode(id, XNode.Kind.ENTITY, 0L, n.label, n.caption, MemoryMap.colorOf(n.label), "", emptyList(), weight = degree(id),
            labels = n.labels.ifEmpty { listOf("Node") }, table = n.props)
    }

    private fun line(e: MemoryMap.Edge) = XEdge(e.from, e.to, e.type, directed = true,
        ended = nodes[e.from]?.ended == true || nodes[e.to]?.ended == true, id = e.id, table = e.props)

    /** Puts the whole result on the canvas, as a graph browser does. */
    fun all(ex: Explorer) {
        nodes.keys.forEach { id -> node(id)?.let { ex.add(it, null) } }
        edges.values.forEach { ex.connect(line(it)) }
        ex.version++; ex.reheat(1f)
    }

    /** Adds what an expand query found around [key]: its neighbours, and the relationships among what is on screen. */
    fun grow(ex: Explorer, key: String, more: MemoryMap.View) {
        take(more)
        val added = more.edges.filter { it.from == key || it.to == key }
        added.forEach { e -> node(if (e.from == key) e.to else e.from)?.let { ex.add(it, key) } }
        edges.values.forEach { e -> if (e.from in ex.nodes && e.to in ex.nodes) ex.connect(line(e)) }
        if (added.isEmpty()) ex.more[key] = "Nothing else is connected to it."
        ex.expanded += key; ex.follow = key; ex.version++; ex.reheat()
    }
}

/**
 * The explorer canvas plus its overlays: breadcrumb, zoom controls, the selected node's properties and actions.
 * [start] is the entity to begin from (null = the most connected person).
 */
@Composable
internal fun GraphExplorer(
    view: MemoryMap.View, hidden: Set<String>,
    /** Runs the expand query for a node (by element id) and returns what it is connected to. */
    neighbours: suspend (String) -> MemoryMap.View,
    /** Opens the note a Message node belongs to, by the message's `id` property. */
    onOpenMessage: (String) -> Unit, onSummary: (Explorer) -> Unit,
) {
    val t = LocalTokens.current
    val density = LocalDensity.current.density
    val ex = remember(view) { Explorer(density) }
    val data = remember(view) { ExplorerData(view) }
    var picked by remember(view) { mutableStateOf<XEdge?>(null) }
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    var loading by remember { mutableStateOf(true) }
    val measurer = rememberTextMeasurer()
    val icExpand = rememberVectorPainter(Icons.Outlined.Hub)
    val icCollapse = rememberVectorPainter(Icons.Outlined.UnfoldLess)
    val icOpen = rememberVectorPainter(Icons.Outlined.OpenInNew)
    val icHide = rememberVectorPainter(Icons.Outlined.VisibilityOff)

    // Seed whenever the start point changes.
    // The result is the graph: everything the query returned goes on the canvas.
    LaunchedEffect(view) {
        loading = true
        val started = System.currentTimeMillis()
        data.all(ex)
        // Conversations are laid out as they read (a column per chat, messages in order); anything else settles by force.
        ex.conversations(visibleKeys(ex))
        android.util.Log.i("NodelGraph", "laid out ${ex.nodes.size} nodes in ${System.currentTimeMillis() - started} ms")
        ex.scale = 1f; ex.pan = Offset.Zero; ex.autoFit = true; ex.selected = null
        loading = false
        onSummary(ex)
    }
    LaunchedEffect(hidden) {
        ex.hidden = hidden
        if (ex.selected?.let { ex.nodes[it]?.label in hidden } == true) ex.selected = null
        ex.version++
        if (ex.arranged) ex.frame++ else ex.reheat(0.4f)
    }
    // Physics: runs while the layout is warm, then sleeps until the next kick.
    LaunchedEffect(ex.kick) {
        while (ex.alpha > 0.01f || ex.follow != null) {
            withFrameNanos { }
            if (ex.alpha > 0.01f) ex.step(visibleKeys(ex))
            ex.followStep(size)
            if (ex.autoFit && ex.alpha < 0.12f) ex.fit(size, visibleKeys(ex))   // show it settling, and again once it is still
        }
        if (ex.alpha <= 0.01f) {
            if (!ex.arranged) ex.separate(visibleKeys(ex))   // no two dots left touching (an arrangement keeps its rows)
            // Separation nudges the outermost dots, so frame the settled layout once more.
            if (ex.autoFit) { ex.start(size, visibleKeys(ex)); ex.autoFit = false }
        }
    }
    LaunchedEffect(ex.version) { onSummary(ex) }

    fun expandOrCollapse(key: String) {
        if (key in ex.expanded) { ex.collapse(key); return }
        scope.launch {
            runCatching { neighbours(key) }.onSuccess { data.grow(ex, key, it); onSummary(ex) }
                .onFailure { e -> android.util.Log.w("NodelMemory", "expand failed", e); ex.more[key] = "Couldn't expand: ${e.message?.take(120)}"; ex.version++ }
        }
    }
    /** A Message node opens its note. */
    fun messageId(n: XNode): String? = if ("Message" in n.labels) n.table.firstOrNull { it.first == "id" }?.second else null
    fun open(key: String) { ex.nodes[key]?.let(::messageId)?.let(onOpenMessage) }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        @Suppress("UNUSED_VARIABLE") val redraw = ex.frame + ex.version
        Canvas(
            Modifier.fillMaxSize().pointerInput(view) {
                var lastTap = ""; var lastTapAt = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val c = Offset(size.width / 2f, size.height / 2f)
                    fun world(p: Offset) = (p - c - ex.pan) / ex.scale
                    fun screen(w: Offset) = c + ex.pan + w * ex.scale
                    val visible = visibleKeys(ex)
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
                            else { ex.selected = hit; picked = null; ex.follow = hit; ex.kick++; lastTap = hit; lastTapAt = now }   // glide it clear of the panel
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
                                ex.clampPan(IntSize(size.width, size.height), visible)
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (!moved) {
                            // A tap on a typed relationship opens it; anywhere else clears the selection.
                            val tap = down.position
                            val rel = ex.edges.values.filter { it.from in visible && it.to in visible }
                                .minByOrNull { segDist(tap, screen(ex.pos.getValue(it.from)), screen(ex.pos.getValue(it.to))) }
                                ?.takeIf { segDist(tap, screen(ex.pos.getValue(it.from)), screen(ex.pos.getValue(it.to))) < 22f * density }
                            picked = rel; ex.selected = null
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

            val visible = visibleKeys(ex)
            val sel = ex.selected?.takeIf { it in visible }
            val focus = sel?.let { ex.neighbours(it) + it }.orEmpty()
            // Sixty labels round a hub are a wall of repeated type names; name the lines only when the node has
            // few enough neighbours to read them.
            val nameEdges = sel != null && focus.size <= 12
            val edgeGrey = Color(0xFFAFB5BF)
            // Obsidian's graph is dot-first: hairlines at overview zoom, and no arrowheads until there is room
            // to read a relationship. Both are noise when a whole memory is on screen.
            val lineAlpha = 0.16f + 0.55f * (ex.scale.coerceIn(0f, 1.2f) / 1.2f)
            val arrows = ex.scale >= 0.9f
            ex.edges.values.forEach { e ->
                if (e.from !in visible || e.to !in visible) return@forEach
                val na = ex.nodes.getValue(e.from); val nb = ex.nodes.getValue(e.to)
                val pa = screen(ex.pos.getValue(e.from)); val pb = screen(ex.pos.getValue(e.to))
                val d = pb - pa; val len = d.getDistance(); if (len < 1f) return@forEach
                val u = d / len
                val start = pa + u * ex.radius(na) * ex.scale; val end = pb - u * ex.radius(nb) * ex.scale
                val hot = sel != null && (e.from == sel || e.to == sel)
                val faded = sel != null && !hot
                val isPicked = picked?.key == e.key
                val col = when {
                    isPicked -> Color(0xFF3D6BFF)
                    hot -> Color(0xFF4B5361)
                    faded -> edgeGrey.copy(alpha = 0.2f)
                    e.ended -> edgeGrey.copy(alpha = 0.6f)
                    else -> edgeGrey.copy(alpha = lineAlpha)
                }
                drawLine(col, start, end, strokeWidth = (if (hot || isPicked) 2f else 1f) * density,
                    pathEffect = if (e.ended) PathEffect.dashPathEffect(floatArrayOf(6f * density, 5f * density)) else null)
                if (e.directed && (arrows || hot || isPicked)) {
                    val nrm = Offset(-u.y, u.x); val al = 4.5f * density; val aw = 1.8f * density
                    drawPath(Path().apply {
                        moveTo(end.x, end.y); lineTo(end.x - u.x * al + nrm.x * aw, end.y - u.y * al + nrm.y * aw)
                        lineTo(end.x - u.x * al - nrm.x * aw, end.y - u.y * al - nrm.y * aw); close()
                    }, col)
                }
                // A label on every line at fit view is a wall of repeated type names; label the one in focus, or
                // every relationship only once there is room to read them.
                if (isPicked || (hot && nameEdges) || (sel == null && ex.scale >= 1f && (end - start).getDistance() > 80f * density)) {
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
                    // Neo4j's ring: a soft grey halo with the actions on it.
                    drawCircle(Color(0xFFDFE3E8), r + 18f * density, p, style = Stroke(14f * density))
                }
                if (n.kind == XNode.Kind.NOTE) {
                    drawRoundRect(n.color.copy(alpha = a), p - Offset(r, r), Size(r * 2, r * 2), CornerRadius(r * 0.35f))
                } else {
                    drawCircle(n.color.copy(alpha = a), r, p)
                    drawCircle(Color(n.color.red * 0.75f, n.color.green * 0.75f, n.color.blue * 0.75f, a), r, p, style = Stroke(1f * density))
                }
                if (n.key in ex.expanded) drawCircle(Color.White.copy(alpha = 0.9f * a), 3f * density, p + Offset(0f, r - 6f * density))
                if (n.key in ex.pinned) drawCircle(Color(0xFF16181D).copy(alpha = a), 3.5f * density, p + Offset(r * 0.7f, -r * 0.7f))
            }
            // Captions last, on top of every circle: drawn per node, a later circle would bury the pills before it.
            // Bloom-style: the node's label (Entity, Fact, Message) sits above the dot as small grey text, its
            // property caption in a pill below, so a name is never squeezed inside the dot. Like a map, a node's
            // labels are drawn only where they don't cover labels already drawn: the selected node and its neighbours
            // first, then the most connected. Zooming in makes room, and more labels appear.
            val placed = ArrayList<androidx.compose.ui.geometry.Rect>()
            val order = ex.nodes.values.filter { it.key in visible && (sel == null || it.key in focus) }
                .sortedWith(compareByDescending<XNode> { it.key == sel }.thenByDescending { ex.degree(it.key) })
            order.forEach { n ->
                val p = screen(ex.pos.getValue(n.key)); val rScreen = ex.radius(n) * ex.scale
                val type = measurer.measure(n.label, TextStyle(color = Color(0xFF8A919C),
                    fontSize = 7.5f.sp, fontFamily = Inter, fontWeight = FontWeight.Medium), maxLines = 1,
                    constraints = Constraints(maxWidth = (120f * density).toInt()))
                val words = n.caption.split(' ').filter { it.isNotBlank() }
                val text = if (words.size > 5) words.take(5).joinToString(" ") + "…" else n.caption
                val cap = measurer.measure(text,
                    TextStyle(color = Color(0xFF3C4149), fontSize = (if (n.key == sel) 11f else 9.5f).sp,
                        fontFamily = Inter, fontWeight = FontWeight.Medium),
                    overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (84f * density).toInt()))
                val gap = (if (n.key == sel) 46f else 3f) * density   // clear of the selected node's action ring
                val typeTl = Offset(p.x - type.size.width / 2f, p.y - rScreen - 4f * density - type.size.height)
                val tl = Offset(p.x - cap.size.width / 2f, p.y + rScreen + gap)
                val typeBox = androidx.compose.ui.geometry.Rect(typeTl, Size(type.size.width.toFloat(), type.size.height.toFloat()))
                val capBox = androidx.compose.ui.geometry.Rect(tl - Offset(4f * density, 1f * density),
                    Size(cap.size.width + 8f * density, cap.size.height + 2f * density))
                if (n.key != sel && placed.any { it.overlaps(typeBox) || it.overlaps(capBox) }) return@forEach
                placed += typeBox; placed += capBox
                drawText(type, topLeft = typeTl)
                drawRoundRect(Color.White.copy(alpha = 0.88f), topLeft = capBox.topLeft, size = capBox.size, cornerRadius = CornerRadius(5f * density))
                drawText(cap, topLeft = tl)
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
                Row(Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button) {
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
            CanvasButton(Icons.Outlined.CenterFocusStrong, "Fit to screen") { ex.fit(size, visibleKeys(ex)) }
            CanvasButton(Icons.Outlined.AccountTree, "Arrange in levels") {
                ex.levels(visibleKeys(ex))
                ex.separate(visibleKeys(ex), iterations = 40)
                ex.fit(size, visibleKeys(ex))
            }
        }

        // Details of the selected node (with the same actions as the ring), or of the tapped relationship.
        val sel = ex.selected?.let { ex.nodes[it] }
        val line = picked
        if (sel != null) NodePanel(sel, sel.key in ex.expanded, ex.more[sel.key], canOpen = messageId(sel) != null, Modifier.align(Alignment.BottomCenter).padding(10.dp),
            onExpand = { expandOrCollapse(sel.key) }, onOpen = { open(sel.key) }, onHide = { ex.remove(sel.key) }, onClose = { ex.selected = null })
        else if (line != null) RelationshipPanel(line, ex.nodes[line.from]?.caption.orEmpty(), ex.nodes[line.to]?.caption.orEmpty(),
            Modifier.align(Alignment.BottomCenter).padding(10.dp), onClose = { picked = null })
        else if (!loading) Text("Tap for details · double-tap a node to expand it", style = MaterialTheme.typography.labelMedium, color = t.muted, maxLines = 1,
            textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(16.dp)).background(t.card)
                .padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

private fun visibleKeys(ex: Explorer): Set<String> =
    if (ex.hidden.isEmpty()) ex.nodes.keys.toSet() else ex.nodes.values.filter { it.label !in ex.hidden }.map { it.key }.toSet()

/** Offsets (from the node centre, in px) of the three ring buttons: expand (top), open (lower right), hide (lower left). */
private fun ringButtons(ex: Explorer, key: String, density: Float): List<Offset> {
    val r = ex.radius(ex.nodes.getValue(key)) * ex.scale + 24f * density
    return listOf(-90.0, 30.0, 150.0).map { a -> Offset((cos(Math.toRadians(a)) * r).toFloat(), (sin(Math.toRadians(a)) * r).toFloat()) }
}

@Composable
private fun CanvasButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(38.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(t.card).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(18.dp))
    }
}

/** Key and value rows, as a graph browser's details pane shows properties. */
@Composable
private fun PropertyTable(rows: List<Pair<String, String>>) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().heightIn(max = 168.dp).verticalScroll(rememberScrollState())) {
        rows.forEachIndexed { i, (key, value) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                Text(key, style = MaterialTheme.typography.labelMedium, color = t.muted, fontFamily = FontFamily.Monospace, modifier = Modifier.width(104.dp))
                Text(value, style = MaterialTheme.typography.bodySmall, color = t.text, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Node details: its labels, its caption, then `<id>` and every stored property. */
@Composable
private fun NodePanel(n: XNode, expanded: Boolean, more: String?, canOpen: Boolean, modifier: Modifier,
                      onExpand: () -> Unit, onOpen: () -> Unit, onHide: () -> Unit, onClose: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = Color(0x22000000), spotColor = Color(0x3316181D))
        .clip(RoundedCornerShape(28.dp)).background(t.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            n.labels.forEach { label ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White,
                    modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(MemoryMap.colorOf(label)).padding(horizontal = 10.dp, vertical = 4.dp))
            }
            Text("Node details", style = MaterialTheme.typography.titleSmall, color = t.muted, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 2.dp))
            Box(Modifier.size(32.dp).clip(CircleShape).background(t.fill).clickable(role = Role.Button, onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, "Close", tint = t.text, modifier = Modifier.size(16.dp))
            }
        }
        PropertyTable(listOf("<id>" to n.key) + n.table)
        more?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelAction(if (expanded) Icons.Outlined.UnfoldLess else Icons.Outlined.Hub, if (expanded) "Collapse" else "Expand", Modifier.weight(1.2f), primary = true, onClick = onExpand)
            if (canOpen) PanelAction(Icons.Outlined.OpenInNew, "Open note", Modifier.weight(1.2f), onClick = onOpen)
            PanelAction(Icons.Outlined.VisibilityOff, "Hide", Modifier.weight(1f), onClick = onHide)
        }
    }
}

/** Relationship details: its type, the two nodes it joins, then `<id>` and every stored property. */
@Composable
private fun RelationshipPanel(e: XEdge, from: String, to: String, modifier: Modifier, onClose: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = Color(0x22000000), spotColor = Color(0x3316181D))
        .clip(RoundedCornerShape(28.dp)).background(t.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(e.label, style = MaterialTheme.typography.labelMedium, color = t.text, fontFamily = FontFamily.Monospace,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.fill2).padding(horizontal = 8.dp, vertical = 4.dp))
            Text("Relationship details", style = MaterialTheme.typography.titleSmall, color = t.muted, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 8.dp))
            Box(Modifier.size(32.dp).clip(CircleShape).background(t.fill).clickable(role = Role.Button, onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, "Close", tint = t.text, modifier = Modifier.size(16.dp))
            }
        }
        Text("($from)-[:${e.label}]->($to)", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
        PropertyTable(listOf("<id>" to e.id) + e.table)
    }
}

@Composable
private fun PanelAction(icon: ImageVector, label: String, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(modifier.clip(RoundedCornerShape(50)).background(if (primary) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (primary) t.inkLabel else t.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (primary) t.inkLabel else t.text)
    }
}
