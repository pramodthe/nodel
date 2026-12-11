package app.nodel.maps

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodel.AppGraph
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.PageHeader
import app.nodel.core.ui.pageWash
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min

/**
 * Nodel's map, laid out the way a maps app is: the streets drawn on the phone from the user's own map (no tiles,
 * nothing fetched), the places Nodel knows as pins, chips to find restaurants, cafés, pharmacies… around the user (or
 * the middle of the map), the places found numbered on the map and in a row of cards along the bottom (Walk draws the
 * way there; Directions opens the phone's maps app), and a button to come back to where the user is. Opened from a
 * "near" answer in Ask, it shows that answer. Without a map yet, it says how to get one.
 */
@Composable
fun MapScreen(graph: AppGraph, onBack: () -> Unit) {
    val t = LocalTokens.current
    // The last "near" answer in Ask ("Cafés near you"), for half an hour: the map opens on it.
    val focus = remember { graph.maps.focus?.takeIf { System.currentTimeMillis() - it.at < 30 * 60_000 } }
    val view by produceState<Result<MapView?>?>(null) {
        val wanted = runCatching { graph.placeFinder.wanted() }
        value = wanted.mapCatching { graph.maps.view(it, centre = focus?.let { f -> f.lat to f.lon }) }
    }
    val me by produceState<Pair<Double, Double>?>(null) { value = runCatching { graph.maps.here() }.getOrNull() }
    var title by remember { mutableStateOf(focus?.title) }
    Column(Modifier.fillMaxSize().pageWash(t).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            PageHeader("Map", title?.let { "$it, from your map on this phone" } ?: "Your places on OpenStreetMap's streets, drawn on this phone", onBack = onBack)
        }
        when (val v = view) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> v.fold(
                onSuccess = { m ->
                    if (m == null) Text("No map yet. Turn on “Download maps for my places” in You → Places, on Wi-Fi.",
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                    else MapBody(graph, m, focus, me, onTitle = { title = it })
                },
                onFailure = { Text("Couldn't open the map: ${it.message}", modifier = Modifier.padding(16.dp), color = t.danger) },
            )
        }
    }
}

@Composable
private fun MapBody(graph: AppGraph, m: MapView, focus: Maps.Focus?, me: Pair<Double, Double>?, onTitle: (String?) -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val k = cos(Math.toRadians(m.lat0))
    fun x(lon: Double) = ((lon - m.lon0) * k * 111_320).toFloat()
    fun y(lat: Double) = (-(lat - m.lat0) * 110_574).toFloat()
    val paths = remember(m) {
        List(3) { Path() }.also { ps -> m.streets.forEach { l -> val p = ps[l.kind]; p.moveTo(l.yx[1], l.yx[0]); for (i in 2 until l.yx.size step 2) p.lineTo(l.yx[i + 1], l.yx[i]) } }
    }
    var results by remember { mutableStateOf(focus) }
    var chip by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Int?>(null) }        // a place found
    var pin by remember { mutableStateOf<MapView.Pin?>(null) }   // one of the user's own places
    var route by remember { mutableStateOf<Pair<String, Maps.Route?>?>(null) }
    var walking by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val cards = rememberLazyListState()
    val home = m.pins.firstOrNull { it.kind == "home" }
    fun colour(kind: String): Color = when (kind) { "home" -> t.link; "saved" -> t.violet; "person" -> t.amber; else -> t.ok }
    fun centreOn(lat: Double, lon: Double) { if (scale > 0f) offset = Offset(-x(lon) * scale, -y(lat) * scale) }
    // Opened on a "near" answer: zoomed so its places fill the screen.
    fun fit(f: Maps.Focus?) = f?.places?.maxOfOrNull { it.straight }?.let { (it + 120.0).coerceAtLeast(250.0).toFloat() }
    val routePath = remember(route) {
        route?.second?.let { r -> Path().apply { for (i in 0 until r.points.size step 2) { val px = x(r.points[i + 1]); val py = y(r.points[i]); if (i == 0) moveTo(px, py) else lineTo(px, py) } } }
    }
    LaunchedEffect(picked) { picked?.let { i -> runCatching { cards.animateScrollToItem(i) } } }

    // Places of a kind around the user, or the middle of the map ("search this area").
    fun search(label: String, kinds: List<String>, plural: String) {
        chip = label; busy = true; picked = null; pin = null; route = null
        val (lat, lon, near) = me?.let { Triple(it.first, it.second, "you") }
            ?: Triple(m.lat0 - (-offset.y / scale) / 110_574.0, m.lon0 + (-offset.x / scale) / (k * 111_320.0), "here")
        scope.launch {
            val found = runCatching { graph.maps.nearby(lat, lon, kinds, radiusM = 1_500.0, limit = 8) }.getOrDefault(emptyList())
            val f = Maps.Focus("${plural.replaceFirstChar { it.uppercase() }} near $near", lat, lon, near, found)
            results = f; graph.maps.focus = f; onTitle(f.title); busy = false
            fit(f)?.let { r -> if (area.width > 0) scale = min(area.width, area.height) / (2 * r) }
            centreOn(lat, lon)
        }
    }
    fun walkTo(name: String, lat: Double, lon: Double, fromLat: Double, fromLon: Double) {
        walking = name
        scope.launch { route = name to runCatching { graph.maps.walk(fromLat, fromLon, lat, lon) }.getOrNull(); walking = null }
    }
    fun directions(lat: Double, lon: Double) = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f&travelmode=walking".format(Locale.ROOT, lat, lon))))
    }

    Box(Modifier.fillMaxSize().background(t.canvas)) {
        Canvas(Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { area = it; if (scale == 0f) scale = min(it.width, it.height) / (fit(results)?.let { r -> 2 * r } ?: 2_400f) }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val c = Offset(area.width / 2f, area.height / 2f)
                    val n = (scale * zoom).coerceIn(0.02f, 8f); val r = n / scale
                    offset = (offset - (centroid - c)) * r + (centroid - c) + pan; scale = n
                }
            }
            .pointerInput(m, results) {
                detectTapGestures { tap ->
                    val c = Offset(area.width / 2f, area.height / 2f) + offset
                    fun d(lat: Double, lon: Double) = hypot(c.x + x(lon) * scale - tap.x, c.y + y(lat) * scale - tap.y)
                    val near = results?.places?.withIndex()?.minByOrNull { d(it.value.lat, it.value.lon) }?.takeIf { d(it.value.lat, it.value.lon) < 30.dp.toPx() }
                    val mine = m.pins.minByOrNull { d(it.lat, it.lon) }?.takeIf { d(it.lat, it.lon) < 30.dp.toPx() }
                    if (near != null) { picked = near.index; pin = null } else { pin = mine; if (mine != null) picked = null }
                }
            }) {
            if (scale == 0f) return@Canvas
            val c = center + offset
            withTransform({ translate(c.x, c.y); scale(scale, scale, pivot = Offset.Zero) }) {
                // Zoomed far out, paths and then small streets are left out, so the main roads read.
                if (scale > 0.25f) drawPath(paths[MapView.PATH], t.faint, style = Stroke(1.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (scale > 0.06f) drawPath(paths[MapView.MINOR], t.line, style = Stroke(2.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(paths[MapView.MAJOR], t.muted.copy(alpha = 0.55f), style = Stroke(3.5f * density / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
                routePath?.let { drawPath(it, t.link, style = Stroke(6.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
            fun at(lat: Double, lon: Double) = Offset(c.x + x(lon) * scale, c.y + y(lat) * scale)
            val taken = mutableListOf<androidx.compose.ui.geometry.Rect>()
            fun label(text: String, p: Offset, bold: Boolean = false) {
                val tl = measurer.measure(text, TextStyle(fontSize = 12.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, color = t.text))
                val box = androidx.compose.ui.geometry.Rect(p + Offset(13.dp.toPx(), -8.dp.toPx()), androidx.compose.ui.geometry.Size(tl.size.width.toFloat(), tl.size.height.toFloat()))
                if (taken.any { it.overlaps(box) }) return
                taken += box
                drawRoundRect(t.card.copy(alpha = 0.85f), box.topLeft - Offset(3f, 1f), androidx.compose.ui.geometry.Size(box.width + 6f, box.height + 2f), androidx.compose.ui.geometry.CornerRadius(6f))
                drawText(tl, topLeft = box.topLeft)
            }
            // The user's own places, home on top.
            val order = m.pins.sortedBy { if (it.kind == "home") 1 else 0 }
            order.forEach { p -> val o = at(p.lat, p.lon); drawCircle(Color.White, 9.dp.toPx(), o); drawCircle(colour(p.kind), 7.dp.toPx(), o) }
            // Where the user is, as a maps app shows it: a blue dot with a halo.
            me?.let { (la, lo) -> val o = at(la, lo); drawCircle(t.link.copy(alpha = 0.2f), 20.dp.toPx(), o); drawCircle(Color.White, 9.dp.toPx(), o); drawCircle(t.link, 7.dp.toPx(), o) }
            // The places found, numbered as their cards are; the picked one red and bigger.
            results?.let { f ->
                if (f.anchor != "you") { val o = at(f.lat, f.lon); drawCircle(t.text, 5.dp.toPx(), o) }
                f.places.withIndex().sortedBy { it.index == picked }.forEach { (i, p) ->
                    val o = at(p.lat, p.lon); val r = (if (i == picked) 14 else 11).dp.toPx()
                    drawCircle(Color.White, r + 2.dp.toPx(), o); drawCircle(if (i == picked) t.danger else PlaceKinds.look(p.kind).colour, r, o)
                    val n = measurer.measure("${i + 1}", TextStyle(fontSize = if (i == picked) 12.sp else 11.sp, fontWeight = FontWeight.Bold, color = Color.White))
                    drawText(n, topLeft = o - Offset(n.size.width / 2f, n.size.height / 2f))
                }
                picked?.let { i -> f.places.getOrNull(i)?.let { p -> label(p.name, at(p.lat, p.lon), bold = true) } }
            }
            if (scale > 0.15f || results == null) order.reversed().forEach { p -> label(p.label, at(p.lat, p.lon)) }
        }

        // Chips along the top, as a maps app has them.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlaceKinds.CHIPS.forEach { (label, kinds, plural) ->
                val on = chip == label || (chip == null && results?.title?.startsWith(plural.replaceFirstChar { it.uppercase() }) == true)
                val look = PlaceKinds.look(kinds.first())
                Row(Modifier.shadow(3.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(if (on) t.text else t.card)
                    .clickable(role = Role.Button) { search(label, kinds, plural) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(look.icon, null, tint = if (on) t.canvas else look.colour, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) t.canvas else t.text)
                }
            }
        }
        Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = t.muted,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 58.dp, end = 8.dp).background(t.canvas.copy(alpha = 0.8f)).padding(horizontal = 4.dp))
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 3.dp)

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            // Back to where the user is.
            me?.let { (la, lo) ->
                Box(Modifier.align(Alignment.End).padding(end = 14.dp, bottom = 10.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(t.card)
                    .clickable(role = Role.Button, onClickLabel = "Where I am") { if (area.width > 0) scale = min(area.width, area.height) / 1_000f; centreOn(la, lo) }
                    .size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MyLocation, "Where I am", tint = t.link) }
            }
            val f = results
            if (f != null && f.places.isNotEmpty() && pin == null) {
                LazyRow(state = cards, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 12.dp)) {
                    itemsIndexed(f.places) { i, p ->
                        val look = PlaceKinds.look(p.kind)
                        val walked = route?.takeIf { it.first == p.name }
                        Column(Modifier.width(272.dp).shadow(10.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(t.card)
                            .clickable(role = Role.Button) { picked = i; centreOn(p.lat, p.lon) }.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(38.dp).clip(CircleShape).background(look.colour.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                                    Icon(look.icon, null, tint = look.colour, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${i + 1}. ${p.name}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(look.name, p.walk?.let { "${WalkRules.distance(it)} · ${WalkRules.mins(it)}" } ?: WalkRules.distance(p.straight),
                        OpeningHours.openNow(p.hours)).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            when {
                                walking == p.name -> Text("Working out the walk…", style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(top = 6.dp))
                                walked != null -> Text(walked.second?.let { "Walk drawn: ${WalkRules.distance(it.metres)}, about ${WalkRules.minutes(it.metres)}" } ?: "No way on foot on your map.",
                                    style = MaterialTheme.typography.bodySmall, color = t.link, modifier = Modifier.padding(top = 6.dp))
                            }
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(Icons.Outlined.DirectionsWalk, "Walk", strong = true) { picked = i; walkTo(p.name, p.lat, p.lon, f.lat, f.lon) }
                                Pill(Icons.Outlined.Directions, "Directions") { directions(p.lat, p.lon) }
                            }
                        }
                    }
                }
            }
            // One of the user's own places: what it is, how far from home, the walk there.
            pin?.let { p ->
                val away = home?.takeIf { it != p }?.let { h -> StreetGraph.metres(h.lat, h.lon, p.lat, p.lon) }
                val walked = route?.takeIf { it.first == p.label }
                Column(Modifier.fillMaxWidth().padding(12.dp).shadow(10.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(t.card).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.label, style = MaterialTheme.typography.titleMedium)
                    Text(p.why, style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    away?.let { Text("${WalkRules.distance(it)} from home in a straight line", style = MaterialTheme.typography.bodySmall, color = t.muted) }
                    when {
                        walking == p.label -> Text("Working out the walk on your map…", style = MaterialTheme.typography.bodyMedium)
                        walked != null -> Text(walked.second?.let { "${WalkRules.distance(it.metres)} on foot from home, about ${WalkRules.minutes(it.metres)}" }
                            ?: "No way on foot from home on your map.", style = MaterialTheme.typography.bodyMedium, color = t.link)
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (home != null && away != null && walked == null) Pill(Icons.Outlined.DirectionsWalk, "Walk from home", strong = true) { walkTo(p.label, p.lat, p.lon, home.lat, home.lon) }
                        Pill(Icons.Outlined.Directions, "Directions") { directions(p.lat, p.lon) }
                        TextButton(onClick = { pin = null }) { Text("Close") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, strong: Boolean = false, onClick: () -> Unit) {
    val t = LocalTokens.current
    // As every other pill: ink for the main action, the quiet fill for the other.
    val bg = if (strong) t.ink else t.fill
    val fg = if (strong) t.inkLabel else t.text
    Row(Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}
