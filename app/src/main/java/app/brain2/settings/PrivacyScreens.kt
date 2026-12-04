package app.brain2.settings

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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.brain2.AppGraph
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.leakedChars
import app.brain2.core.ui.Fur
import app.brain2.core.ui.GroupTitle
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.PageHeader
import app.brain2.core.ui.flatCard
import app.brain2.core.ui.pageWash
import app.brain2.core.ui.softCard
import java.text.DateFormat
import java.util.Date

// ====================================================================== Ledger (R10)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(graph: AppGraph, onBack: () -> Unit) {
    val items by graph.db.ledger().observe().collectAsState(initial = emptyList())
    val extractions by graph.db.ledger().observeOnDeviceExtractions().collectAsState(initial = 0)
    val leaked by produceState(0, items) {
        // Identifying names only: a later-learned "Thing" like "sofa" or "£950" is not a leak of who or where.
        val aliases = runCatching { graph.cloudScope() }.getOrDefault(emptyList()).filter { it.type in app.brain2.core.privacy.IDENTIFYING_TYPES }.flatMap { it.aliases }
        // Every payload ever sent, checked against every name: seconds of work, never on the main thread (it froze the
        // screen into an "app not responding" with a few hundred payloads).
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val parts = app.brain2.core.privacy.Redactor.nameParts(aliases)
            items.filter { it.status == "sent" }.sumOf { leakedChars(it.payloadText, aliases, parts) }
        }
    }
    var open by remember { mutableStateOf<LedgerItem?>(null) }
    val onDevice = extractions + items.count { it.status == "on_device" }
    val sent = items.count { it.status == "sent" }
    val blocked = items.count { it.status == "blocked" }

    val t = LocalTokens.current
    LazyColumn(Modifier.fillMaxSize().pageWash(t, Fur.privacy).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader("What left this phone", "Every request that could have reached the cloud", onBack = onBack) }
        // The one number that matters, raised: names or contact details that left the phone without being hidden.
        item {
            val clean = leaked == 0
            Column(Modifier.fillMaxWidth().softCard(t).background(if (clean) t.ok.copy(alpha = 0.08f) else t.amber.copy(alpha = 0.10f)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Names and contact details sent without hiding", style = MaterialTheme.typography.labelLarge, color = t.muted)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$leaked", style = MaterialTheme.typography.displaySmall, color = if (clean) t.ok else t.text)
                    Text(if (leaked == 1) "  character" else "  characters", style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(bottom = 5.dp))
                }
                Text("Checked again over everything ever sent, against every name Brain2 knows today (people, places, organisations, health items) and against phone numbers, emails, addresses and card or ID numbers.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Stat("answered on this phone", "$onDevice", Icons.Outlined.Lock, t.ok, Modifier.weight(1f))
                Stat("sent, names hidden", "$sent", Icons.Outlined.Cloud, t.link, Modifier.weight(1f))
                Stat("stopped by Brain2", "$blocked", Icons.Outlined.Shield, t.amber, Modifier.weight(1f))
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
                    "blocked" -> "Brain2 stopped this before it left the phone. Nothing was sent."
                    "failed" -> if (li.payloadText.isNotEmpty()) "Brain2 tried to send this, but no answer came back (the cloud may have refused it). What was sent:"
                        else "Brain2 tried to send this, but no answer came back."
                    else -> "Waiting for an answer. What was sent:"
                }, style = MaterialTheme.typography.labelLarge)
                if (li.payloadText.isNotEmpty()) Text(li.payloadText, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalTokens.current.card).padding(14.dp))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val t = LocalTokens.current
    Column(modifier.flatCard(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = t.muted, maxLines = 2)
    }
}

private fun featureLabel(f: String) = when (f) {
    "ask" -> "Question about your notes"; "reflect" -> "Reflect"; "web_search" -> "Web search"; "general" -> "General question"
    "deep_look" -> "Deep look"; "genui" -> "Answer layout"; "food_photo" -> "Meal photo"; "food_text" -> "Meal estimate"; "device" -> "Phone command"
    else -> f.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
private fun statusLabel(s: String) = when (s) {
    "on_device" -> "stayed on phone"; "sent" -> "sent · redacted"; "blocked" -> "blocked"; "failed" -> "no answer"; "pending" -> "sending"; else -> s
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
