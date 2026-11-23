package app.brain2.ui.a2ui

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Brain2's A2UI catalog (R30, design.md §14.1). The GenUI writer composes screens from these components; each takes
 * one record (`data`, a binding into the dataset the phone gathered) and an optional `title`. Visual language (v3):
 * white cards with 28 dp corners and a soft shadow, a header with a colour disc and a meta chip, grey tiles inside
 * cards (stats, quotes, form fields), solid-colour avatars, calendar date tiles, and black pill buttons.
 * Forms keep their fields locally and send one `submit` event; the app validates and the user confirms.
 */
object Brain2Catalog {
    const val ID = "https://brain2.app/a2ui/catalogs/brain2/v2"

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
        val tile = RoundedCornerShape(18.dp)
        val pad = 20.dp
        val gap = 16.dp
        private val hues = listOf(0xFF4C8EDA, 0xFF8B5CF6, 0xFF10B981, 0xFFF59E0B, 0xFFEC4899, 0xFF06B6D4, 0xFFF97316)
        fun tint(seed: String) = Color(hues[(seed.hashCode() and 0x7fffffff) % hues.size])
    }
    private val T @Composable get() = app.brain2.ui.LocalTokens.current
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
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!meta.isNullOrBlank()) { Spacer(Modifier.width(8.dp)); Chip(meta) }
        }
    }

    /** Small grey chip for meta values (counts, dates). */
    @Composable
    private fun Chip(text: String, bg: Color = T.fill, fg: Color = T.muted) =
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp))

    @Composable private fun Hairline(inset: Int = 0) = Box(Modifier.fillMaxWidth().padding(start = inset.dp).height(1.dp).background(T.line))

    @Composable
    private fun SectionLabel(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, color = T.muted)

    @Composable
    private fun Avatar(name: String, size: Int = 44) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(K.tint(name)), contentAlignment = Alignment.Center) {
            Text(name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), color = Color.White,
                fontWeight = FontWeight.SemiBold, fontSize = (size * 0.38).sp)
        }
    }

    @Composable
    private fun Pill(text: String, color: Color) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 7.dp)) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = color.deep())
        }
    }

    /** A relationship chip: the other person's avatar, then "sister · Rosa". */
    @Composable
    private fun RelChip(label: String, name: String, onClick: (() -> Unit)? = null) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(T.fill).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name.ifBlank { label }, 28); Spacer(Modifier.width(8.dp))
            Text(if (name.isBlank()) label else name, style = MaterialTheme.typography.labelLarge, color = T.text)
            if (name.isNotBlank()) { Spacer(Modifier.width(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium, color = T.muted) }
        }
    }

    /** Headline numbers as grey tiles inside a card: the value big, the label under it. */
    @Composable
    private fun Stats(rs: List<Map<String, Any?>>) {
        if (rs.isEmpty()) return
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rs.take(3).forEach { r ->
                Column(Modifier.weight(1f).clip(K.tile).background(T.fill).padding(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val v = "${r["value"]}"
                    Text(v, style = MaterialTheme.typography.titleMedium.copy(fontSize = when { v.length <= 6 -> 17.sp; v.length <= 8 -> 15.sp; else -> 13.sp }), maxLines = 2)
                    Text("${r["label"]}", style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 2)
                }
            }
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
            Row(Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rs.forEach { r ->
                    Box(Modifier.weight(1f).wrapContentWidth(Alignment.Start, unbounded = true)) {
                        Text("${r["label"] ?: ""}", style = MaterialTheme.typography.labelSmall, color = T.faint, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    /** A fact that a later one replaced: struck through, muted, with a "changed" chip (R25.4: history stays visible). */
    @Composable
    private fun FactText(text: String, changed: String?, modifier: Modifier = Modifier) {
        if (changed == null) { Text(text, style = MaterialTheme.typography.bodyLarge, modifier = modifier); return }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = T.muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
            Chip(changed, T.amber.copy(alpha = 0.14f), T.amber.deep())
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
        Column(Modifier.width(48.dp).clip(RoundedCornerShape(14.dp)).background(T.fill).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (mon != null && day != null) {
                Text(mon.take(3), style = MaterialTheme.typography.labelSmall, color = T.danger)
                Text(day, style = MaterialTheme.typography.titleMedium)
            } else Text(date, style = MaterialTheme.typography.labelSmall, color = T.muted, textAlign = TextAlign.Center)
        }
    }

    @Composable
    private fun DatedRow(date: String, text: String, onClick: (() -> Unit)?, changed: String? = null, trailing: @Composable (() -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 4.dp),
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
            Text(properties[title] ?: "", modifier.padding(top = 8.dp, start = 4.dp), style = MaterialTheme.typography.headlineSmall)
        }
    }

    // ------------------------------------------------------------------ people
    private object PersonCardC : RecordComponent("PersonCard", "Everything about one person") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val p = obj(d); val n = s(p, "name") ?: return
            val rels = list(p["relations"]); val fs = list(p["recent"])
            Shell(modifier) {
                Row(Modifier.fillMaxWidth().clickable { dispatchAction(event("open_entity", mapOf("entityId" to p["id"]))) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(n, 64); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(n, style = MaterialTheme.typography.headlineSmall)
                        s(p, "subtitle")?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = T.muted) }
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = T.faint)
                }
                Stats(list(p["stats"]))
                obj(p["activity"]).let { a -> Bars(list(a), s(a, "label"), K.tint(n)) }
                if (rels.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Relationships")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rels.forEach { r -> RelChip("${r["label"]}", s(r, "name") ?: "") }
                    }
                }
                if (fs.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Recently")
                    fs.take(4).forEach { r -> DatedRow("${r["date"]}", "${r["text"]}", onClick = { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }, changed = s(r, "changed")) }
                }
            }
        }
    }

    private object PersonHeaderC : RecordComponent("PersonHeader", "A compact person header") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val p = obj(d); val n = s(p, "name") ?: return
            Row(modifier.fillMaxWidth().shadow(18.dp, K.radius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D)).clip(K.radius).background(T.card)
                .clickable { dispatchAction(event("open_entity", mapOf("entityId" to p["id"]))) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(n, 48); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(n, style = MaterialTheme.typography.titleMedium)
                    s(p, "subtitle")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = T.muted) }
                }
                list(p["stats"]).lastOrNull()?.let { Chip("${it["value"]}") }
                Spacer(Modifier.width(4.dp))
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
                        Row(Modifier.fillMaxWidth().clickable { dispatchAction(event("open_entity", mapOf("entityId" to r["entity"]))) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(nm, 44); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(nm, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                Header(Icons.Outlined.Hub, title ?: if (st.size > 1) "${o["from"]} to ${o["to"]}" else "No connection found", if (st.size > 1) "${st.size - 1} steps" else null)
                Column {
                    st.forEachIndexed { i, step ->
                        val nm = "${step["name"]}"
                        if (i > 0) Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(48.dp).fillMaxHeight(), contentAlignment = Alignment.Center) { Box(Modifier.width(2.dp).fillMaxHeight().background(T.fill2)) }
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.padding(vertical = 8.dp)) { Chip(s(step, "edge") ?: "mentioned together", T.link.copy(alpha = 0.10f), T.link.deep()) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(nm, 48); Spacer(Modifier.width(12.dp))
                            Text(nm, style = if (i == 0 || i == st.lastIndex) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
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
                Text(text, style = MaterialTheme.typography.titleLarge, color = if (replacedBy.isNotEmpty()) T.muted else T.text,
                    textDecoration = if (replacedBy.isNotEmpty()) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                val reasons = listOfNotNull(s(dec, "reason")) + list(dec["because"]).mapNotNull { s(it, "text") }
                if (reasons.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Because, in your words")
                    reasons.forEach { r ->
                        Text(r, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clip(K.tile).background(T.highlight)
                            .clickable { dispatchAction(event("open_note", mapOf("noteId" to dec["note"]))) }.padding(14.dp))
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

    /** The daily brief: each item a white card with a coloured icon circle, why it's here, and Done / Later pills. */
    private object DailyBriefC : RecordComponent("DailyBrief", "Today's brief") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); val t = app.brain2.ui.LocalTokens.current
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title ?: "Today", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text("${rs.size} ${if (rs.size == 1) "thing" else "things"}", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
                rs.forEach { r ->
                    val kind = s(r, "kind") ?: ""
                    val (icon, tint) = when (kind) {
                        "overdue" -> Icons.Outlined.ErrorOutline to t.danger
                        "today", "soon", "week" -> Icons.Outlined.CalendarMonth to t.amber
                        "changed" -> Icons.Outlined.AltRoute to t.link
                        "fulfilled" -> Icons.Outlined.Check to t.ok
                        "quiet" -> Icons.Outlined.People to t.violet
                        else -> Icons.Outlined.TaskAlt to t.link
                    }
                    Row(Modifier.fillMaxWidth().shadow(18.dp, K.radius, ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
                        .clip(K.radius).background(t.card).clickable {
                            (r["entity"] as? Number)?.let { dispatchAction(event("open_entity", mapOf("entityId" to it))) }
                                ?: dispatchAction(event("open_note", mapOf("noteId" to r["note"])))
                        }.padding(18.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                            Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${r["title"]}", style = MaterialTheme.typography.titleMedium, color = if (kind == "fulfilled") t.muted else t.text,
                                textDecoration = if (kind == "fulfilled") androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                            Text("${r["reason"]}", style = MaterialTheme.typography.bodySmall, color = if (kind == "overdue") t.danger else t.muted)
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (kind == "fulfilled") "Got it" else "Done", style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.ink)
                                        .clickable { dispatchAction(event("brief", mapOf("key" to r["key"], "action" to "done"))) }.padding(horizontal = 18.dp, vertical = 8.dp))
                                if (kind != "fulfilled") Text("Later", style = MaterialTheme.typography.labelLarge, color = t.text,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill)
                                        .clickable { dispatchAction(event("brief", mapOf("key" to r["key"], "action" to "later"))) }.padding(horizontal = 18.dp, vertical = 8.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ memories
    private object StatTilesC : RecordComponent("StatTiles", "Headline numbers as tiles") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d); val tints = listOf(T.link, T.violet, T.mint)
            val icons = listOf(Icons.Outlined.BarChart, Icons.Outlined.People, Icons.Outlined.Schedule)
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                title?.let { Text(it, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rs.take(3).forEachIndexed { i, r ->
                        Column(Modifier.weight(1f).shadow(14.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x14000000), spotColor = Color(0x1A16181D))
                            .clip(RoundedCornerShape(24.dp)).background(T.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Disc(icons[i % 3], tints[i % 3], 34)
                            Text("${r["value"]}", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${r["label"]}", style = MaterialTheme.typography.bodySmall, color = T.muted, maxLines = 2)
                        }
                    }
                }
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

    private object TimelineC : RecordComponent("Timeline", "Dated memories on a timeline") {
        @Composable override fun A2uiComponentScope.Draw(d: Any?, title: String?, modifier: Modifier) {
            val rs = list(d)
            Shell(modifier) {
                Header(Icons.Outlined.Schedule, title ?: if (rs.isEmpty()) "Nothing recorded" else "What happened", s(obj(d), "about"), T.mint)
                Column {
                    rs.forEachIndexed { i, r ->
                        val old = s(r, "changed") != null
                        Row(Modifier.height(IntrinsicSize.Min).fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }) {
                            Box(Modifier.width(22.dp).fillMaxHeight()) {
                                if (i < rs.lastIndex) Box(Modifier.padding(top = 14.dp).width(2.dp).fillMaxHeight().align(Alignment.TopCenter).background(T.fill2))
                                Box(Modifier.padding(top = 3.dp).size(14.dp).clip(CircleShape).background(if (old) T.fill2 else T.mint).align(Alignment.TopCenter)
                                    .border(3.dp, T.card, CircleShape))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${r["date"]}", style = MaterialTheme.typography.labelMedium, color = if (old) T.faint else T.mint.deep())
                                FactText("${r["text"]}", s(r, "changed"))
                            }
                        }
                    }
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
                    Column(Modifier.fillMaxWidth().clip(K.tile).background(T.fill).clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }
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
                val fulfilled = (obj(d)["fulfilled"] as? Number)?.toInt() ?: 0
                Header(Icons.Outlined.TaskAlt, title ?: if (who != null && who != "you") "Open with $who" else "You said you'd",
                    "${rs.size} open" + if (fulfilled > 0) ", $fulfilled done" else "", T.amber)
                if (rs.isEmpty()) Text("Nothing open. You're clear.", style = MaterialTheme.typography.bodyLarge, color = T.muted)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rs.forEach { r ->
                        Row(Modifier.fillMaxWidth().clip(K.tile).background(T.fill).clickable { dispatchAction(event("open_note", mapOf("noteId" to r["note"]))) }
                            .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, T.faint, CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${r["text"]}", style = MaterialTheme.typography.bodyLarge)
                                Text("${r["date"]}", style = MaterialTheme.typography.bodySmall, color = T.muted)
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.size(40.dp).clip(CircleShape).background(T.ink).clickable(onClickLabel = "Remind me") { dispatchAction(event("remind", mapOf("text" to r["text"]))) },
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.NotificationsNone, "Remind me", tint = T.inkLabel, modifier = Modifier.size(18.dp))
                            }
                        }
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
                    Text("Total", style = MaterialTheme.typography.bodyMedium, color = T.muted)
                    Text(s(m, "total") ?: "", style = MaterialTheme.typography.displayMedium)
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
                    Text("${r["amount"]}", style = MaterialTheme.typography.titleMedium)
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
    private fun PickerBox(icon: ImageVector, label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
        Row(modifier.clip(K.tile).background(T.fill).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = T.link, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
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
            PickerBox(Icons.Outlined.CalendarMonth, "Date", at.format(DATE_FMT), Modifier.weight(1.3f)) { pickDate = true }
            if (withTime) PickerBox(Icons.Outlined.Schedule, "Time", at.format(TIME_FMT), Modifier.weight(1f)) { pickTime = true }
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
            .clickable(enabled = active) { done = true; onClick() }.padding(14.dp),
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
                Submit("Set reminder", text.isNotBlank(), "Reminder set") { dispatchAction(event("submit", mapOf("form" to "reminder", "text" to text.trim(), "when" to at.toString()))) }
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
                FormNote("Opens your calendar with this filled in. You save it there; Brain2 never sends invites.")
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
        QuoteCardC, PromiseListC, DecisionCardC, DailyBriefC, MoneySummaryC, PurchaseListC, BarChartC, ReminderFormC, EventFormC, NoteFormC, ExpenseFormC,
    )

    fun catalog(): A2uiCatalog = androidx.a2ui.compose.ui.A2uiCatalog(ID, components, emptyList(), null, false)
}

/** Renders A2UI v0.9 messages (JSON strings) with the Brain2 catalog; user actions come back through [onEvent]. */
@Composable
fun Brain2SurfaceHost(messages: List<String>, onEvent: (A2uiClientEventMessage) -> Unit, modifier: Modifier = Modifier) {
    val processor: A2uiMessageProcessor = remember { A2uiMessageProcessor(listOf(Brain2Catalog.catalog()), emptyList()) }
    LaunchedEffect(processor) { withContext(Dispatchers.Default) { processor.collectMessages() } }
    LaunchedEffect(processor) {
        processor.outboundEvents.collect { e -> if (e is A2uiClientEventMessage) onEvent(e) else Log.i("Brain2A2ui", "outbound: $e") }
    }
    LaunchedEffect(messages) {
        val parser = A2uiMessageParser()
        messages.forEach { m ->
            runCatching { processor.processMessage(parser.parse(m)) }.onFailure { Log.w("Brain2A2ui", "bad A2UI message", it) }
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
