package app.brain2.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.core.data.Note
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.softCard
import app.brain2.home.Mascot
import app.brain2.home.TellChip
import app.brain2.memory.FactWords
import kotlinx.coroutines.launch

@Composable
fun SavedCard(s: SavedTurn, graph: AppGraph, onOpenNote: (Long) -> Unit, onAskInstead: (() -> Unit)?, onAsk: (String) -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    // What long-term memory learned from it; extraction runs in the background, so look again while it is waiting.
    val learned by produceState(app.brain2.memory.NoteMemory.ForNote(emptyList(), app.brain2.memory.NoteMemory.NONE, null, false), s.noteId) {
        repeat(25) {
            value = runCatching { graph.noteMemory.forNote(s.noteId) }.getOrDefault(value)
            if (value.state == app.brain2.memory.NoteMemory.DONE || value.state == app.brain2.memory.NoteMemory.FAILED) return@produceState
            kotlinx.coroutines.delay(3_000)
        }
    }
    val facts = learned.facts
    val note by remember(s.noteId) { graph.db.notes().observe(s.noteId) }.collectAsState(initial = null)
    val doc by remember(s.noteId) { graph.db.docs().observe(s.noteId) }.collectAsState(initial = null)
    val working = (note != null && note?.status != Note.Status.PROCESSED && note?.status != Note.Status.FAILED) ||
        learned.state == app.brain2.memory.NoteMemory.WAITING || learned.state == app.brain2.memory.NoteMemory.NONE
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(if (s.undone) t.fill else t.ok), contentAlignment = Alignment.Center) {
                    Icon(if (s.undone) Icons.AutoMirrored.Outlined.Undo else Icons.Outlined.Check, null, tint = if (s.undone) t.muted else t.inkLabel, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(when {
                    s.undone -> "Removed"
                    doc != null -> "Brain2 your ${doc!!.type.takeUnless { it == "other" || it == "photo" } ?: "photo"}"
                    s.photoPath != null -> "Brain2 your photo"
                    s.reading -> "Brain2 your document"
                    else -> "Brain2 it"
                }, style = MaterialTheme.typography.titleSmall)
            }
            if (s.photoPath == null && s.text.isNotBlank()) Text("“${s.text}”", style = MaterialTheme.typography.bodyLarge)
            when {
                s.undone -> Text("Nothing was kept.", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                doc != null -> doc!!.let { d ->
                    Text(listOfNotNull(d.title, d.merchant?.takeIf { !d.title.contains(it, ignoreCase = true) }, d.total).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    d.appointmentAt?.let { at ->
                        Text("Mentions ${d.appointmentWhat ?: "an appointment"}, ${at.replace('T', ' ').take(16)}", style = MaterialTheme.typography.bodySmall, color = t.link)
                    }
                }
                facts.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // What memory took from it, in plain words.
                    Text("What Brain2 learned", style = MaterialTheme.typography.labelMedium, color = t.muted)
                    facts.filterNot { it.ended }.take(4).forEach { f ->
                        Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(t.link)); Spacer(Modifier.width(8.dp))
                            Text(FactWords.plain(f.triple), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                working || note == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                    Text(if (s.reading) "Reading it on this phone…" else "Organising it on this phone…", style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
                else -> Text("Saved in your notes.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            if (!s.undone) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TellChip(Icons.Outlined.OpenInNew, "Open") { onOpenNote(s.noteId) }
                TellChip(Icons.AutoMirrored.Outlined.Undo, "Undo") { scope.launch { graph.notes.discard(s.noteId); s.undone = true } }
                onAskInstead?.let { TellChip(Icons.Outlined.Search, "I was asking") { scope.launch { graph.notes.discard(s.noteId); s.undone = true; it() } } }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.PhoneAndroid, null, tint = t.faint, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(6.dp))
                Text(s.sortedBy ?: when {
                    learned.onPhoneOnly || learned.model == null -> "Brain2 on this phone."
                    else -> "Brain2 on this phone. Organised by ${learned.model}, with names hidden."
                }, style = MaterialTheme.typography.labelSmall, color = t.faint)
            }
        }
    }
}

/** Qwen couldn't look at the photo: two plain choices. */
@Composable
fun PhotoChoiceCard(c: PhotoChoice, onMeal: () -> Unit, onKeep: () -> Unit) {
    val t = LocalTokens.current
    if (c.picked) return
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("What is this photo?", style = MaterialTheme.typography.bodyLarge)
            Text("The model on this phone couldn't look just now.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TellChip(Icons.Outlined.Restaurant, "A meal: count the calories") { c.picked = true; onMeal() }
                TellChip(Icons.Outlined.Check, "Something to keep") { c.picked = true; onKeep() }
            }
        }
    }
}
