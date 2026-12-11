package app.nodel.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.core.data.LedgerItem
import app.nodel.core.ui.Fur
import app.nodel.core.ui.GroupTitle
import app.nodel.core.ui.IconDisc
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.PageHeader
import app.nodel.core.ui.flatCard
import app.nodel.core.ui.pageWash
import app.nodel.core.ui.softCard
import java.text.DateFormat
import java.util.Date

// ====================================================================== Ledger (R10)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(graph: AppGraph, onBack: () -> Unit) {
    val items by graph.db.ledger().observe().collectAsState(initial = emptyList())
    var open by remember { mutableStateOf<LedgerItem?>(null) }
    val sent = items.count { it.status == "sent" }

    val t = LocalTokens.current
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.privacy).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader("What left this phone", "Every request sent off this phone, word for word", onBack = onBack) }
        item {
            Column(Modifier.fillMaxWidth().softCard(t).background(if (sent == 0) t.ok.copy(alpha = 0.08f) else t.link.copy(alpha = 0.08f)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Requests sent off this phone", style = MaterialTheme.typography.labelLarge, color = t.muted)
                Text("$sent", style = MaterialTheme.typography.displaySmall, color = if (sent == 0) t.ok else t.text)
                Text("Nodel's models run on this phone. Anything that does leave it is listed here as it was sent.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        item { GroupTitle("Every request") }
        if (items.isEmpty()) item { Text("Nothing yet. Everything so far was answered on this phone.", style = MaterialTheme.typography.bodyMedium, color = t.muted) }
        else item {
            Column(Modifier.fillMaxWidth().flatCard(t).padding(vertical = 4.dp)) {
                items.take(200).forEachIndexed { i, li ->
                    val (icon, tint) = when (li.status) {
                        "sent" -> Icons.Outlined.Cloud to t.link; "blocked" -> Icons.Outlined.Shield to t.amber
                        "failed" -> Icons.Outlined.CloudOff to t.muted; "on_device" -> Icons.Outlined.Lock to t.ok; else -> Icons.Outlined.Cloud to t.muted
                    }
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = li }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconDisc(icon, tint, 38.dp); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(featureLabel(li.feature), style = MaterialTheme.typography.titleSmall)
                            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(li.at)) + " · ${li.payloadBytes} characters",
                                style = MaterialTheme.typography.bodySmall, color = t.muted)
                        }
                        Text(statusLabel(li.status), style = MaterialTheme.typography.labelMedium, color = if (li.status == "blocked") t.amber else t.muted)
                    }
                    if (i < minOf(items.size, 200) - 1) Box(Modifier.fillMaxWidth().padding(start = 64.dp).height(1.dp).background(t.line))
                }
            }
        }
    }
    open?.let { li ->
        ModalBottomSheet(onDismissRequest = { open = null }, containerColor = LocalTokens.current.canvas) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(featureLabel(li.feature), style = MaterialTheme.typography.headlineSmall)
                Text(statusLabel(li.status).replaceFirstChar { it.uppercase() } + " · " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(li.at)) +
                    (if (li.status == "sent") " · ${li.model}" else ""), style = MaterialTheme.typography.bodySmall, color = LocalTokens.current.muted)
                Text("Checks: " + checksText(li.assertionReportJson),
                    style = MaterialTheme.typography.bodySmall)
                Text(when (li.status) {
                    "sent" -> "Exactly what was sent:"
                    "on_device" -> "Answered on this phone. Nothing was sent."
                    "blocked" -> "Nodel stopped this before it left the phone. Nothing was sent."
                    "download" -> "Nodel asked for this map, and nothing else: none of your notes or places were sent."
                    "failed" -> if (li.payloadText.isNotEmpty()) "Nodel tried to send this, but no answer came back. What was sent:"
                        else "Nodel tried to send this, but no answer came back."
                    else -> "Waiting for an answer. What was sent:"
                }, style = MaterialTheme.typography.labelLarge)
                if (li.payloadText.isNotEmpty()) Text(li.payloadText, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalTokens.current.card).padding(14.dp))
            }
        }
    }
}

private fun featureLabel(f: String) = when (f) {
    "ask" -> "Question about your notes"; "reflect" -> "Reflect"; "web_search" -> "Web search"; "general" -> "General question"
    "deep_look" -> "Deep look"; "genui" -> "Answer layout"; "food_photo" -> "Meal photo"; "food_text" -> "Meal estimate"; "device" -> "Phone command"; "map_download" -> "Map download"; "map_regions" -> "Map regions list"
    else -> f.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
private fun statusLabel(s: String) = when (s) {
    "on_device" -> "stayed on phone"; "sent" -> "sent · redacted"; "blocked" -> "blocked"; "failed" -> "no answer"; "pending" -> "sending"; "download" -> "downloaded"; else -> s
}

// ====================================================================== Consent preview (shared)

/**
 * The leak checks of a ledger entry in words: "all passed (…)" or "12 of 12 parts passed (…)" when every part passed,
 * otherwise the findings as recorded.
 *
 * @param json One report ("[]" when it passed) or one per part of a multi-part request ("[[],[],[]]").
 */
internal fun checksText(json: String): String {
    val passed = "all passed (no names, no contact details, size OK)"
    if (json == "[]") return passed
    val parts = Regex("^\\[(\\[\\],?)+]$").takeIf { it.matches(json.replace(" ", "")) }?.let { json.split("[]").size - 1 }
    return if (parts != null) "$parts of $parts parts passed (no names, no contact details, size OK)" else json
}
