package app.brain2.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.RoundButton

/*
 * The grouped-list language used across Brain2 (Home, You, To-dos, Documents): white rounded groups, rows with a
 * tinted icon disc, a title, one line of live detail and a chevron. Every row opens a page.
 */

/** A page header: back arrow (when the page isn't a tab), a large title, one line of context, and one optional action. */
@Composable
fun PageHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // The same round white back button as every other page (a note, Ask, New note).
        if (onBack != null) { RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            // Short titles get the large display style; longer ones step down a size so they stay on one line where they can.
            Text(title, style = when { title.length <= 12 -> MaterialTheme.typography.displaySmall; title.length <= 18 -> MaterialTheme.typography.headlineMedium
                else -> MaterialTheme.typography.headlineSmall }, maxLines = 2, modifier = Modifier.semantics { heading() })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = t.muted, maxLines = 2) }
        }
        action?.invoke()
    }
}

/** A labelled pill button for a page's one main action ("New note", "Add document"). */
@Composable
fun ActionPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
        .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.inkLabel, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
    }
}

@Composable
fun GroupTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = LocalTokens.current.muted, modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp).semantics { heading() })
}

@Composable
fun ListGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().flatCard(LocalTokens.current).padding(horizontal = 16.dp, vertical = 4.dp), content = content)
}

/** One row: icon disc, title, detail, an optional count badge, and a chevron. */
@Composable
fun ListRow(icon: ImageVector, tint: Color, title: String, detail: String?, onClick: () -> Unit, badge: String? = null, last: Boolean = false,
            detailColor: Color? = null) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = title, onClick = onClick).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 42.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = detailColor ?: t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        badge?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = t.inkLabel,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(t.link).padding(horizontal = 9.dp, vertical = 3.dp))
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.padding(start = 4.dp).size(20.dp))
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(t.line))
}

/** A text field without the box: soft grey, rounded, the placeholder in faint text, an optional unit after it. */
@Composable
fun SoftField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, unit: String? = null,
              keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text, singleLine: Boolean = true,
              minLines: Int = 1, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge, onCard: Boolean = false,
              autoFocus: Boolean = false) {
    val t = LocalTokens.current
    // A sheet whose only job is this field opens with the keyboard up (after the sheet has slid in, or focus is lost).
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val ime = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    if (autoFocus) androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(300); runCatching { focus.requestFocus(); ime?.show() } }
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(if (onCard) t.fill else t.card).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = style, color = t.faint, maxLines = if (singleLine) 1 else 4)
            androidx.compose.foundation.text.BasicTextField(value, onChange, textStyle = style.copy(color = t.text), singleLine = singleLine,
                minLines = if (singleLine) 1 else minLines, cursorBrush = androidx.compose.ui.graphics.SolidColor(t.link),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboard), modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
        unit?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.padding(start = 6.dp)) }
    }
}

/** A sub-page's top: a round back button, the title, and one action on the right (Keep, Save). */
@Composable
fun SubpageBar(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        action?.invoke()
    }
}

/** The page's one main action as an ink pill; greyed out until it can be used. */
@Composable
fun InkPill(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) t.inkLabel else t.muted,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (enabled) t.ink else t.fill2).clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp))
}

/** One of a few choices as a soft pill; the chosen one is ink. */
@Composable
fun ChoicePill(label: String, on: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) t.ink else t.card).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

/**
 * Editing one piece of text (a note, a to-do) in a sheet from the bottom: the title, a note on what happens, the text on
 * a soft field, then the main action as an ink pill and an optional quieter one (Delete) on the left.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(title: String, initial: String, saveLabel: String, onDismiss: () -> Unit,
              note: String? = null, minLines: Int = 3, danger: Pair<String, () -> Unit>? = null, onSave: (String) -> Unit) {
    val t = LocalTokens.current
    var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(initial) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = t.canvas,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp))
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(start = 4.dp)) }
            SoftField(text, { text = it }, "", Modifier.fillMaxWidth().heightIn(max = 320.dp), singleLine = false, minLines = minLines,
                style = WordsStyle.copy(fontSize = 17.sp, lineHeight = 25.sp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                danger?.let { (label, act) ->
                    Text(label, style = MaterialTheme.typography.labelLarge, color = t.danger,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = act).padding(horizontal = 14.dp, vertical = 11.dp))
                }
                Spacer(Modifier.weight(1f))
                Text("Cancel", style = MaterialTheme.typography.labelLarge, color = t.text,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onDismiss).padding(horizontal = 14.dp, vertical = 11.dp))
                Spacer(Modifier.width(6.dp))
                InkPill(saveLabel, enabled = text.isNotBlank()) { onSave(text.trim()) }
            }
        }
    }
}


/**
 * A short message with one way back ("Moved to trash" · Undo), floating at the bottom of the page for a few seconds.
 * Read out by the screen reader when it appears.
 */
@Composable
fun UndoBar(message: String, modifier: Modifier = Modifier, onUndo: () -> Unit) {
    val t = LocalTokens.current
    Row(modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(t.ink)
        .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }.padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = t.inkLabel, modifier = Modifier.weight(1f))
        Text("Undo", style = MaterialTheme.typography.labelLarge, color = t.inkLabel,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f)).clickable(role = Role.Button, onClickLabel = "Undo", onClick = onUndo)
                .padding(horizontal = 18.dp, vertical = 12.dp))
    }
}
