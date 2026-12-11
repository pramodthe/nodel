package app.nodel.health.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nodel.core.ui.Fur
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.pressBounce
import app.nodel.core.ui.softCard
import app.nodel.health.HealthMath
import app.nodel.health.LabParser
import app.nodel.health.LabReports
import app.nodel.home.MOVE_GOAL_KCAL
import java.time.format.TextStyle
import java.util.Locale

/**
 * The Health tab's summary: today's three rings, then one tile per measure. Each tile has its colour, name and when,
 * one big number with its unit, and its own small chart; tapping it opens that measure's page inside Health.
 * Colours match Home's rings, so a measure is the same colour everywhere: eaten mint, steps blue, moving amber,
 * nutrition sky, weight violet, blood tests red. As on every page, the colour is only on small marks (the icon, the
 * rings, the chart); names and numbers are in the text colour.
 */
object HealthColors {
    @Composable fun eaten() = LocalTokens.current.mint
    @Composable fun steps() = LocalTokens.current.link
    @Composable fun moving() = LocalTokens.current.amber
    @Composable fun nutrition() = Fur.sky
    @Composable fun weight() = LocalTokens.current.violet
    @Composable fun labs() = LocalTokens.current.danger
    @Composable fun medicines() = Fur.pink
}

private fun n(v: Int) = "%,d".format(Locale.UK, v)

/** One measure's tile: its coloured icon and name, when, a chevron; the big number with its unit and a line under; the chart. */
@Composable
fun MetricTile(icon: ImageVector, color: Color, title: String, whenText: String, value: String, unit: String?, sub: String?,
               onClick: () -> Unit, chart: @Composable () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().pressBounce().softCard(t).clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick)
        .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(whenText, style = MaterialTheme.typography.bodySmall, color = t.muted)
            Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.size(18.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(value, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    unit?.let { Spacer(Modifier.width(5.dp)); Text(it, style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(bottom = 4.dp)) }
                }
                sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(132.dp).height(58.dp), contentAlignment = Alignment.BottomEnd) { chart() }
        }
    }
}

/** Seven days as bars, today in full colour and the rest lighter; an optional dashed goal line. */
@Composable
fun WeekBars(values: List<Double>, color: Color, goal: Double? = null, modifier: Modifier = Modifier.fillMaxWidth().height(58.dp)) {
    val empty = LocalTokens.current.fill2; val line = LocalTokens.current.faint
    val max = ((values.maxOrNull() ?: 0.0).coerceAtLeast(goal ?: 0.0) * 1.12).coerceAtLeast(1.0)
    Canvas(modifier) {
        val slot = size.width / values.size.coerceAtLeast(1); val bw = slot * 0.56f
        values.forEachIndexed { i, v ->
            val h = (if (v <= 0) 0.06 else v / max).toFloat() * size.height
            val c = when { v <= 0 -> empty; i == values.lastIndex -> color; else -> color.copy(alpha = 0.45f) }
            drawRoundRect(c, Offset(i * slot + (slot - bw) / 2, size.height - h), Size(bw, h), CornerRadius(bw / 2.6f, bw / 2.6f))
        }
        goal?.let { val y = (size.height - it / max * size.height).toFloat()
            drawLine(line, Offset(0f, y), Offset(size.width, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 7f))) }
    }
}

/** A line with a soft fill under it (weight over time). */
@Composable
fun TrendLine(values: List<Double>, color: Color, goal: Double? = null, modifier: Modifier = Modifier.fillMaxWidth().height(58.dp)) {
    if (values.size < 2) return
    val line = LocalTokens.current.faint; val dot = LocalTokens.current.card
    Canvas(modifier.padding(vertical = 4.dp)) {
        val all = values + listOfNotNull(goal)
        val lo = all.min() - 0.5; val hi = all.max() + 0.5
        fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
        val pts = values.mapIndexed { i, v -> Offset(i * size.width / (values.size - 1), y(v)) }
        val fill = Path().apply { moveTo(pts.first().x, size.height); pts.forEach { lineTo(it.x, it.y) }; lineTo(pts.last().x, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f))))
        goal?.let { drawLine(line, Offset(0f, y(it)), Offset(size.width, y(it)), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 7f))) }
        pts.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 5f, cap = StrokeCap.Round) }
        drawCircle(color, 7f, pts.last()); drawCircle(dot, 3f, pts.last())
    }
}

/** Protein, carbs and fat as one rounded bar, split by their calories. */
@Composable
fun MacroStrip(p: Double, c: Double, f: Double, modifier: Modifier = Modifier.fillMaxWidth().height(12.dp)) {
    val t = LocalTokens.current
    val parts = listOf(4 * p to t.link, 4 * c to t.amber, 9 * f to t.violet)
    val total = parts.sumOf { it.first }
    Canvas(modifier.clip(RoundedCornerShape(50))) {
        if (total <= 0) { drawRect(t.fill2); return@Canvas }
        var x = 0f
        parts.forEach { (v, col) -> val w = (v / total * size.width).toFloat(); drawRect(col, Offset(x, 0f), Size(w, size.height)); x += w }
    }
}

/** The latest report's counts as three chips, high, low and in range, each with its coloured dot. */
@Composable
fun LabCounts(high: Int, low: Int, inRange: Int) {
    val t = LocalTokens.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Triple(high, "high", t.danger), Triple(low, "low", t.link), Triple(inRange, "ok", t.mint)).forEach { (v, label, col) ->
            Column(Modifier.clip(RoundedCornerShape(16.dp)).background(t.fill).padding(horizontal = 9.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$v", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(col)); Spacer(Modifier.width(3.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, color = t.muted)
                }
            }
        }
    }
}

/** Today: three rings (eaten vs target, steps vs goal, moving vs the move goal) and the numbers beside them. */
@Composable
fun TodayRings(d: HealthMath.Day, hint: String?, onSetUp: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().softCard(t).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        HealthRings(listOf(HealthColors.eaten() to (d.target?.let { d.eaten.toFloat() / it } ?: 0f),
            HealthColors.steps() to d.steps.toFloat() / d.stepGoal, HealthColors.moving() to d.active.toFloat() / MOVE_GOAL_KCAL), 126.dp)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RingFigure("Eaten", HealthColors.eaten(), n(d.eaten), d.target?.let { "/${n(it)} kcal" } ?: " kcal")
            if (d.target == null && hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = t.link, modifier = Modifier.clickable(role = Role.Button, onClick = onSetUp))
            RingFigure("Steps", HealthColors.steps(), n(d.steps), "/${n(d.stepGoal)}")
            RingFigure("Moving", HealthColors.moving(), n(d.active), "/$MOVE_GOAL_KCAL kcal")
        }
    }
}

@Composable
private fun RingFigure(label: String, color: Color, value: String, of: String) {
    val t = LocalTokens.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(of, style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = 2.dp, bottom = 2.dp))
        }
    }
}

@Composable
private fun HealthRings(rings: List<Pair<Color, Float>>, size: androidx.compose.ui.unit.Dp) {
    // The one moment of motion on opening: the rings sweep round to today's values (as on Home).
    val grow = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Canvas(Modifier.size(size)) {
        val stroke = this.size.minDimension * 0.105f
        rings.forEachIndexed { i, (color, frac) ->
            val inset = stroke / 2 + i * (stroke + stroke * 0.22f)
            val arc = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(color.copy(alpha = 0.16f), -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            val sweep = 360f * frac.coerceIn(0f, 1f) * grow.value
            if (sweep > 0f) drawArc(color, -90f, sweep.coerceAtLeast(4f * grow.value), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** The tiles, in the order people look: food, steps, movement, nutrition, weight, blood tests. */
@Composable
fun HealthTiles(day: HealthMath.Day, week: List<HealthMath.Day>, weights: List<Double>, latestWeight: Double?, targetWeight: Double?,
                labs: List<LabReports.Report>, meds: List<app.nodel.health.Medicines.Current> = emptyList(), onOpen: (String) -> Unit) {
    val logged = week.filter { it.eaten > 0 }
    MetricTile(Icons.Outlined.Restaurant, HealthColors.eaten(), "Calories eaten", "Today", n(day.eaten), "kcal",
        day.target?.let { t -> val left = t - day.eaten; if (left >= 0) "${n(left)} left of ${n(t)}" else "${n(-left)} over ${n(t)}" }
            ?: if (logged.isNotEmpty()) "${n(logged.sumOf { it.eaten } / logged.size)} a day this week" else null,
        onClick = { onOpen("eaten") }) { WeekBars(week.map { it.eaten.toDouble() }, HealthColors.eaten(), day.target?.toDouble()) }

    MetricTile(Icons.AutoMirrored.Outlined.DirectionsWalk, HealthColors.steps(), "Steps", "Today", n(day.steps), "steps",
        if (day.steps >= day.stepGoal) "Past your ${n(day.stepGoal)} goal" else "${n(day.stepGoal - day.steps)} to your ${n(day.stepGoal)} goal",
        onClick = { onOpen("steps") }) { WeekBars(week.map { it.steps.toDouble() }, HealthColors.steps(), day.stepGoal.toDouble()) }

    MetricTile(Icons.Outlined.LocalFireDepartment, HealthColors.moving(), "Movement", "Today", n(day.active), "kcal",
        day.burned?.let { "${n(it)} kcal burned with resting energy" } ?: "From steps and workouts",
        onClick = { onOpen("move") }) { WeekBars(week.map { it.active.toDouble() }, HealthColors.moving(), MOVE_GOAL_KCAL.toDouble()) }

    MetricTile(Icons.Outlined.PieChart, HealthColors.nutrition(), "Nutrition", "Today", "${day.proteinG.toInt()}", "g protein",
        if (day.eaten > 0) "Carbs ${day.carbsG.toInt()} g, fat ${day.fatG.toInt()} g" else "Nothing logged yet today",
        onClick = { onOpen("nutrition") }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MacroStrip(day.proteinG, day.carbsG, day.fatG)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("P" to LocalTokens.current.link, "C" to LocalTokens.current.amber, "F" to LocalTokens.current.violet).forEach { (l, c) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(c)); Spacer(Modifier.width(3.dp))
                        Text(l, style = MaterialTheme.typography.labelMedium, color = LocalTokens.current.muted)
                    }
                }
            }
        }
    }

    MetricTile(Icons.Outlined.MonitorWeight, HealthColors.weight(), "Weight", if (weights.size >= 2) "Last ${weights.size}" else "Latest",
        latestWeight?.let { HealthMath.fmt(it) } ?: "–", "kg",
        targetWeight?.let { t -> latestWeight?.let { "${HealthMath.fmt(kotlin.math.abs(it - t))} kg to your ${HealthMath.fmt(t)} kg goal" } }
            ?: if (weights.size < 2) "Log it a few times to see the trend" else null,
        onClick = { onOpen("weight") }) { TrendLine(weights, HealthColors.weight(), targetWeight) }

    if (meds.isNotEmpty()) {
        val next = meds.first(); val days = app.nodel.health.Medicines.daysLeft(next.med)
        MetricTile(Icons.Outlined.Medication, HealthColors.medicines(), "Medicines", "${meds.size} on file", "${days ?: "–"}",
            if (days == 1L) "day left" else "days left",
            "${next.med.name} ${next.med.strength}" + (next.med.repeatDue?.let { ", repeat due ${it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.UK))}" }
                ?: next.med.runsOut?.let { ", runs out ${it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.UK))}" } ?: ""),
            onClick = { onOpen("meds") }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                meds.take(3).forEach { c ->
                    val d = app.nodel.health.Medicines.daysLeft(c.med); val s = c.med.quantity?.let { q -> c.med.perDay?.let { (q / it).toLong() } }
                    val frac = if (d != null && s != null && s > 0) (d.toFloat() / s).coerceIn(0f, 1f) else 0f
                    val col = when { d == null -> LocalTokens.current.faint; d < 0 -> LocalTokens.current.danger; d <= 7 -> LocalTokens.current.amber; else -> HealthColors.medicines() }
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(LocalTokens.current.fill2)) {
                        Box(Modifier.fillMaxWidth(frac).height(8.dp).clip(RoundedCornerShape(50)).background(col))
                    }
                }
            }
        }
    }

    labs.lastOrNull()?.let { latest ->
        val high = latest.results.count { it.status == LabParser.Status.HIGH }
        val low = latest.results.count { it.status == LabParser.Status.LOW }
        val ok = latest.results.count { it.status == LabParser.Status.IN_RANGE }
        val names = latest.results.filter { it.status == LabParser.Status.HIGH || it.status == LabParser.Status.LOW }
            .map { app.nodel.health.LabRules.shortName(it) }
        MetricTile(Icons.Outlined.Science, HealthColors.labs(), "Blood tests",
            latest.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.UK)),
            "${high + low}", "outside range",
            names.take(3).joinToString(", ") + if (names.size > 3) " and ${names.size - 3} more" else "",
            onClick = { onOpen("labs") }) { LabCounts(high, low, ok) }
    }
}

/** A measure's page: the week as a large chart, then a few numbers in grey tiles. */
@Composable
fun MetricWeek(title: String, color: Color, week: List<HealthMath.Day>, values: List<Double>, goal: Double?, unit: String, stats: List<Pair<String, String>>, note: String?,
               goalWord: String = "goal") {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().softCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        WeekBars(values, color, goal, Modifier.fillMaxWidth().height(150.dp))
        Row(Modifier.fillMaxWidth()) {
            week.forEachIndexed { i, d ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(d.day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.UK), style = MaterialTheme.typography.labelMedium, color = t.muted)
                    val v = values[i]
                    Text(when { v <= 0 -> "–"; v < 1000 -> "${v.toInt()}"; else -> "%.1fk".format(Locale.UK, v / 1000) },
                        style = MaterialTheme.typography.labelMedium, color = if (i == values.lastIndex) t.text else t.faint)
                }
            }
        }
        goal?.let { Text("The dashed line is your ${n(it.toInt())} $unit $goalWord.", style = MaterialTheme.typography.bodySmall, color = t.faint) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.forEach { (v, l) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(t.fill).padding(horizontal = 12.dp, vertical = 12.dp)) {
                    Text(v, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(l, style = MaterialTheme.typography.bodySmall, color = t.muted, maxLines = 2)
                }
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.faint) }
    }
}
