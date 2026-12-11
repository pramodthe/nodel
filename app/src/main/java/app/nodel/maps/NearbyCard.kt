package app.nodel.maps

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nodel.AppGraph
import app.nodel.core.ui.LocalTokens
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min

/**
 * A "near" answer in Ask, as a card the way a maps app shows one: a small map with the places numbered around where
 * it was asked, then each place with its icon, kind, walk and time, and Directions; tap a place to mark it on the small
 * map, tap the map or "Show on map" for Nodel's map. Everything comes from the user's own map on the phone.
 */
@Composable
fun NearbyCard(f: Maps.Focus, graph: AppGraph, onOpenMap: () -> Unit) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    var picked by remember(f) { mutableIntStateOf(0) }
    // The streets around, read from the map file (a second or two); the card shows the list meanwhile.
    val radius = ((f.places.maxOfOrNull { it.straight } ?: 300.0) + 120.0).coerceAtLeast(250.0)
    val mini by produceState<MapView?>(null, f) { value = runCatching { graph.maps.view(emptyList(), radiusM = radius + 400, centre = f.lat to f.lon) }.getOrNull() }
    fun open() { graph.maps.focus = f; onOpenMap() }
    Column(Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(28.dp), ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
        .clip(RoundedCornerShape(28.dp)).background(t.card)) {
        Box(Modifier.fillMaxWidth().height(190.dp).background(t.canvas).clickable(role = Role.Button, onClickLabel = "Open the map") { open() }) {
            mini?.let { MiniMap(it, f, radius.toFloat(), picked) }
                ?: CircularProgressIndicator(Modifier.align(Alignment.Center).size(22.dp), strokeWidth = 2.dp)
            Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = t.muted,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(t.card.copy(alpha = 0.85f), RoundedCornerShape(8.dp)).padding(horizontal = 5.dp))
        }
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp)) {
            Text(f.title, style = MaterialTheme.typography.titleMedium, color = t.text)
            Text("${f.places.size} ${if (f.places.size == 1) "place" else "places"} · walking, from your map on this phone, works offline",
                style = MaterialTheme.typography.bodySmall, color = t.muted)
            Spacer(Modifier.height(6.dp))
            f.places.forEachIndexed { i, p ->
                val look = PlaceKinds.look(p.kind)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (i == picked) t.fill else Color.Transparent)
                    .clickable(role = Role.Button) { picked = i }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(look.colour.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                        Icon(look.icon, null, tint = look.colour, modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${i + 1}. ${p.name}", style = MaterialTheme.typography.titleSmall, color = t.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(look.name, p.walk?.let { "${WalkRules.distance(it)} · ${WalkRules.mins(it)}" } ?: WalkRules.distance(p.straight),
                        OpeningHours.openNow(p.hours)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Directions in the phone's maps app, only when tapped (that sends the place to it, as asking for directions does).
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Directions to ${p.name}") {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                            "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f&travelmode=walking".format(Locale.ROOT, p.lat, p.lon)))) }
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Directions, "Directions", tint = t.link, modifier = Modifier.size(22.dp)) }
                }
            }
            Row(Modifier.padding(top = 6.dp, start = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button) { open() }
                    .padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Map, null, tint = t.inkLabel, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text("Show on map", style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
                }
            }
        }
    }
}

// The small map: the streets around, the places numbered (the picked one bigger), and where it was asked.
@Composable
private fun MiniMap(m: MapView, f: Maps.Focus, radius: Float, picked: Int) {
    val t = LocalTokens.current
    val measurer = rememberTextMeasurer()
    val paths = remember(m) { List(3) { Path() }.also { ps -> m.streets.forEach { l -> val p = ps[l.kind]; p.moveTo(l.yx[1], l.yx[0]); for (i in 2 until l.yx.size step 2) p.lineTo(l.yx[i + 1], l.yx[i]) } } }
    val k = cos(Math.toRadians(m.lat0))
    fun x(lon: Double) = ((lon - m.lon0) * k * 111_320).toFloat()
    fun y(lat: Double) = (-(lat - m.lat0) * 110_574).toFloat()
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val scale = min(size.width, size.height) / (2 * radius)
        val c = center
        withTransform({ translate(c.x, c.y); scale(scale, scale, pivot = Offset.Zero) }) {
            drawPath(paths[MapView.PATH], t.faint, style = Stroke(1.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(paths[MapView.MINOR], t.line, style = Stroke(2.5f.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(paths[MapView.MAJOR], t.muted.copy(alpha = 0.5f), style = Stroke(4.dp.toPx() / scale, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val here = Offset(c.x + x(f.lon) * scale, c.y + y(f.lat) * scale)
        drawCircle(t.link.copy(alpha = 0.2f), 16.dp.toPx(), here); drawCircle(Color.White, 8.dp.toPx(), here); drawCircle(t.link, 6.dp.toPx(), here)
        f.places.withIndex().sortedBy { it.index == picked }.forEach { (i, p) ->
            val at = Offset(c.x + x(p.lon) * scale, c.y + y(p.lat) * scale)
            val r = (if (i == picked) 13 else 10).dp.toPx()
            drawCircle(Color.White, r + 2.dp.toPx(), at); drawCircle(if (i == picked) t.danger else PlaceKinds.look(p.kind).colour, r, at)
            val n = measurer.measure("${i + 1}", TextStyle(fontSize = if (i == picked) 12.sp else 11.sp, fontWeight = FontWeight.Bold, color = Color.White))
            drawText(n, topLeft = at - Offset(n.size.width / 2f, n.size.height / 2f))
        }
    }
}
