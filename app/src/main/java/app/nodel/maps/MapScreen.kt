package app.nodel.maps

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodel.AppGraph
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.PageHeader
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min

/**
 * The map of the user's places, drawn on the phone from their map's street graph ([Maps.view]): no map tiles, nothing
 * fetched. Streets around home in three weights, the places Nodel knows as pins; drag to move, pinch to zoom, tap a pin
 * for what it is and how far it is from home. Without a map yet, it says how to get one.
 */
@Composable
fun MapScreen(graph: AppGraph, onBack: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    // The last "near" answer in Ask ("Restaurants near you"), for half an hour: the map centres on it and pins what it found.
    val focus = remember { graph.maps.focus?.takeIf { System.currentTimeMillis() - it.at < 30 * 60_000 } }
    val view by produceState<Result<MapView?>?>(null) {
        val t0 = System.nanoTime()
        val wanted = runCatching { graph.placeFinder.wanted() }
        android.util.Log.i(Maps.TAG, "view: places from memory (${(System.nanoTime() - t0) / 1_000_000} ms)")
        val found = focus?.let { f ->
            fun at(la: Double, lo: Double) = "%.6f,%.6f".format(Locale.ROOT, la, lo)
            listOfNotNull(if (f.anchor == "you") app.nodel.places.PlaceFinderRules.Wanted("You", at(f.lat, f.lon), "you", "Where you are") else null) +
                f.places.map { p -> app.nodel.places.PlaceFinderRules.Wanted(p.name, at(p.lat, p.lon), "near",
                    "${p.kind.replace('_', ' ').replaceFirstChar { it.uppercase() }}, " +
                        (p.walk?.let { "${WalkRules.distance(it)} walk from ${f.anchor} (${WalkRules.minutes(it)})" } ?: "${WalkRules.distance(p.straight)} from ${f.anchor}")) }
        }.orEmpty()
        value = wanted.mapCatching { graph.maps.view(found + it, centre = focus?.let { f -> f.lat to f.lon }) }
    }
    Column(Modifier.fillMaxSize().background(t.canvas).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            PageHeader("Map", focus?.let { "${it.title}, from your map on this phone" } ?: "Your places on OpenStreetMap's streets, drawn on this phone", onBack = onBack)
        }
        when (val v = view) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> v.fold(
                onSuccess = { m ->
                    if (m == null) Text("No map yet. Turn on “Download maps for my places” in You → Places, on Wi-Fi.",
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                    else MapCanvas(m, walk = graph.maps::walk,
                        // Opened from a "near" answer: zoomed so the places it found fill the screen.
                        fit = focus?.places?.maxOfOrNull { it.straight }?.let { (it + 120.0).coerceAtLeast(250.0).toFloat() },
                        onDirections = { p ->
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                            "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f&travelmode=walking".format(Locale.ROOT, p.lat, p.lon))))
                    })
                },
                onFailure = { Text("Couldn't open the map: ${it.message}", modifier = Modifier.padding(16.dp), color = t.danger) },
            )
        }
    }
}

@Composable
private fun MapCanvas(m: MapView, walk: suspend (Double, Double, Double, Double) -> Maps.Route?, fit: Float? = null, onDirections: (MapView.Pin) -> Unit) {
    val t = LocalTokens.current
    val measurer = rememberTextMeasurer()
    // The streets as three paths in metres, built once; drawing scales them.
    val paths = remember(m) {
        List(3) { Path() }.also { ps -> m.streets.forEach { l -> val p = ps[l.kind]; p.moveTo(l.yx[1], l.yx[0]); for (i in 2 until l.yx.size step 2) p.lineTo(l.yx[i + 1], l.yx[i]) } }
    }
    var scale by remember { mutableFloatStateOf(0f) } // pixels per metre
    var offset by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var picked by remember { mutableStateOf<MapView.Pin?>(null) }
    val home = m.pins.firstOrNull { it.kind == "home" }
    val scope = rememberCoroutineScope()
    // The walk from home to a pin, once asked for; null while there's none or it's being worked out.
    var route by remember { mutableStateOf<Pair<MapView.Pin, Maps.Route?>?>(null) }
    var walking by remember { mutableStateOf<MapView.Pin?>(null) }
    val routePath = remember(route) {
        route?.second?.let { r ->
            val k = cos(Math.toRadians(m.lat0))
            Path().apply {
                for (i in 0 until r.points.size step 2) {
                    val x = ((r.points[i + 1] - m.lon0) * k * 111_320).toFloat(); val y = (-(r.points[i] - m.lat0) * 110_574).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
        }
    }
    fun colour(kind: String): Color = when (kind) { "home" -> t.link; "saved" -> t.violet; "person" -> t.amber; "near" -> t.danger; "you" -> t.text; else -> t.ok }

    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().clipToBounds()
            // About 1.2 km each way, or the places a "near" answer found.
            .onSizeChanged { area = it; if (scale == 0f) scale = min(it.width, it.height) / (fit?.let { f -> 2 * f } ?: 2_400f) }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val c = Offset(area.width / 2f, area.height / 2f)
                    // Zoom about the fingers: the point under them stays put.
                    val newScale = (scale * zoom).coerceIn(0.02f, 8f)
                    val k = newScale / scale
                    offset = (offset - (centroid - c)) * k + (centroid - c) + pan
                    scale = newScale
                }
            }
            .pointerInput(m) {
                detectTapGestures { tap ->
                    val c = Offset(area.width / 2f, area.height / 2f) + offset
                    picked = m.pins.minByOrNull { p -> hypot(c.x + p.x * scale - tap.x, c.y + p.y * scale - tap.y) }
                        ?.takeIf { p -> hypot(c.x + p.x * scale - tap.x, c.y + p.y * scale - tap.y) < 32.dp.toPx() }
                }
            }) {
            if (scale == 0f) return@Canvas
            val c = center + offset
            withTransform({ translate(c.x, c.y); scale(scale, scale, pivot = Offset.Zero) }) {
                // Zoomed far out, paths and then small streets are left out, so the main roads read.
                if (scale > 0.25f) drawPath(paths[MapView.PATH], t.faint, style = Stroke(1.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (scale > 0.06f) drawPath(paths[MapView.MINOR], t.line, style = Stroke(2.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(paths[MapView.MAJOR], t.muted.copy(alpha = 0.55f), style = Stroke(3.5f * density / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                routePath?.let { drawPath(it, t.link, style = Stroke(5.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
            // Home last, so it's on top; labels home first, and one that would overlap a label already drawn is left out.
            val order = m.pins.sortedBy { if (it.kind == "home") 1 else 0 }
            for (p in order) {
                val at = Offset(c.x + p.x * scale, c.y + p.y * scale)
                if (at.x < -50 || at.y < -50 || at.x > area.width + 50 || at.y > area.height + 50) continue
                drawCircle(Color.White, 9.dp.toPx(), at)
                drawCircle(colour(p.kind), 7.dp.toPx(), at)
            }
            val taken = mutableListOf<androidx.compose.ui.geometry.Rect>()
            for (p in order.reversed()) {
                if (scale <= 0.15f && p != picked && p.kind != "home") continue
                val at = Offset(c.x + p.x * scale, c.y + p.y * scale)
                val text = measurer.measure(p.label, TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.text))
                val box = androidx.compose.ui.geometry.Rect(at + Offset(11.dp.toPx(), -8.dp.toPx()),
                    androidx.compose.ui.geometry.Size(text.size.width.toFloat(), text.size.height.toFloat()))
                if (taken.any { it.overlaps(box) }) continue
                taken += box
                drawText(text, topLeft = box.topLeft)
            }
        }
        Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = t.muted,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(t.canvas.copy(alpha = 0.8f)).padding(horizontal = 4.dp))
        picked?.let { p ->
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp).background(t.card, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(p.label, style = MaterialTheme.typography.titleMedium)
                Text(p.why, style = MaterialTheme.typography.bodyMedium, color = t.muted)
                val away = home?.takeIf { it != p }?.let { h -> StreetGraph.metres(h.lat, h.lon, p.lat, p.lon) }
                Text(listOfNotNull("Placed at ${p.how} on your map", away?.let { "${distance(it)} from home in a straight line" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
                val walked = route?.takeIf { it.first == p }
                when {
                    walking == p -> Text("Working out the walk on your map…", style = MaterialTheme.typography.bodyMedium)
                    walked != null -> Text(walked.second?.let { r -> "${WalkRules.distance(r.metres)} on foot from home, about ${WalkRules.minutes(r.metres)}" }
                        ?: "No way on foot from home on your map.", style = MaterialTheme.typography.bodyMedium, color = t.link)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (home != null && p != home && walked == null && walking != p) TextButton(onClick = {
                        walking = p
                        scope.launch { val r = runCatching { walk(home.lat, home.lon, p.lat, p.lon) }.getOrNull(); route = p to r; walking = null }
                    }) { Text("Walk from home") }
                    TextButton(onClick = { onDirections(p) }) { Text("Directions") }
                    TextButton(onClick = { picked = null }) { Text("Close") }
                }
            }
        }
    }
}

private fun distance(m: Double) = if (m < 1000) "${(m / 10).toInt() * 10} m" else "%.1f km".format(Locale.UK, m / 1000)
