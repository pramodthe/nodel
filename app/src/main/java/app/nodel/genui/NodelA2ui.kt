package app.nodel.genui

import app.nodel.core.ui.softCard
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import android.util.Log
import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentReference
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiComponentState
import androidx.a2ui.compose.runtime.A2uiMessageParser
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.runtime.observeA2uiComponentState
import androidx.a2ui.compose.ui.A2uiCatalog
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.a2ui.compose.ui.A2uiMessageProcessor
import androidx.a2ui.model.processor.A2uiMessageProcessor
import androidx.a2ui.model.protocol.A2uiClientEventMessage
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.DinnerDining
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Nodel's A2UI catalog. The GenUI writer composes screens from these components; each takes
 * one record (`data`, a binding into the dataset the phone gathered) and an optional `title`. Visual language (v3):
 * white cards with 28 dp corners and a soft shadow, a header with a colour disc and a meta chip, grey tiles inside
 * cards (stats, quotes, form fields), solid-colour avatars, calendar date tiles, and black pill buttons.
 * Forms keep their fields locally and send one `submit` event; the app validates and the user confirms.
 *
 * Text matches Nodel's reply bubble, so a card reads as Nodel talking: body 15 (bodyLarge), secondary 12 (bodySmall),
 * card titles 16 (titleMedium), names 18 (titleLarge), one big number 26 (headlineMedium), chips and labels 13
 * (labelMedium). Nothing else.
 */
object NodelCatalog {
    const val ID = "https://github.com/pramodthe/nodel/a2ui/catalogs/nodel/v2"

    // ------------------------------------------------------------------ properties
    private val children = A2uiProperty.childList("children", true, "Child component ids, top to bottom")
    private val data = A2uiProperty.dynamicValue("data", false, "The record this component shows: {\"path\": \"/person\"}")
    private val title = A2uiProperty.string("title", false, "Optional short title")

    @Suppress("UNCHECKED_CAST")
    private fun obj(v: Any?): Map<String, Any?> = (v as? Map<String, Any?>).orEmpty()
    @Suppress("UNCHECKED_CAST")
    private fun list(v: Any?): List<Map<String, Any?>> = ((v as? Map<String, Any?>)?.get("items") as? List<*> ?: v as? List<*>)
        ?.mapNotNull { it as? Map<String, Any?> }.orEmpty()
    private fun s(m: Map<String, Any?>, k: String) = m[k]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
    private fun event(name: String, context: Map<String, Any?>) = mapOf("event" to mapOf("name" to name, "context" to context))

    // ------------------------------------------------------------------ design system (v3: white 28 dp cards, colour discs, ink pills)
    private object K {
        val radius = RoundedCornerShape(28.dp)
        val tile = RoundedCornerShape(16.dp)
        val pad = 18.dp
        val gap = 16.dp
    }
    private val T @Composable get() = app.nodel.core.ui.LocalTokens.current
    private fun Color.deep() = Color(red * 0.72f, green * 0.72f, blue * 0.72f, alpha)

    @Composable
    private fun Shell(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
        Column(
            modifier.fillMaxWidth()
                .shadow(18.dp, K.radius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
                .clip(K.radius).background(T.card).padding(K.pad),
            verticalArrangement = Arrangement.spacedBy(K.gap), content = content,
        )
    }

    @Composable
    private fun Disc(icon: ImageVector, tint: Color, size: Int = 42) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.48f).dp))
        }
    }

    @Composable
    private fun Header(icon: ImageVector, title: String, meta: String? = null, tint: Color = T.link) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Disc(icon, tint)
            Spacer(Modifier.width(12.dp))
            // A short meta ("3 open") is a chip; a long one ("20 Nov – 26 Nov") goes under the title, so the title keeps its line.
            // A record's subject is shown only when it's a name or a count ("Priya", "3 open"), not a data label ("spending").
            val meta = meta?.takeUnless { it.firstOrNull()?.isLowerCase() == true }
            val short = !meta.isNullOrBlank() && meta.length <= 12
            Column(Modifier.weight(1f)) {
                Text(app.nodel.memory.FactText.sentence(title), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!meta.isNullOrBlank() && !short) Text(meta, style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1)
            }
            if (short) { Spacer(Modifier.width(8.dp)); Chip(meta!!) }
        }
    }

    /** Small grey chip for meta values (counts, dates). */
    @Composable
    private fun Chip(text: String, bg: Color = T.fill, fg: Color = T.muted) =
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp))

    /** A person's disc: their initial on a colour picked from their name, so each person keeps their colour. */
    @Composable
    private fun Avatar(name: String, size: Int = 44) {
        val palette = listOf(app.nodel.core.ui.Fur.violet, app.nodel.core.ui.Fur.pink, app.nodel.core.ui.Fur.blue,
            app.nodel.core.ui.Fur.mint, app.nodel.core.ui.Fur.amber, app.nodel.core.ui.Fur.sky)
        val c = palette[Math.floorMod(name.trim().lowercase().hashCode(), palette.size)]
        Box(Modifier.size(size.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c, c.deep()))),
            contentAlignment = Alignment.Center) {
            Text(app.nodel.graph.PersonText.initial(name), color = Color.White, fontWeight = FontWeight.SemiBold,
                fontSize = androidx.compose.ui.unit.TextUnit(size * 0.42f, androidx.compose.ui.unit.TextUnitType.Sp))
        }
    }

    @Composable private fun Hairline(inset: Int = 0) = Box(Modifier.fillMaxWidth().padding(start = inset.dp).height(1.dp).background(T.line))

    @Composable
    private fun SectionLabel(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, color = T.muted)

    /** Headline numbers as grey tiles inside a card: the value big, the label under it. */
    @Composable
    private fun Stats(rs: List<Map<String, Any?>>) {
        if (rs.isEmpty()) return
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rs.take(3).forEach { r ->
                Column(Modifier.weight(1f).clip(K.tile).background(T.fill).padding(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val v = "${r["value"]}"
                    Text(v, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    Text("${r["label"]}", style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 2)
                }
            }
        }
    }

    /** A fact that a later one replaced: struck through, muted, with a "changed" chip (history stays visible). */
    @Composable
    private fun FactText(text: String, changed: String?, modifier: Modifier = Modifier) {
        if (changed == null) { Text(text, style = MaterialTheme.typography.bodyLarge, modifier = modifier); return }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = T.muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
            Chip(changed, T.amber.copy(alpha = 0.14f), T.amber.deep())
        }
    }

    /** A relationship chip: the other person's avatar, then "sister · Rosa". */
    @Composable
    private fun RelChip(label: String, name: String, onClick: (() -> Unit)? = null) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(T.fill).let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }
            .padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name.ifBlank { label }, 28); Spacer(Modifier.width(8.dp))
            Text(if (name.isBlank()) label else name, style = MaterialTheme.typography.labelMedium, color = T.text)
            if (name.isNotBlank()) { Spacer(Modifier.width(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium, color = T.muted) }
        }
    }

    @Composable
    private fun Bars(rs: List<Map<String, Any?>>, caption: String?, color: Color = T.link) {
        if (rs.isEmpty()) return
        val values = rs.map { (it["value"] as? Number)?.toDouble() ?: 0.0 }
        val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val peak = values.indexOf(values.max())
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!caption.isNullOrBlank()) SectionLabel(caption); Spacer(Modifier.weight(1f))
                if (values[peak] > 0) Chip("Peak ${rs[peak]["display"] ?: values[peak].toInt()}", color.copy(alpha = 0.12f), color.deep())
            }
            Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    Box(Modifier.weight(1f).fillMaxHeight(((v / max).toFloat()).coerceAtLeast(0.06f)).clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                        .background(if (i == peak) color else if (v > 0) color.copy(alpha = 0.28f) else T.fill))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rs.forEach { r ->
                    // "16 Nov" doesn't fit under a bar: the day over the month.
                    Text("${r["label"] ?: ""}".replace(' ', '\n'), style = MaterialTheme.typography.labelMedium, color = T.faint, maxLines = 2,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
        }
    }

    /** "Mar 18" as a little calendar tile. */
    @Composable
    private fun DateTile(date: String) {
        val p = date.trim().split(' ')
        val (mon, day) = when {
            p.size == 2 && p[1].all { it.isDigit() } -> p[0] to p[1]
            p.size == 2 && p[0].all { it.isDigit() } -> p[1] to p[0]
            else -> null to null
        }
        Column(Modifier.width(48.dp).clip(RoundedCornerShape(16.dp)).background(T.fill).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (mon != null && day != null) {
                Text(mon.take(3), style = MaterialTheme.typography.labelMedium, color = T.danger)
                Text(day, style = MaterialTheme.typography.titleMedium)
            } else Text(date, style = MaterialTheme.typography.labelMedium, color = T.muted, textAlign = TextAlign.Center)
        }
    }

    @Composable
    private fun DatedRow(date: String, text: String, onClick: (() -> Unit)?, changed: String? = null, trailing: @Composable (() -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            DateTile(date)
            Spacer(Modifier.width(12.dp))
            FactText(text, changed, Modifier.weight(1f))
            if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        }
    }

    @Composable
    private fun A2uiComponentScope.Child(id: String, modifier: Modifier = Modifier) {
        when (val st = observeA2uiComponentState(A2uiComponentReference(id))) {
            is A2uiComponentState.Success -> A2uiComponent(st.component, modifier)
            is A2uiComponentState.Error -> Text("⚠ ${st.exception.message}", color = MaterialTheme.colorScheme.error)
            else -> Unit
        }
    }

    /** Base for record components: binds `data` and `title`, then draws [Draw]. */
    private abstract class RecordComponent(override val name: String, override val description: String) : A2uiComponent {
        override val properties: List<A2uiProperty<*>> = listOf(data, title)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Draw(properties.bind(data), properties[title], modifier)
        }
        @Composable abstract fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier)
    }

    // ------------------------------------------------------------------ layout
    private object ColumnC : A2uiComponent {
        override val name = "Column"; override val description = "Vertical stack of children"
        override val properties: List<A2uiProperty<*>> = listOf(children)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                properties.bindChildReferences(children).orEmpty().forEach { ref -> Child(ref.id) }
            }
        }
    }

    private object HeadingC : A2uiComponent {
        override val name = "Heading"; override val description = "A section heading"
        override val properties: List<A2uiProperty<*>> = listOf(title)
        @Composable override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
            Text(properties[title] ?: "", modifier.padding(top = 8.dp, start = 4.dp), style = MaterialTheme.typography.titleLarge)
        }
    }

    /**
     * The daily brief ("Nodel suggests"): each item a white card with a coloured icon circle, why it's here, a one-tap
     * action when there is one (Remind me, Add to calendar, Log lunch, Message Daniel), and Done / Later. A check-in's
     * question ("Did you send the Leeds deck to Tom?") has its answers instead: Done, Not yet, Drop it.
     */
    private object DailyBriefC : RecordComponent("DailyBrief", "Today's brief") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); val t = app.nodel.core.ui.LocalTokens.current
            // One suggestion at a time; the rest open on demand, so Home isn't a stack of cards.
            var all by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title ?: "Today", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (rs.size > 1) Text(if (all) "Show less" else "Show all ${rs.size}", style = MaterialTheme.typography.labelLarge, color = t.link,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { all = !all }.padding(horizontal = 10.dp, vertical = 12.dp))
                }
                (if (all) rs else rs.take(1)).forEach { r ->
                    val kind = s(r, "kind") ?: ""
                    val (icon, tint) = when (kind) {
                        "overdue" -> Icons.Outlined.ErrorOutline to t.danger
                        "today", "soon", "week" -> Icons.Outlined.CalendarMonth to t.amber
                        "changed" -> Icons.Outlined.AltRoute to t.link
                        "kept" -> Icons.Outlined.Check to t.ok
                        "quiet" -> Icons.Outlined.People to t.violet
                        "appointment" -> Icons.Outlined.Event to t.link
                        "meal" -> Icons.Outlined.Restaurant to t.mint
                        "question" -> Icons.AutoMirrored.Outlined.HelpOutline to t.violet
                        "same" -> Icons.Outlined.People to t.violet
                        "still" -> Icons.AutoMirrored.Outlined.HelpOutline to t.link
                        "copies" -> Icons.Outlined.TaskAlt to t.mint
                        else -> Icons.Outlined.TaskAlt to t.link
                    }
                    // Icon, title and why on top; the buttons get the card's full width underneath, so they stay on one line.
                    Column(Modifier.fillMaxWidth().shadow(18.dp, K.radius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
                        .clip(K.radius).background(t.card).clickable(role = Role.Button) {
                            (r["entity"] as? Number)?.let { dispatchAction(event("open_entity", mapOf("entityId" to it))) }
                                ?: dispatchAction(event("open_note", mapOf("noteId" to r["note"])))
                        }.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${r["title"]}", style = MaterialTheme.typography.titleMedium, color = if (kind == "kept") t.muted else t.text,
                                    textDecoration = if (kind == "kept") androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                                Text("${r["reason"]}", style = MaterialTheme.typography.bodySmall, color = if (kind == "overdue") t.danger else t.muted)
                            }
                        }
                        val action = s(r, "action")
                        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // A check-in's question: answered here as on its notification.
                            if (kind == "question") listOf("kept" to "Done", "not_yet" to "Not yet", "dropped" to "Drop it").forEachIndexed { i, (answer, label) ->
                                Text(label, style = MaterialTheme.typography.labelLarge, color = if (i == 0) t.inkLabel else t.text,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (i == 0) t.ink else t.fill)
                                        .clickable(role = Role.Button) { dispatchAction(event("brief_answer", mapOf("key" to r["key"], "answer" to answer))) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp))
                            }
                            // Two things memory couldn't tell apart: merged, kept apart, or asked another day.
                            if (kind == "same") listOf("same" to "Same", "different" to "Different", "later" to "Not sure").forEachIndexed { i, (answer, label) ->
                                Text(label, style = MaterialTheme.typography.labelLarge, color = if (i == 0) t.inkLabel else t.text,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (i == 0) t.ink else t.fill)
                                        .clickable(role = Role.Button) { dispatchAction(event("brief_same", mapOf("key" to r["key"], "answer" to answer))) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp))
                            }
                            // A fact the memory tidy doubts: kept, ended as a correction, or asked another day.
                            if (kind == "still") listOf("yes" to "Yes", "no" to "No", "later" to "Not sure").forEachIndexed { i, (answer, label) ->
                                Text(label, style = MaterialTheme.typography.labelLarge, color = if (i == 0) t.inkLabel else t.text,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (i == 0) t.ink else t.fill)
                                        .clickable(role = Role.Button) { dispatchAction(event("brief_still", mapOf("key" to r["key"], "answer" to answer))) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp))
                            }
                            if (kind == "question" || kind == "same" || kind == "still") return@FlowRow
                            if (action != null) Text(action, style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink)
                                    .clickable(role = Role.Button) { dispatchAction(event("brief_act", mapOf("key" to r["key"], "act" to r["act"], "title" to r["title"]))) }.padding(horizontal = 16.dp, vertical = 8.dp))
                            // Done hides it for good; a meal or a quiet friend only ever waits for later.
                            if (kind != "meal" && kind != "quiet") Text(if (kind == "kept" || kind == "copies") "Got it" else "Done", style = MaterialTheme.typography.labelLarge,
                                color = if (action == null) t.inkLabel else t.text,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (action == null) t.ink else t.fill)
                                    .clickable(role = Role.Button) { dispatchAction(event("brief", mapOf("key" to r["key"], "action" to "done"))) }.padding(horizontal = 16.dp, vertical = 8.dp))
                            if (kind != "kept" && kind != "copies") Text("Later", style = MaterialTheme.typography.labelLarge, color = t.text,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                                    .clickable(role = Role.Button) { dispatchAction(event("brief", mapOf("key" to r["key"], "action" to "later"))) }.padding(horizontal = 16.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
    }

    /**
     * The weekly review on Home ([WeekRules]): one card, a line per part (promises kept, still to do, spent, next week,
     * notes and check-ins), each with its icon, and "Got it", which hides it until next week.
     */
    private object WeekReviewC : RecordComponent("WeekReview", "Your week") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d); val t = app.nodel.core.ui.LocalTokens.current
            // Closed, the card is its first line, two rows at most; "Show more" opens the rest. (Two lines and two pills,
            // one of them ink, made it the loudest thing on Home after the voice card.)
            val lines = list(m["lines"])
            var open by androidx.compose.runtime.remember(m["key"]) { androidx.compose.runtime.mutableStateOf(false) }
            val long = lines.size > 1 || lines.any { (s(it, "text") ?: "").length > 90 }
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title ?: "Your week", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text(s(m, "title")?.substringAfter(", ") ?: "", style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
                Column(Modifier.fillMaxWidth().softCard(t).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    (if (open || !long) lines else lines.take(1)).forEach { l ->
                        val (icon, tint) = when (s(l, "kind")) {
                            "kept" -> Icons.Outlined.Check to t.ok
                            "todo" -> Icons.Outlined.TaskAlt to t.amber
                            "money" -> Icons.Outlined.AccountBalanceWallet to t.mint
                            "next" -> Icons.Outlined.CalendarMonth to t.link
                            "goals" -> Icons.Outlined.TaskAlt to t.violet
                            "agent" -> Icons.Outlined.Check to t.link
                            "memory" -> Icons.Outlined.People to t.violet
                            "changed" -> Icons.Outlined.AltRoute to t.link
                            else -> Icons.Outlined.EditNote to t.violet
                        }
                        Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(s(l, "text") ?: "", style = MaterialTheme.typography.bodyMedium, color = t.text, modifier = Modifier.padding(top = 5.dp),
                                maxLines = if (open || !long) Int.MAX_VALUE else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                    // Quiet actions: the one ink button on Home is the voice card's.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (long) Text(if (open) "Show less" else "Show more", style = MaterialTheme.typography.labelLarge, color = t.text,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                                .clickable(role = Role.Button) { open = !open }.padding(horizontal = 16.dp, vertical = 8.dp))
                        Text("Got it", style = MaterialTheme.typography.labelLarge, color = t.muted,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .clickable(role = Role.Button) { dispatchAction(event("brief", mapOf("key" to m["key"], "action" to "done"))) }
                                .padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ health (laid out on the phone only; see HealthScreen)
    private fun num(m: Map<String, Any?>, k: String) = (m[k] as? Number)?.toDouble()
    private fun kcal(v: Double) = "%,d".format(Locale.UK, v.roundToInt())

    /** Protein, carbs and fat as one bar split by their calories, with grams under it. */
    @Composable
    private fun MacroSplit(p: Double, c: Double, f: Double) {
        val kp = 4 * p; val kc = 4 * c; val kf = 9 * f; val total = (kp + kc + kf).coerceAtLeast(1.0)
        val colors = listOf(T.link, T.amber, T.violet)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50))) {
                drawRect(Color(0x11000000))
                var x = 0f
                listOf(kp, kc, kf).forEachIndexed { i, v -> val w = (v / total * size.width).toFloat(); drawRect(colors[i], Offset(x, 0f), Size(w, size.height)); x += w }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Protein" to p, "Carbs" to c, "Fat" to f).forEachIndexed { i, (l, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors[i])); Spacer(Modifier.width(6.dp))
                        Text("$l ${v.roundToInt()} g", style = MaterialTheme.typography.bodySmall, color = T.muted)
                    }
                }
            }
        }
    }

    /** Today (or one day) at a glance: a ring of calories against the target, what's left, the macro split, steps and movement. */
    private object HealthTodayC : RecordComponent("HealthToday", "One day of eating and movement") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val h = obj(d)
            val eaten = num(h, "eaten") ?: 0.0; val target = num(h, "target"); val left = num(h, "left")
            val frac = if (target == null || target <= 0) 0f else (eaten / target).toFloat().coerceIn(0f, 1.5f)
            Shell(modifier) {
                Header(Icons.Outlined.FavoriteBorder, title ?: "Your day", s(h, "about"), T.mint)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                        val track = T.fill2; val fill = if (frac > 1f) T.amber else T.mint
                        Canvas(Modifier.fillMaxSize()) {
                            val w = 10.dp.toPx(); val arc = Size(size.width - w, size.height - w); val o = Offset(w / 2, w / 2)
                            drawArc(track, -90f, 360f, false, o, arc, style = Stroke(w, cap = StrokeCap.Round))
                            drawArc(fill, -90f, 360f * frac.coerceAtMost(1f), false, o, arc, style = Stroke(w, cap = StrokeCap.Round))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (target == null) "–" else "${(frac * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
                            Text("of target", style = MaterialTheme.typography.labelMedium, color = T.muted)
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${kcal(eaten)} kcal eaten", style = MaterialTheme.typography.titleLarge)
                        when {
                            target == null -> Text("Add your details in Health for a daily target", style = MaterialTheme.typography.bodySmall, color = T.muted)
                            left != null && left >= 0 -> Text("${kcal(left)} left of ${kcal(target)}", style = MaterialTheme.typography.bodySmall, color = T.muted)
                            left != null -> Text("${kcal(-left)} over ${kcal(target)}", style = MaterialTheme.typography.bodySmall, color = T.amber.deep())
                        }
                        if (eaten > 0) Text("Somewhere between ${kcal(num(h, "low") ?: eaten)} and ${kcal(num(h, "high") ?: eaten)}",
                            style = MaterialTheme.typography.bodySmall, color = T.faint)
                    }
                }
                if (eaten > 0) MacroSplit(num(h, "protein") ?: 0.0, num(h, "carbs") ?: 0.0, num(h, "fat") ?: 0.0)
                val burned = num(h, "burned")
                Stats(listOf(
                    mapOf("value" to kcal(num(h, "steps") ?: 0.0), "label" to "of ${kcal(num(h, "stepGoal") ?: 8000.0)} steps"),
                    if (burned != null) mapOf("value" to kcal(burned), "label" to "kcal burned") else mapOf("value" to kcal(num(h, "active") ?: 0.0), "label" to "kcal moving"),
                ))
            }
        }
    }

    /** The meals and snacks logged on one day, each with its time and calories, and the day's total. */
    private object MealListC : RecordComponent("MealList", "Meals logged on one day") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d); val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.Restaurant, title ?: "Meals", s(m, "about"), T.mint)
                if (rs.isEmpty()) Text("Nothing logged yet. Tell Nodel what you ate, or add a photo.", style = MaterialTheme.typography.bodyLarge, color = T.muted)
                Column {
                    rs.forEachIndexed { i, r ->
                        if (i > 0) Hairline(54)
                        val meal = s(r, "meal") ?: "snack"
                        val (icon, tint) = when (meal) {
                            "breakfast" -> Icons.Outlined.WbSunny to T.amber
                            "lunch" -> Icons.Outlined.Restaurant to T.mint
                            "dinner" -> Icons.Outlined.DinnerDining to T.violet
                            else -> Icons.Outlined.Cookie to T.link
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Disc(icon, tint, 42); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s(r, "title") ?: "", style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(meal.replaceFirstChar { it.uppercase() }, s(r, "time")).joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall, color = T.muted)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("${r["kcal"]} kcal", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (rs.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(K.tile).background(T.fill).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("Total", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${m["total"]} kcal", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    /** What one day's food was made of: the protein/carbs/fat split, then fibre, sugar and salt. */
    private object MacrosC : RecordComponent("Macros", "Protein, carbs, fat and more for one day") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d)
            Shell(modifier) {
                Header(Icons.Outlined.PieChart, title ?: "What you ate", s(m, "about"), T.link)
                if ((num(m, "meals") ?: 0.0) <= 0) { Text("Nothing logged yet.", style = MaterialTheme.typography.bodyLarge, color = T.muted); return@Shell }
                MacroSplit(num(m, "protein") ?: 0.0, num(m, "carbs") ?: 0.0, num(m, "fat") ?: 0.0)
                Stats(listOf(
                    mapOf("value" to "${(num(m, "fiber") ?: 0.0).roundToInt()} g", "label" to "Fibre"),
                    mapOf("value" to "${(num(m, "sugar") ?: 0.0).roundToInt()} g", "label" to "Sugar"),
                    mapOf("value" to "%.1f g".format(Locale.UK, num(m, "salt") ?: 0.0), "label" to "Salt"),
                ))
                Text("Estimates from what you logged, worked out on this phone.", style = MaterialTheme.typography.bodySmall, color = T.faint)
            }
        }
    }

    /** The last seven days: calories each day against the target (dashed), then average steps and days on target. */
    private object HealthWeekC : RecordComponent("HealthWeek", "Seven days of eating and steps") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val w = obj(d); val rs = list(d)
            val target = num(w, "target")
            val values = rs.map { num(it, "eaten") ?: 0.0 }
            val max = ((values.maxOrNull() ?: 0.0).coerceAtLeast(target ?: 0.0) * 1.15).coerceAtLeast(1.0)
            Shell(modifier) {
                Header(Icons.Outlined.DateRange, title ?: "Last 7 days", s(w, "about"), T.mint)
                val ok = T.mint; val over = T.amber; val empty = T.fill2; val line = T.muted
                Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                    val slot = size.width / rs.size.coerceAtLeast(1); val bw = slot * 0.56f
                    rs.forEachIndexed { i, r ->
                        val v = values[i]; val h = (if (v <= 0) 0.05 else v / max).toFloat() * size.height
                        drawRoundRect(if (v <= 0) empty else if (r["over"] == true) over else ok, Offset(i * slot + (slot - bw) / 2, size.height - h), Size(bw, h), CornerRadius(10f, 10f))
                    }
                    target?.let { val y = (size.height - it / max * size.height).toFloat()
                        drawLine(line, Offset(0f, y), Offset(size.width, y), 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
                }
                Row(Modifier.fillMaxWidth()) {
                    rs.forEachIndexed { i, r ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${r["label"]}", style = MaterialTheme.typography.labelMedium, color = T.muted)
                            val v = values[i]
                            Text(when { v <= 0 -> "–"; v < 1000 -> "${v.roundToInt()}"; else -> "%.1fk".format(Locale.UK, v / 1000) },
                                style = MaterialTheme.typography.labelMedium, color = T.faint)
                        }
                    }
                }
                Text("Calories eaten each day" + (target?.let { ". The dashed line is your ${kcal(it)} target." } ?: ".") +
                    " Averages count only the days you logged food.", style = MaterialTheme.typography.bodySmall, color = T.faint)
                Stats(listOf(
                    mapOf("value" to kcal(num(w, "avgEaten") ?: 0.0), "label" to "kcal a day"),
                    mapOf("value" to kcal(num(w, "avgSteps") ?: 0.0), "label" to "steps a day"),
                    mapOf("value" to "${(num(w, "daysLogged") ?: 0.0).roundToInt()} of 7", "label" to "days logged"),
                ))
            }
        }
    }

    /** Weigh-ins over time as a line, the latest, and how far the goal is. */
    private object WeightTrendC : RecordComponent("WeightTrend", "Weight over time") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val w = obj(d); val rs = list(d)
            val latest = num(w, "latest"); val target = num(w, "target"); val change = num(w, "change")
            Shell(modifier) {
                Header(Icons.Outlined.MonitorWeight, title ?: "Weight", null, T.violet)
                if (latest == null) { Text("No weigh-ins yet. Say \"I weigh 72 kg\" to log one.", style = MaterialTheme.typography.bodyLarge, color = T.muted); return@Shell }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${app.nodel.genui.HealthSurface.kg(latest)} kg", style = MaterialTheme.typography.headlineMedium)
                    val parts = listOfNotNull(
                        target?.let { t -> val gap = latest - t
                            if (kotlin.math.abs(gap) < 0.05) "At your ${app.nodel.genui.HealthSurface.kg(t)} kg goal" else "${app.nodel.genui.HealthSurface.kg(kotlin.math.abs(gap))} kg to your ${app.nodel.genui.HealthSurface.kg(t)} kg goal" },
                        change?.takeIf { rs.size >= 2 }?.let { c -> (if (c > 0) "+" else if (c < 0) "−" else "") + "${app.nodel.genui.HealthSurface.kg(kotlin.math.abs(c))} kg since ${w["since"]}" },
                    )
                    parts.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = T.muted) }
                }
                val kgs = rs.map { num(it, "kg") ?: 0.0 }
                if (kgs.size < 2) Text("One weigh-in so far. Log another on a different day to see the trend.", style = MaterialTheme.typography.bodySmall, color = T.faint)
                if (kgs.size >= 2) {
                    val violet = T.violet; val goal = T.muted
                    Canvas(Modifier.fillMaxWidth().height(90.dp).padding(vertical = 6.dp)) {
                        val lo = (kgs + listOfNotNull(target)).min() - 0.5; val hi = (kgs + listOfNotNull(target)).max() + 0.5
                        fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
                        target?.let { drawLine(goal, Offset(0f, y(it)), Offset(size.width, y(it)), 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
                        val pts = kgs.mapIndexed { i, v -> Offset(i * size.width / (kgs.size - 1), y(v)) }
                        pts.zipWithNext().forEach { (a, b) -> drawLine(violet, a, b, 6f, cap = StrokeCap.Round) }
                        pts.forEach { drawCircle(violet, 7f, it); drawCircle(Color.White, 3f, it) }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Text("${rs.first()["label"]}", style = MaterialTheme.typography.labelMedium, color = T.faint, modifier = Modifier.weight(1f))
                        Text("${rs.last()["label"]}", style = MaterialTheme.typography.labelMedium, color = T.faint)
                    }
                    if (target != null) Text("The dashed line is your goal.", style = MaterialTheme.typography.bodySmall, color = T.faint)
                }
            }
        }
    }

    // ------------------------------------------------------------------ lab reports (laid out on the phone only; see LabSurface)
    @Composable private fun labColor(status: String?) = when (status) { "high" -> T.danger; "low" -> T.link; "in" -> T.mint; else -> T.muted }
    private fun labWord(status: String?) = when (status) { "high" -> "High"; "low" -> "Low"; "in" -> "In range"; else -> "No range" }
    private fun arrow(trend: String?) = when (trend) { "up" -> " ↑"; "down" -> " ↓"; else -> "" }

    @Composable
    private fun StatusPill(status: String?) {
        val c = labColor(status)
        Text(labWord(status), style = MaterialTheme.typography.labelMedium, color = c.deep(),
            modifier = Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
    }

    @Composable
    private fun A2uiComponentScope.LabRow(r: Map<String, Any?>) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = "Open ${r["name"]}") {
            dispatchAction(event("lab_test", mapOf("key" to r["key"], "name" to r["name"])))
        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${r["name"]}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(s(r, "range")?.let { "Range $it" }, s(r, "last")?.let { "last time $it${arrow(s(r, "trend"))}" }).joinToString(", "),
                    style = MaterialTheme.typography.bodySmall, color = T.muted)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${r["value"]}", style = MaterialTheme.typography.titleMedium, color = if (s(r, "status") == "in") T.text else labColor(s(r, "status")).deep())
                    s(r, "unit")?.let { Spacer(Modifier.width(4.dp)); Text(it, style = MaterialTheme.typography.bodySmall, color = T.muted) }
                }
                StatusPill(s(r, "status"))
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = T.faint, modifier = Modifier.padding(start = 4.dp).size(20.dp))
        }
    }

    /** One lab report: counts of high, low and in range; the results outside the range first; the rest on request. */
    private object LabReportC : RecordComponent("LabReport", "One blood test report") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d); val rs = list(d)
            val out = rs.filter { s(it, "status") == "high" || s(it, "status") == "low" }
            val rest = rs - out.toSet()
            var all by remember(d) { mutableStateOf(false) }
            Shell(modifier) {
                Header(Icons.Outlined.Science, title ?: "Blood test", listOfNotNull(s(m, "lab"), s(m, "about")).joinToString(", "), T.danger)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Triple("High", "high", "high"), Triple("Low", "low", "low"), Triple("In range", "inRange", "in")).forEach { (label, field, st) ->
                        val c = labColor(st)
                        Column(Modifier.weight(1f).clip(K.tile).background(c.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 12.dp)) {
                            Text("${(m[field] as? Number)?.toInt() ?: 0}", style = MaterialTheme.typography.headlineMedium, color = c.deep())
                            Text(label, style = MaterialTheme.typography.bodySmall, color = T.muted)
                        }
                    }
                }
                if (out.isNotEmpty()) Column {
                    SectionLabel("Outside the lab's range")
                    out.forEachIndexed { i, r -> if (i > 0) Hairline(); LabRow(r) }
                }
                if (rest.isNotEmpty()) {
                    if (all) Column { SectionLabel("In range"); rest.forEachIndexed { i, r -> if (i > 0) Hairline(); LabRow(r) } }
                    else Row(Modifier.fillMaxWidth().clip(K.tile).background(T.fill).clickable(role = Role.Button) { all = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Show the ${rest.size} in range", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.KeyboardArrowDown, null, tint = T.muted)
                    }
                }
                Text("Read from the report on this phone. High and low use the lab's own ranges. Nodel explains results; it doesn't diagnose.",
                    style = MaterialTheme.typography.bodySmall, color = T.faint)
            }
        }
    }

    /** One test: the latest value against the lab's range, the change since last time, every report's value, and Explain. */
    private object LabTestC : RecordComponent("LabTest", "One blood test result over time") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d); val rs = list(d); val st = s(m, "status")
            Shell(modifier) {
                Header(Icons.Outlined.Science, title ?: s(m, "name") ?: "Result", null, labColor(st))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${m["value"]}", style = MaterialTheme.typography.headlineMedium, color = if (st == "in") T.text else labColor(st).deep())
                        s(m, "unit")?.let { Spacer(Modifier.width(6.dp)); Text(it, style = MaterialTheme.typography.bodyLarge, color = T.muted) }
                        Spacer(Modifier.width(10.dp)); StatusPill(st)
                    }
                    s(m, "about")?.let { Text("Report of $it", style = MaterialTheme.typography.bodySmall, color = T.muted) }
                    s(m, "range")?.let { Text("The lab's range: $it", style = MaterialTheme.typography.bodySmall, color = T.muted) }
                    s(m, "last")?.let { Text("Last time (${m["lastDate"]}): $it${arrow(s(m, "trend"))}", style = MaterialTheme.typography.bodySmall, color = T.muted) }
                }
                if (rs.size >= 2) {
                    val values = rs.map { num(it, "value") ?: 0.0 }
                    val lo = num(m, "low"); val hi = num(m, "high")
                    val max = (values + listOfNotNull(hi, lo)).max() * 1.15
                    val line = T.muted; val cols = rs.map { labColor(s(it, "status")) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Every report")
                        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                            val slot = size.width / rs.size; val bw = slot * 0.5f
                            rs.forEachIndexed { i, _ ->
                                val h = (values[i] / max).toFloat() * size.height
                                drawRoundRect(cols[i], Offset(i * slot + (slot - bw) / 2, size.height - h), Size(bw, h), CornerRadius(10f, 10f))
                            }
                            listOfNotNull(lo, hi).forEach { v -> val y = (size.height - v / max * size.height).toFloat()
                                drawLine(line, Offset(0f, y), Offset(size.width, y), 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
                        }
                        Row(Modifier.fillMaxWidth()) {
                            rs.forEach { r ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("${r["display"]}", style = MaterialTheme.typography.labelMedium, color = T.text)
                                    Text("${r["label"]}", style = MaterialTheme.typography.labelMedium, color = T.faint)
                                }
                            }
                        }
                        Text("Dashed lines: the lab's range.", style = MaterialTheme.typography.bodySmall, color = T.faint)
                    }
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(T.ink).clickable(role = Role.Button) {
                    dispatchAction(event("lab_explain", mapOf("key" to m["key"], "name" to m["name"])))
                }.padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AutoAwesome, null, tint = T.inkLabel, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text("Explain this result", style = MaterialTheme.typography.labelLarge, color = T.inkLabel)
                }
            }
        }
    }

    // ------------------------------------------------------------------ medicines (laid out on the phone only; see MedSurface)
    /**
     * The user's medicines as printed on their prescriptions: name and strength, the directions, a bar of how much of the
     * last supply is left (worked out in code), the repeat date, and a button to be reminded to order it.
     */
    private object MedicineListC : RecordComponent("MedicineList", "The medicines on the user's prescriptions") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.Medication, title ?: "Your medicines", s(obj(d), "about"), app.nodel.core.ui.Fur.pink)
                rs.forEachIndexed { i, r ->
                    if (i > 0) Hairline()
                    val st = s(r, "status")
                    val col = when (st) { "over" -> T.danger; "soon" -> T.amber; else -> app.nodel.core.ui.Fur.pink }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) {
                        dispatchAction(event("open_note", mapOf("noteId" to r["note"])))
                    }.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Disc(Icons.Outlined.Medication, app.nodel.core.ui.Fur.pink, 40); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${r["name"]} ${r["strength"]}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text(listOfNotNull(s(r, "form")?.replaceFirstChar { it.uppercase() }, s(r, "times")).joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall, color = T.muted)
                            }
                        }
                        s(r, "directions")?.let { Text("“$it”", style = MaterialTheme.typography.bodyLarge) }
                        val days = (r["days"] as? Number)?.toLong(); val supply = (r["supply"] as? Number)?.toLong()
                        if (days != null && supply != null && supply > 0) {
                            val frac = (days.toFloat() / supply).coerceIn(0f, 1f)
                            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(T.fill2)) {
                                Box(Modifier.fillMaxWidth(frac).height(8.dp).clip(RoundedCornerShape(50)).background(col))
                            }
                        }
                        val when_ = when {
                            days == null -> listOfNotNull(s(r, "quantity")?.let { "$it dispensed" }, s(r, "dispensed")?.let { "on $it" }).joinToString(" ").ifBlank { null }
                            // "Repeat due" only when the prescription prints one; otherwise it's when the supply runs out (worked out).
                            s(r, "repeat") == null && days < 0 -> "Ran out about ${s(r, "runsOut")}, ${-days} days ago"
                            s(r, "repeat") == null && days == 0L -> "Runs out about today"
                            s(r, "repeat") == null -> "$days days left. Runs out about ${s(r, "runsOut")}"
                            days < 0 -> "Repeat was due ${s(r, "repeat")}, ${-days} days ago"
                            days == 0L -> "Repeat due today"
                            else -> "$days days left. Repeat due ${s(r, "repeat")}"
                        }
                        when_?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (st == "over" || st == "soon") col.deep() else T.muted) }
                        if (s(r, "remindOn") != null) Text("Remind me to order it on ${r["remindOn"]}",
                            style = MaterialTheme.typography.labelMedium, color = T.text,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(T.fill).clickable(role = Role.Button) {
                                dispatchAction(event("med_remind", mapOf("name" to r["name"], "on" to r["remindOn"])))
                            }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
                Text("Read from your prescriptions in Documents, on this phone. For questions about a medicine, ask your pharmacist or GP.",
                    style = MaterialTheme.typography.bodySmall, color = T.faint)
            }
        }
    }

    // ------------------------------------------------------------------ people
    /**
     * One person as memory knows them, for "Who is Priya?": their name and what they are to the user, then each fact
     * memory holds about them with the user's own words it came from. From the context graph on the phone.
     */
    private object PersonCardC : RecordComponent("PersonCard", "One person: who they are to the user, and what the user said") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val p = obj(d); val n = s(p, "name") ?: return
            val rows = list(d)
            Shell(modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(n, 56); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(n, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        s(p, "subtitle")?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = T.muted) }
                    }
                }
                // Who they are, in the words of the user's notes (Ask's cited search), above the facts memory learned.
                s(p, "summary")?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                if (rows.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionLabel("What you've told Nodel")
                    rows.forEachIndexed { i, r ->
                        if (i > 0) Hairline()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${r["text"]}".replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyLarge)
                            s(r, "quote")?.let { q ->
                                Text("“$q”", style = MaterialTheme.typography.bodyMedium, color = T.muted,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().clip(K.tile).background(T.fill).padding(horizontal = 14.dp, vertical = 10.dp))
                            }
                        }
                    }
                }
                s(p, "more")?.let { Text("…and $it more in Memory", style = MaterialTheme.typography.bodySmall, color = T.muted) }
                Text("From your memory, on this phone. Nothing was sent.", style = MaterialTheme.typography.bodySmall, color = T.faint)
            }
        }
    }

    private object PersonHeaderC : RecordComponent("PersonHeader", "A compact person header") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val p = obj(d); val n = s(p, "name") ?: return
            Row(modifier.fillMaxWidth().shadow(18.dp, K.radius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D)).clip(K.radius).background(T.card)
                .clickable(role = Role.Button) { dispatchAction(event("open_entity", mapOf("entityId" to p["id"]))) }.padding(horizontal = K.pad, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Avatar(n, 44); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(n, style = MaterialTheme.typography.titleMedium)
                    (s(p, "subtitle") ?: s(p, "line"))?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = T.muted) }
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = T.faint)
            }
        }
    }

    private object RelationChipsC : RecordComponent("RelationChips", "Relationships as pills") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.People, title ?: "Relationships", s(obj(d), "about"), T.violet)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rs.forEach { r -> RelChip("${r["label"]}", s(r, "name") ?: "") }
                }
            }
        }
    }

    private object PeopleTableC : RecordComponent("PeopleTable", "A table of people") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.People, title ?: "People in your life", "${rs.size} people", T.violet)
                Column {
                    rs.forEachIndexed { i, r ->
                        if (i > 0) Hairline(56)
                        val nm = s(r, "name") ?: ""
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { dispatchAction(event("open_entity", mapOf("entityId" to r["entity"]))) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(nm, 44); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(nm, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s(r, "relationship") ?: "No relationship noted", style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            s(r, "lastSeen")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = T.faint, maxLines = 1) }
                            Icon(Icons.Outlined.ChevronRight, null, tint = T.faint, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }

    private object PathViewC : RecordComponent("PathView", "How two people are connected") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val st = list(d); val o = obj(d)
            Shell(modifier) {
                Header(Icons.Outlined.Hub, title ?: if (st.size > 1) "${o["from"]} to ${o["to"]}" else "No connection found", if (st.size > 1) "${st.size - 1} ${if (st.size == 2) "step" else "steps"}" else null)
                Column {
                    st.forEachIndexed { i, step ->
                        val nm = "${step["name"]}"
                        if (i > 0) Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(44.dp).fillMaxHeight(), contentAlignment = Alignment.Center) { Box(Modifier.width(2.dp).fillMaxHeight().background(T.fill2)) }
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.padding(vertical = 8.dp)) { Chip(s(step, "edge") ?: "mentioned together", T.link.copy(alpha = 0.10f), T.link.deep()) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(nm, 44); Spacer(Modifier.width(12.dp))
                            Text(nm, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }

    /** Why: the decision, the reason in the user's words, what it led to, and whether it changed (decision trace). */
    private object DecisionCardC : RecordComponent("DecisionCard", "A decision with its reasons and consequences") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val dec = obj(d); val text = s(dec, "text") ?: return
            val replacedBy = list(dec["replacedBy"]); val replaces = list(dec["replaces"])
            Shell(modifier) {
                Header(Icons.Outlined.AltRoute, title ?: "Why you decided", s(dec, "date"), T.violet)
                Text(text, style = MaterialTheme.typography.titleMedium, color = if (replacedBy.isNotEmpty()) T.muted else T.text,
                    textDecoration = if (replacedBy.isNotEmpty()) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                val reasons = listOfNotNull(s(dec, "reason")) + list(dec["because"]).mapNotNull { s(it, "text") }
                if (reasons.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Because, in your words")
                    reasons.forEach { r ->
                        Text(r, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clip(K.tile).background(T.highlight)
                            .clickable(role = Role.Button) { dispatchAction(event("open_note", mapOf("noteId" to dec["note"]))) }.padding(14.dp))
                    }
                }
                list(dec["ledTo"]).takeIf { it.isNotEmpty() }?.let { led ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel("What it led to")
                        led.forEach { r -> DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) }
                    }
                }
                if (replaces.isNotEmpty() || replacedBy.isNotEmpty()) {
                    Hairline()
                    replaces.forEach { r -> DatedRow("${r["date"]}", "Before: ${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }, changed = "replaced by this") }
                    replacedBy.forEach { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionLabel("Later you changed your mind")
                            DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) })
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ memories
    /** A few headline numbers (money: purchases, largest, average) as grey tiles in one card; values wrap, never cut off. */
    private object StatTilesC : RecordComponent("StatTiles", "Headline numbers as tiles") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); if (rs.isEmpty()) return
            Shell(modifier) {
                Header(Icons.Outlined.BarChart, title ?: "In numbers", s(obj(d), "about"), T.link)
                Stats(rs)
            }
        }
    }

    private object FactListC : RecordComponent("FactList", "Dated memories") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.EditNote, title ?: "Memories", s(obj(d), "about"), T.link)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rs.forEach { r -> DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }, changed = s(r, "changed")) }
                }
            }
        }
    }

    /** What happened over a period: one dot per day, that day's memories under it, at most [SHOWN] of them. */
    private object TimelineC : RecordComponent("Timeline", "Dated memories on a timeline") {
        private const val SHOWN = 8
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            val days = rs.take(SHOWN).groupBy { "${it["date"]}" }.entries.toList()
            Shell(modifier) {
                Header(Icons.Outlined.Schedule, title ?: if (rs.isEmpty()) "Nothing recorded" else "What happened", s(obj(d), "about"), T.mint)
                Column {
                    days.forEachIndexed { i, (date, items) ->
                        Row(Modifier.height(IntrinsicSize.Min).fillMaxWidth()) {
                            Box(Modifier.width(22.dp).fillMaxHeight()) {
                                if (i < days.lastIndex) Box(Modifier.padding(top = 14.dp).width(2.dp).fillMaxHeight().align(Alignment.TopCenter).background(T.fill2))
                                Box(Modifier.padding(top = 1.dp).size(14.dp).clip(CircleShape).background(T.mint).align(Alignment.TopCenter).border(3.dp, T.card, CircleShape))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(date, style = MaterialTheme.typography.labelMedium, color = T.mint.deep())
                                items.forEach { r ->
                                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                                        FactText("${r["text"]}", s(r, "changed"))
                                    }
                                }
                            }
                        }
                    }
                    if (rs.size > SHOWN) Text("and ${rs.size - SHOWN} more in your notes", style = MaterialTheme.typography.bodySmall, color = T.muted,
                        modifier = Modifier.padding(start = 34.dp))
                }
            }
        }
    }

    private object QuoteCardC : RecordComponent("QuoteCard", "Your own words as evidence") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.FormatQuote, title ?: "In your words", s(obj(d), "about"), T.amber)
                rs.forEach { r ->
                    Column(Modifier.fillMaxWidth().clip(K.tile).background(T.fill).clickable(role = Role.Button) { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${r["quote"]}", style = MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        s(r, "date")?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = T.muted) }
                    }
                }
            }
        }
    }

    private object PromiseListC : RecordComponent("PromiseList", "Open promises with a remind button") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); val who = s(obj(d), "about")
            Shell(modifier) {
                val kept = (obj(d)["kept"] as? Number)?.toInt() ?: 0
                Header(Icons.Outlined.TaskAlt, title?.takeUnless { it.equals("Things to do", true) } ?: if (who != null && who != "you") "Open with $who" else "Open to-dos",
                    "${rs.size} open" + if (kept > 0) ", $kept kept" else "", T.amber)
                if (rs.isEmpty()) Text("Nothing open. You're clear.", style = MaterialTheme.typography.bodyLarge, color = T.muted)
                Column {
                    rs.forEachIndexed { i, r ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }
                            .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, T.fill2, CircleShape))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${r["text"]}", style = MaterialTheme.typography.bodyLarge)
                                val due = s(r, "due"); val late = r["overdue"] == true
                                Text(when { late -> "Was due $due"; due != null -> "Due $due"; else -> "Noted ${r["date"]}" },
                                    style = MaterialTheme.typography.bodySmall, color = if (late) T.danger else T.muted)
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.size(38.dp).clip(CircleShape).background(T.amber.copy(alpha = 0.14f))
                                .clickable(role = Role.Button, onClickLabel = "Remind me") { dispatchAction(event("remind", mapOf("text" to r["text"], "actionId" to r["actionId"]))) }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.NotificationsNone, "Remind me", tint = T.amber.deep(), modifier = Modifier.size(18.dp))
                            }
                        }
                        if (i < rs.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 36.dp).height(1.dp).background(T.line))
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ money
    private object MoneySummaryC : RecordComponent("MoneySummary", "Spending summary") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val m = obj(d)
            Shell(modifier) {
                Header(Icons.Outlined.AccountBalanceWallet, title ?: "Spending", s(m, "period"), T.mint)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Total", style = MaterialTheme.typography.bodySmall, color = T.muted)
                    Text(s(m, "total") ?: "", style = MaterialTheme.typography.headlineMedium)
                }
                Stats(list(m["stats"]))
                obj(m["byWeek"]).let { Bars(list(it), s(it, "label"), T.mint) }
                if (list(m["purchases"]).isNotEmpty()) { SectionLabel("Purchases"); Purchases(list(m["purchases"])) }
            }
        }
    }

    @Composable
    private fun A2uiComponentScope.Purchases(rs: List<Map<String, Any?>>) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rs.forEach { r ->
                DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                    Text("${r["amount"]}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    private object PurchaseListC : RecordComponent("PurchaseList", "Purchases with amounts") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            Shell(modifier) { Header(Icons.Outlined.Receipt, title ?: "Purchases", "${list(d).size}", T.mint); Purchases(list(d)) }
        }
    }

    private object BarChartC : RecordComponent("BarChart", "A bar chart") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val o = obj(d)
            Shell(modifier) { Header(Icons.Outlined.BarChart, title ?: s(o, "label") ?: "Chart", s(o, "about")); Bars(list(o), null) }
        }
    }

    // ------------------------------------------------------------------ forms
    /** A filled field: label on top, value under it, a blue ring while focused. */
    @Composable
    private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, singleLine: Boolean = true,
                      keyboard: KeyboardType = KeyboardType.Text, prefix: String? = null) {
        var focused by remember { mutableStateOf(false) }
        Column(modifier.fillMaxWidth().clip(K.tile).background(T.fill).border(1.5.dp, if (focused) T.link else Color.Transparent, K.tile)
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (focused) T.link else T.muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                prefix?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium); Spacer(Modifier.width(2.dp)) }
                androidx.compose.foundation.text.BasicTextField(value, onChange, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = T.text, fontWeight = FontWeight.Medium), singleLine = singleLine,
                    minLines = if (singleLine) 1 else 3, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(T.link))
            }
        }
    }

    /** A tappable value box that opens a picker (date or time). */
    @Composable
    private fun PickerBox(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
        Row(modifier.clip(K.tile).background(T.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // No icon: the value needs the room ("10:00 am", "Tue 1 Dec"), and the label says what it is.
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = T.muted)
                Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun WhenPicker(at: LocalDateTime, onChange: (LocalDateTime) -> Unit, withTime: Boolean = true) {
        var pickDate by remember { mutableStateOf(false) }; var pickTime by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickerBox("Date", at.format(DATE_FMT), Modifier.weight(1.15f)) { pickDate = true }
            if (withTime) PickerBox("Time", at.format(TIME_FMT), Modifier.weight(1f)) { pickTime = true }
        }
        if (pickDate) {
            val st = rememberDatePickerState(initialSelectedDateMillis = at.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
            DatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { ms -> onChange(LocalDateTime.of(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate(), at.toLocalTime())) }
                    pickDate = false
                }) { Text("OK") }
            }, dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } }) { DatePicker(st) }
        }
        if (pickTime) {
            val st = rememberTimePickerState(at.hour, at.minute, is24Hour = false)
            AlertDialog(onDismissRequest = { pickTime = false }, title = { Text("Time") }, text = { TimePicker(st) },
                confirmButton = { TextButton(onClick = { onChange(LocalDateTime.of(at.toLocalDate(), LocalTime.of(st.hour, st.minute))); pickTime = false }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } })
        }
    }

    /** Primary form button: an ink pill. Locks after one tap so a double tap can never create the thing twice. */
    @Composable
    private fun Submit(label: String, enabled: Boolean, doneLabel: String = "Done", onClick: () -> Unit) {
        var done by remember { mutableStateOf(false) }
        val active = enabled && !done
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(50))
            .background(when { done -> T.ok.copy(alpha = 0.12f); active -> T.ink; else -> T.fill })
            .clickable(role = Role.Button, enabled = active) { done = true; onClick() }.padding(14.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (done) { Icon(Icons.Outlined.Check, null, tint = T.ok, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
            Text(if (done) doneLabel else label, style = MaterialTheme.typography.titleSmall, color = when { done -> T.ok; active -> T.inkLabel; else -> T.faint })
        }
    }

    @Composable
    private fun FormNote(t: String) = Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.Lock, null, tint = T.faint, modifier = Modifier.padding(top = 1.dp).size(14.dp)); Spacer(Modifier.width(6.dp))
        Text(t, style = MaterialTheme.typography.bodySmall, color = T.muted)
    }

    private fun parseAt(v: Any?, fallback: LocalDateTime) = runCatching { LocalDateTime.parse(v.toString()) }.getOrDefault(fallback)

    private object ReminderFormC : RecordComponent("ReminderForm", "An editable reminder") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var text by remember(f) { mutableStateOf(s(f, "text") ?: "") }
            var at by remember(f) { mutableStateOf(parseAt(f["when"], LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0))) }
            Shell(modifier) {
                Header(Icons.Outlined.NotificationsNone, title ?: "New reminder", s(f, "person"), T.amber)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Remind me to", text, { text = it })
                    WhenPicker(at, { at = it })
                }
                Submit("Set reminder", text.isNotBlank(), "Reminder set") {
                    dispatchAction(event("submit", mapOf("form" to "reminder", "text" to text.trim(), "when" to at.toString(), "actionId" to f["actionId"])))
                }
                FormNote("Saved on this phone. Nothing happens until you tap Set reminder.")
            }
        }
    }

    private object EventFormC : RecordComponent("EventForm", "An editable calendar event") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var name by remember(f) { mutableStateOf(s(f, "title") ?: "") }
            var at by remember(f) { mutableStateOf(parseAt(f["when"], LocalDateTime.now().plusDays(1).withHour(19).withMinute(0).withSecond(0).withNano(0))) }
            var place by remember(f) { mutableStateOf(s(f, "place") ?: "") }
            var who by remember(f) { mutableStateOf(s(f, "invitee") ?: "") }
            Shell(modifier) {
                Header(Icons.Outlined.CalendarMonth, title ?: "New event", null, T.link)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("What", name, { name = it })
                    WhenPicker(at, { at = it })
                    Field("Where", place, { place = it })
                    Field("With", who, { who = it })
                }
                Submit("Add to calendar", name.isNotBlank(), "Opened in your calendar") {
                    dispatchAction(event("submit", mapOf("form" to "event", "title" to name.trim(), "when" to at.toString(), "place" to place.trim(), "with" to who.trim())))
                }
                FormNote("Opens your calendar with this filled in. You save it there; Nodel never sends invites.")
            }
        }
    }

    private object NoteFormC : RecordComponent("NoteForm", "An editable new note") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var text by remember(f) { mutableStateOf(s(f, "text") ?: "") }
            Shell(modifier) {
                Header(Icons.Outlined.EditNote, title ?: "New note", null, T.link)
                Field("Note", text, { text = it }, singleLine = false)
                Submit("Save note", text.isNotBlank(), "Saved") { dispatchAction(event("submit", mapOf("form" to "note", "text" to text.trim()))) }
            }
        }
    }

    private object ExpenseFormC : RecordComponent("ExpenseForm", "An editable expense") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val f = obj(d)
            var amount by remember(f) { mutableStateOf(s(f, "amount") ?: "") }
            var what by remember(f) { mutableStateOf(s(f, "what") ?: "") }
            var at by remember(f) { mutableStateOf(runCatching { LocalDate.parse(s(f, "date")) }.getOrDefault(LocalDate.now()).atTime(12, 0)) }
            Shell(modifier) {
                Header(Icons.Outlined.Receipt, title ?: "Log expense", null, T.mint)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Amount", amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(0.8f), keyboard = KeyboardType.Decimal, prefix = "£")
                        Field("What", what, { what = it }, Modifier.weight(1.2f))
                    }
                    WhenPicker(at, { at = it }, withTime = false)
                }
                Submit("Log expense", amount.toDoubleOrNull() != null && what.isNotBlank(), "Logged") {
                    dispatchAction(event("submit", mapOf("form" to "expense", "amount" to amount, "what" to what.trim(), "date" to at.toLocalDate().toString())))
                }
            }
        }
    }

    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.UK)

    val components: List<A2uiComponent> = listOf(
        ColumnC, HeadingC, PersonCardC, PersonHeaderC, RelationChipsC, PeopleTableC, PathViewC, StatTilesC, FactListC, TimelineC,
        QuoteCardC, PromiseListC, DecisionCardC, DailyBriefC, WeekReviewC, MoneySummaryC, PurchaseListC, BarChartC, ReminderFormC, EventFormC, NoteFormC, ExpenseFormC, HealthTodayC, MealListC, MacrosC, HealthWeekC, WeightTrendC, LabReportC, LabTestC, MedicineListC,
    )

    /** The names a screen may use, e.g. "LabReport". A saved screen that uses any other name can no longer be drawn. */
    val names: Set<String> = components.map { it.name }.toSet()

    fun catalog(): A2uiCatalog = androidx.a2ui.compose.ui.A2uiCatalog(ID, components, emptyList(), null, false)
}

/** Renders A2UI v0.9 messages (JSON strings) with the Nodel catalog; user actions come back through [onEvent]. */
@Composable
fun NodelSurfaceHost(messages: List<String>, onEvent: (A2uiClientEventMessage) -> Unit, modifier: Modifier = Modifier) {
    val processor: A2uiMessageProcessor = remember { A2uiMessageProcessor(listOf(NodelCatalog.catalog()), emptyList()) }
    LaunchedEffect(processor) { withContext(Dispatchers.Default) { processor.collectMessages() } }
    LaunchedEffect(processor) {
        processor.outboundEvents.collect { e -> if (e is A2uiClientEventMessage) onEvent(e) else Log.i("NodelA2ui", "outbound: $e") }
    }
    LaunchedEffect(messages) {
        val parser = A2uiMessageParser()
        messages.forEach { m ->
            runCatching { processor.processMessage(parser.parse(m)) }.onFailure { Log.w("NodelA2ui", "bad A2UI message", it) }
            // Wait for createSurface to land before sending the rest (the engine routes each surface to its own actor).
            Regex("\"createSurface\"\\s*:\\s*\\{\\s*\"surfaceId\"\\s*:\\s*\"([^\"]+)\"").find(m)?.groupValues?.get(1)?.let { sid ->
                kotlinx.coroutines.withTimeoutOrNull(2_000) { processor.activeSurfaces.first { list -> list.any { it.id == sid } } }
            }
        }
    }
    val surfaces by processor.activeSurfaces.collectAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        surfaces.forEach { s ->
            when (val st = observeA2uiComponentState(s)) {
                is A2uiComponentState.Success -> A2uiComponent(st.component, Modifier.fillMaxWidth())
                is A2uiComponentState.Error -> Text("⚠ ${st.exception.message}", color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
        }
    }
}
