package app.nodel.places

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.nodel.AppGraph
import app.nodel.core.data.Place
import app.nodel.core.ui.LocalTokens
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * You → Places: place reminders on or off (asking for the location all the time), the places Nodel knows where they
 * are, and "I'm here" to save where the user stands as one of the places memory knows.
 */
@Composable
fun PlacesDialog(graph: AppGraph, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    val places by graph.db.places().observe().collectAsState(initial = emptyList())
    // On only when Nodel is really watching: turned on, and allowed the location all the time.
    var on by remember { mutableStateOf(PlaceFences.on(ctx) && PlaceFences.permitted(ctx)) }
    var picking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(
        if (PlaceFences.on(ctx) && !PlaceFences.permitted(ctx)) "Not watching your places: Nodel needs your location \"all the time\". Turn the switch on to allow it." else null) }
    // The location all the time is asked for after the precise location (Android asks for them one after the other).
    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scope.launch { PlaceFences.setOn(ctx, granted); on = granted
            status = if (granted) null else "Place reminders need the location \"all the time\": allow it in Android's settings for Nodel." }
    }
    val fine = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else status = "Place reminders need your precise location."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Places") },
        text = {
            // Scrolls: with a few places and the map's section it's taller than the screen.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Remind me at my places", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = on, onCheckedChange = { want ->
                        if (!want) scope.launch { PlaceFences.setOn(ctx, false); on = false }
                        else if (PlaceFences.permitted(ctx)) scope.launch { PlaceFences.setOn(ctx, true); on = true }
                        else fine.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    })
                }
                Text("When you arrive at one of these, Nodel says what's due there: a prescription to collect, an appointment, a " +
                    "to-do that names it. Where they are is learned on this phone, from where you stood; nothing is looked up online.",
                    style = MaterialTheme.typography.bodySmall, color = t.muted)
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = t.danger) }
                if (places.isEmpty()) Text("No places yet. Stand at one and tap I'm here.", style = MaterialTheme.typography.bodyMedium)
                places.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium)
                            Text(learned(p), style = MaterialTheme.typography.bodySmall, color = t.muted)
                        }
                        TextButton(onClick = { scope.launch { graph.db.places().delete(p.id); PlaceFences.sync(ctx) } }) { Text("Remove") }
                    }
                }
                TextButton(onClick = {
                    if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) picking = true
                    else fine.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }) { Text("I'm here…") }
                MapSection(graph)
            }
        },
    )
    if (picking) PlacePicker(graph, onPick = { name ->
        picking = false
        scope.launch {
            status = "Finding where you are…"
            status = here(ctx)?.let { (lat, lon) ->
                graph.db.places().put(Place(name = name, lat = lat, lon = lon, source = "here", createdAt = System.currentTimeMillis()))
                PlaceFences.sync(ctx)
                // A place somewhere new grows the map, when maps for places are on.
                graph.scope.launch { runCatching { graph.maps.growToPlaces() } }
                null
            } ?: "Couldn't find where you are: is the location on?"
        }
    }, onDismiss = { picking = false })
}

// "Learned here, Fri 11 Dec" or "Maya's demo place".
private fun learned(p: Place): String {
    val day = Instant.ofEpochMilli(p.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
    return if (p.source == "demo") "A demo place (synthetic location)" else "Learned where you stood, $day"
}

/** Where the user is now, from the phone's location; null when it can't be found. */
@SuppressLint("MissingPermission")
suspend fun here(context: Context): Pair<Double, Double>? = withContext(Dispatchers.IO) {
    runCatching {
        val token = CancellationTokenSource()
        Tasks.await(LocationServices.getFusedLocationProviderClient(context).getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, token.token),
            30, java.util.concurrent.TimeUnit.SECONDS)?.let { it.latitude to it.longitude }
    }.getOrNull()
}

/** Which place the user is at: the shops, pharmacies, surgeries and other places memory knows, to search. */
@Composable
private fun PlacePicker(graph: AppGraph, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { names = runCatching { known(graph) }.getOrDefault(emptyList()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Where are you?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search your places") }, modifier = Modifier.fillMaxWidth())
                val shown = names.filter { query.isBlank() || it.contains(query.trim(), ignoreCase = true) }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown) { n -> Text(n, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable { onPick(n) }.padding(vertical = 10.dp)) }
                }
            }
        },
    )
}

/** The places memory knows by name: its organisations and places (not addresses or towns), and the pharmacies on prescriptions. */
suspend fun known(graph: AppGraph): List<String> {
    val fromMemory = graph.memory.use { m ->
        m.client.db.runRaw("""
            MATCH (e:Entity {user_id: ${'$'}u}) WHERE e.type IN ['ORGANIZATION', 'LOCATION'] AND NOT (e)-[:MERGED_INTO]->()
            RETURN e.name AS name
        """.trimIndent(), mapOf("u" to app.nodel.memory.NodelMemory.USER))
    }.mapNotNull { it["name"] as? String }.filter { n -> n.length > 2 && n.none { it.isDigit() } }
    val pharmacies = runCatching { graph.medicines.current().mapNotNull { it.pharmacy } }.getOrDefault(emptyList())
    return (pharmacies + fromMemory).map { it.trim() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
}

/**
 * The map of the user's places: the switch that lets Nodel download it by itself, what it covers, and Delete.
 */
@Composable
private fun MapSection(graph: AppGraph) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    var auto by remember { mutableStateOf(graph.maps.auto) }
    var refresh by remember { mutableStateOf(0) }
    val status by produceState("…", refresh) { value = runCatching { graph.maps.status() }.getOrDefault("No map yet.") }
    Text("Map of my places", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Download maps for my places", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = auto, onCheckedChange = { want ->
            graph.maps.auto = want; auto = want
            if (want) scope.launch { runCatching { graph.maps.growToPlaces() }; refresh++ }
        })
    }
    Text("On Wi-Fi, while Nodel is open, Nodel downloads OpenStreetMap's map of the region each of your places is in and " +
        "keeps the streets, addresses and places around them on this phone. The download asks for the region, never your " +
        "places, and is listed in What left this phone.", style = MaterialTheme.typography.bodySmall, color = t.muted)
    Text(status, style = MaterialTheme.typography.bodySmall)
    if (status != "No map yet." && status != "…") TextButton(onClick = { scope.launch { graph.maps.delete(); refresh++ } }) { Text("Delete the map") }
}
