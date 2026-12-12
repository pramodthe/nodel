package app.nodel.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.chat.Conversation
import app.nodel.core.ui.LocalTokens
import app.nodel.memory.AnswerMemory
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * You → Answers you marked: the answers the user gave a thumbs up or down (or "That's wrong", "That's right"), newest
 * first, each with Forget, so what Nodel learned from them can be seen and taken back ([AnswerMemory]).
 */
@Composable
internal fun VerdictsDialog(graph: AppGraph, onDismiss: () -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    var verdicts by remember { mutableStateOf<List<AnswerMemory.Verdict>?>(null) }
    LaunchedEffect(Unit) { verdicts = graph.answers.all() }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Answers you marked") },
        text = {
            LazyColumn(Modifier.heightIn(max = 540.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("When you ask something like one of these again, Nodel doesn't give an answer you marked wrong as it was: it " +
                        "looks in your notes again, leaving out where that answer came from. An answer you marked right says so. " +
                        "Kept in your memory graph on this phone.", style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
                val list = verdicts
                when {
                    list == null -> item { Text("Loading…", style = MaterialTheme.typography.bodyMedium, color = t.muted) }
                    list.isEmpty() -> item {
                        Text("None yet. Tap the thumbs under an answer in Ask, or say \"That's wrong\" right after one.", style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> items(list, key = { it.id }) { v ->
                        Row(verticalAlignment = Alignment.Top) {
                            val wrong = v.verdict == "down"
                            Icon(if (wrong) Icons.Outlined.ThumbDown else Icons.Outlined.ThumbUp, if (wrong) "Marked wrong" else "Marked right",
                                tint = if (wrong) t.danger else t.ok, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(v.question, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(v.answer.replace(Regex("\\s*\\[\\d+(?:,\\s*\\d+)*]"), ""), style = MaterialTheme.typography.bodySmall, color = t.muted,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text((if (wrong) "Marked wrong" else "Marked right") + (v.on?.let { " · " + it.format(DAY) }.orEmpty()),
                                    style = MaterialTheme.typography.labelSmall, color = t.faint)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("Forget", style = MaterialTheme.typography.labelMedium, color = t.text,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(t.card).clickable(role = Role.Button) {
                                    scope.launch {
                                        if (graph.answers.forget(v.id)) {
                                            verdicts = verdicts?.filterNot { it.id == v.id }
                                            // The thumbs under that answer in Ask, if it's still there.
                                            Conversation.turns.filter { it.answerTrace == v.id }.forEach { it.feedback = null; it.answerTrace = null }
                                        }
                                    }
                                }.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                }
            }
        },
    )
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
