package app.brain2.health.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.brain2.AppGraph
import app.brain2.chat.HealthTurn
import app.brain2.core.data.FoodEntry
import app.brain2.core.data.HealthProfile
import app.brain2.core.ui.Fur
import app.brain2.core.ui.IconDisc
import app.brain2.core.ui.LocalTokens
import app.brain2.core.ui.SoftField
import app.brain2.core.ui.SubpageBar
import app.brain2.core.ui.flatCard
import app.brain2.core.ui.pageWash
import app.brain2.core.ui.softCard
import app.brain2.health.FoodCheck
import app.brain2.health.Health
import app.brain2.health.HealthAnswers.n
import app.brain2.health.HealthMath
import app.brain2.home.MOVE_GOAL_KCAL
import app.brain2.home.Mascot
import java.io.File
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Health (task 54): today's energy, meals (from a photo or words), movement, weight, and the profile and goals. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(graph: AppGraph, onBack: (() -> Unit)?, onLedger: () -> Unit, startWith: String? = null, onAsk: (String) -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val health = graph.health
    val today = remember { LocalDate.now() }
    val profile by graph.db.health().observeProfile().collectAsState(initial = null)
    val meals by graph.db.health().observeFoodOn(today.toString()).collectAsState(initial = emptyList())
    val activity by graph.db.health().observeActivity(today.toString()).collectAsState(initial = null)
    val weekFood by graph.db.health().observeFoodBetween(today.minusDays(6).toString(), today.toString()).collectAsState(initial = emptyList())
    val weekAct by graph.db.health().observeActivityBetween(today.minusDays(6).toString(), today.toString()).collectAsState(initial = emptyList())
    val weights by graph.db.health().observeWeights().collectAsState(initial = emptyList())
    val day = HealthMath.day(today, profile, meals, activity)
    val week = (0..6).map { today.minusDays(6L - it) }.map { d ->
        HealthMath.day(d, profile, weekFood.filter { it.day == d.toString() }, weekAct.firstOrNull { it.day == d.toString() })
    }

    var working by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<Health.Outcome?>(null) }
    var editProfile by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var hcGranted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var refreshKey by remember { mutableIntStateOf(0) }

    fun analyze(file: File) {
        working = "Looking at your meal"; outcome = null
        scope.launch { outcome = health.analyzePhoto(file); working = null }
    }
    var pending by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending; if (ok && f != null) analyze(f) else f?.delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { analyze(health.importPhoto(uri)) }
    }
    fun snap() { val f = health.newPhotoFile(); pending = f; camera.launch(FileProvider.getUriForFile(ctx, "app.brain2.files", f)) }
    val hcLauncher = rememberLauncherForActivityResult(androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()) {
        hcGranted = it; refreshKey++
    }
    val stepLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refreshKey++ }

    LaunchedEffect(refreshKey) {
        hcGranted = health.activity.granted()
        withContext(Dispatchers.IO) { runCatching { health.activity.refresh(today) } }
    }
    LaunchedEffect(startWith) { when (startWith) { "camera" -> snap(); "gallery" -> picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)); "type" -> typing = true } }

    // Which page of Health is open: null is the summary; otherwise a measure ("eaten", "steps", "move", "nutrition",
    // "weight", "labs") or one blood test ("lab:tsh").
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = open != null) { open = if (open?.startsWith("lab:") == true) "labs" else null }
    val labs by produceState(emptyList<app.brain2.health.LabReports.Report>()) { value = runCatching { graph.labs.all() }.getOrDefault(emptyList()) }
    val meds by produceState(emptyList<app.brain2.health.Medicines.Current>()) { value = runCatching { graph.medicines.current() }.getOrDefault(emptyList()) }
    var explanation by remember { mutableStateOf<Pair<String, String>?>(null) }   // test key → text
    var explaining by remember { mutableStateOf(false) }
    fun explain(key: String) {
        if (explaining) return
        explaining = true
        scope.launch {
            val text = app.brain2.genui.LabSurface.explainPrompt(labs, key)?.let { p ->
                runCatching { app.brain2.agent.tasks.TextTask.clean(graph.ai.onDeviceText(p).value) }.getOrNull()?.takeIf { it.isNotBlank() }
            }
            explanation = key to (text ?: app.brain2.genui.LabSurface.plainFacts(labs, key).orEmpty())
            explaining = false
        }
    }

    // Log a meal: the same card on the summary and on Calories eaten.
    val logMeal: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().flatCard(t).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text("Log a meal", style = MaterialTheme.typography.titleMedium)
                Text("With your own cloud key, a photo goes to the cloud model to estimate it; nothing else leaves the phone.", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.PhotoCamera, "Snap it", Modifier.weight(1f)) { snap() }
                ActionTile(Icons.Outlined.PhotoLibrary, "Choose", Modifier.weight(1f)) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                ActionTile(Icons.Outlined.TextFields, "Type it", Modifier.weight(1f)) { typing = true }
            }
            working?.let { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                    Text("$w…", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
            }
            when (val o = outcome) {
                is Health.Outcome.Ready -> FoodDraftCard(o.draft, day, onLog = { meal, portion, title ->
                    scope.launch { health.save(o.draft, meal, portion, title = title); outcome = null }
                }, onDiscard = { scope.launch { health.discard(o.draft); outcome = null } }, onLedger = onLedger)
                is Health.Outcome.NotFood -> Notice("That doesn't look like food, so nothing was logged.") {
                    o.photoPath?.let { File(it).delete() }; outcome = null
                }
                is Health.Outcome.Failed -> Notice(o.reason) { outcome = null }
                null -> {}
            }
        }
    }

    Column(Modifier.fillMaxSize().pageWash(t, Fur.health).statusBarsPadding().verticalScroll(rememberScrollState(), enabled = true)
        .padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (val page = open) {
            null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    onBack?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }
                    Column(Modifier.weight(1f)) {
                        Text("Health", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
                        Text("Brain2 on this phone. Only meal photos go to the cloud, and only with your own key.", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                }
                TodayRings(day, HealthMath.missingHint(profile)) { editProfile = true }
                logMeal()
                HealthTiles(day, week, weights.take(14).reversed().map { it.kg }, weights.firstOrNull()?.kg ?: profile?.weightKg, profile?.targetWeightKg, labs, meds) { open = it }
                ProfileCard(profile) { editProfile = true }
                Text("Estimates for everyday tracking, not medical advice. Photo estimates can be 20–40% off; the range shows how sure Brain2 is.",
                    style = MaterialTheme.typography.bodySmall, color = t.faint, modifier = Modifier.padding(horizontal = 4.dp).navigationBarsPadding())
            }
            "eaten" -> {
                SubpageBar("Calories eaten", onBack = { open = null })
                val logged = week.filter { it.eaten > 0 }
                MetricWeek("Last 7 days", HealthColors.eaten(), week, week.map { it.eaten.toDouble() }, day.target?.toDouble(), "kcal",
                    listOf(n(day.eaten) to "kcal today", (if (logged.isEmpty()) "–" else n(logged.sumOf { it.eaten } / logged.size)) to "a day, average",
                        "${logged.size} of 7" to "days logged"),
                    (if (day.eaten > 0) "Today somewhere between ${n(day.eatenLow)} and ${n(day.eatenHigh)} kcal. " else "") + "The average counts only days with food logged.",
                    goalWord = "target")
                logMeal()
                if (meals.isNotEmpty()) Column(Modifier.fillMaxWidth().flatCard(t).padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Text("Today's meals", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                    meals.forEachIndexed { i, m -> MealRow(m, last = i == meals.lastIndex) { scope.launch { health.deleteFood(m.id) } } }
                }
            }
            "steps" -> {
                SubpageBar("Steps", onBack = { open = null })
                MetricWeek("Last 7 days", HealthColors.steps(), week, week.map { it.steps.toDouble() }, day.stepGoal.toDouble(), "step",
                    listOf(n(day.steps) to "steps today", n(week.sumOf { it.steps } / 7) to "a day this week", "${week.count { it.steps >= it.stepGoal }} of 7" to "days at your goal"),
                    if (activity?.source == "step_counter") "Steps from this phone's step counter." else "Steps from Health Connect, read on this phone.")
                MovementCard(day, activity?.source, hcGranted.isNotEmpty(), health.activity.healthConnectAvailable(),
                    health.activity.stepCounterAvailable() && !health.activity.stepPermission(),
                    onConnect = { hcLauncher.launch(health.activity.permissions) },
                    onSteps = { stepLauncher.launch(android.Manifest.permission.ACTIVITY_RECOGNITION) })
            }
            "move" -> {
                SubpageBar("Movement", onBack = { open = null })
                MetricWeek("Last 7 days", HealthColors.moving(), week, week.map { it.active.toDouble() }, MOVE_GOAL_KCAL.toDouble(), "kcal",
                    listOf(n(day.active) to "kcal today", n(week.sumOf { it.active } / 7) to "a day this week", (day.burned?.let { n(it) } ?: "–") to "burned today, with resting"),
                    day.resting?.let { "Burned = resting energy ${n(it)} + movement ${n(day.active)}." } ?: "Add your height, weight and age in Your targets to include resting energy.")
            }
            "nutrition", "weight", "labs", "meds" -> {
                SubpageBar(when (page) { "nutrition" -> "Nutrition"; "weight" -> "Weight"; "meds" -> "Medicines"; else -> "Blood tests" }, onBack = { open = null })
                val screens by produceState(emptyList<List<String>>(), page, weights.size, labs) {
                    value = when (page) {
                        // Nothing logged yet today: the latest day that has meals, labelled with its day.
                        "nutrition" -> (if (meals.isNotEmpty()) today else app.brain2.genui.HealthSurface.lastDayWithMeals(graph, today) ?: today).let { d ->
                            listOf(app.brain2.genui.HealthSurface.messages(graph, "Macros", d, today), app.brain2.genui.HealthSurface.messages(graph, "MealList", d, today))
                        }
                        "weight" -> listOf(app.brain2.genui.HealthSurface.messages(graph, "WeightTrend", today))
                        "meds" -> listOfNotNull(app.brain2.genui.MedSurface.messages(meds))
                        else -> listOfNotNull(app.brain2.genui.LabSurface.reportMessages(labs))
                    }
                }
                screens.forEach { msgs ->
                    androidx.compose.runtime.key(msgs) {
                        app.brain2.genui.Brain2SurfaceHost(msgs, onEvent = { e ->
                            val c = e.context
                            when (e.type) {
                                "lab_test" -> (c["key"] as? String)?.let { open = "lab:$it" }
                                // Brain2's own reminder, with Confirm, in the assistant: a week before the repeat is due.
                                "med_remind" -> (c["name"] as? String)?.let { n -> onAsk("Remind me to order my $n repeat on ${c["on"]}") }
                                "open_note" -> {}
                            }
                        })
                    }
                }
                if (page == "weight") WeightCard(weights.take(14).reversed().map { it.kg }, weights.firstOrNull()?.kg ?: profile?.weightKg, profile?.targetWeightKg, inputOnly = true) { kg ->
                    scope.launch { health.logWeight(kg) }
                }
                if (page == "labs") Text("From your lab reports in Documents, read on this phone. Add another report there and it appears here.",
                    style = MaterialTheme.typography.bodySmall, color = t.faint, modifier = Modifier.padding(horizontal = 4.dp))
            }
            else -> {
                // One blood test: its card, then the plain-words explanation written on the phone.
                val key = page.removePrefix("lab:")
                val name = labs.lastOrNull()?.results?.firstOrNull { it.key == key }?.name ?: "Result"
                if (labs.flatMap { it.results }.none { it.key == key }) return@Column
                SubpageBar("Blood tests", onBack = { open = "labs" })
                val msgs = remember(labs, key) { app.brain2.genui.LabSurface.testMessages(labs, key) }
                msgs?.let { m ->
                    androidx.compose.runtime.key(m) {
                        app.brain2.genui.Brain2SurfaceHost(m, onEvent = { e -> if (e.type == "lab_explain") explain(key) })
                    }
                }
                when {
                    explaining -> Row(Modifier.fillMaxWidth().softCard(t).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                        Text("Explaining $name on this phone…", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    }
                    explanation?.first == key -> Column(Modifier.fillMaxWidth().softCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("In plain words", style = MaterialTheme.typography.titleMedium, color = HealthColors.labs())
                        Text(explanation!!.second, style = MaterialTheme.typography.bodyLarge)
                        Text("Written on this phone. Nothing was sent. Brain2 explains results; it doesn't diagnose.",
                            style = MaterialTheme.typography.bodySmall, color = t.faint)
                    }
                }
            }
        }
    }

    if (editProfile) ProfileSheet(profile ?: HealthProfile(), onDismiss = { editProfile = false }) { p ->
        scope.launch { health.saveProfile(p); editProfile = false }
    }
    if (typing) TypeMealSheet(onDismiss = { typing = false }) { text ->
        typing = false; working = "Working out the calories"; outcome = null
        scope.launch { outcome = health.analyzeText(text); working = null }
    }
}

// ---------------------------------------------------------------- cards

@Composable
fun TodayCard(d: HealthMath.Day, stepSource: String?, profile: HealthProfile?, onSetUp: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().softCard(t).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring(d.eaten, d.target, Modifier.size(104.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Today", style = MaterialTheme.typography.labelMedium, color = t.muted)
                Text("${n(d.eaten)} kcal eaten", style = MaterialTheme.typography.headlineSmall)
                when {
                    d.target == null -> Text(HealthMath.missingHint(profile) ?: "Set up your profile for a daily target", style = MaterialTheme.typography.bodySmall, color = t.link,
                        modifier = Modifier.clickable(role = Role.Button, onClick = onSetUp))
                    d.left!! >= 0 -> Text("${n(d.left!!)} left of ${n(d.target)}", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                    else -> Text("${n(-d.left!!)} over ${n(d.target)}", style = MaterialTheme.typography.bodyMedium, color = t.amber)
                }
                if (d.eaten > 0) Text("Range ${n(d.eatenLow)}–${n(d.eatenHigh)}", style = MaterialTheme.typography.bodySmall, color = t.faint)
            }
        }
        if (d.eaten > 0) MacroBar(d.proteinG, d.carbsG, d.fatG)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(Icons.Outlined.LocalFireDepartment, t.amber, d.burned?.let { n(it) } ?: n(d.active), if (d.burned != null) "kcal burned" else "kcal moving",
                Modifier.weight(1f))
            Stat(Icons.AutoMirrored.Outlined.DirectionsWalk, t.mint, n(d.steps), "of ${n(d.stepGoal)} steps", Modifier.weight(1f))
        }
        if (d.burned != null) Text("Burned = resting energy ${n(d.resting!!)} + movement ${n(d.active)}. " +
            (if (stepSource == "step_counter") "Steps from this phone's step counter." else "Steps and movement from Health Connect, read on this phone."),
            style = MaterialTheme.typography.bodySmall, color = t.faint)
    }
}

@Composable
private fun Ring(eaten: Int, target: Int?, modifier: Modifier) {
    val t = LocalTokens.current
    val frac = if (target == null || target <= 0) 0f else (eaten.toFloat() / target).coerceIn(0f, 1.5f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = 11.dp.toPx(); val inset = s / 2
            val arc = Size(size.width - s, size.height - s)
            drawArc(t.fill2, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(s, cap = StrokeCap.Round))
            drawArc(if (frac > 1f) t.amber else t.mint, -90f, 360f * frac.coerceAtMost(1f), false, Offset(inset, inset), arc, style = Stroke(s, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (target == null) "—" else "${(frac * 100).roundToInt()}%", style = MaterialTheme.typography.titleLarge)
            Text("of target", style = MaterialTheme.typography.labelSmall, color = t.muted)
        }
    }
}

@Composable
private fun MacroBar(p: Double, c: Double, f: Double) {
    val t = LocalTokens.current
    val kp = 4 * p; val kc = 4 * c; val kf = 9 * f; val total = (kp + kc + kf).coerceAtLeast(1.0)
    val colors = listOf(t.link, t.amber, t.violet)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))) {
            var x = 0f
            listOf(kp, kc, kf).forEachIndexed { i, v -> val w = (v / total * size.width).toFloat(); drawRect(colors[i], Offset(x, 0f), Size(w, size.height)); x += w }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("Protein" to p, "Carbs" to c, "Fat" to f).forEachIndexed { i, (l, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(colors[i])); Spacer(Modifier.width(5.dp))
                    Text("$l ${v.roundToInt()} g", style = MaterialTheme.typography.bodySmall, color = t.muted)
                }
            }
        }
    }
}

@Composable
private fun Stat(icon: ImageVector, tint: Color, value: String, label: String, modifier: Modifier) {
    val t = LocalTokens.current
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(t.fill).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(10.dp))
        Column {
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(label, style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}

@Composable
private fun ActionTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(t.fill).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, tint = t.text, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Notice(text: String, onClose: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Dismiss", tint = t.muted) }
    }
}

/**
 * The analysed meal, before anything is logged: what the model found, the calories with a range, macros, and how it fits
 * the day. The user picks the meal and how much of it they ate, then taps Log.
 */
@Composable
fun FoodDraftCard(d: Health.Draft, day: HealthMath.Day?, onLog: (String, Double, String?) -> Unit, onDiscard: () -> Unit, onLedger: (() -> Unit)? = null) {
    val t = LocalTokens.current
    var meal by remember(d) { mutableStateOf(d.meal) }
    var portion by remember(d) { mutableStateOf(1.0) }
    var title by remember(d) { mutableStateOf(d.analysis.dish) }
    val a = FoodCheck.scale(d.analysis, portion)
    val photo by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, d.photoPath) {
        value = d.photoPath?.let { p -> withContext(Dispatchers.IO) { Health.decode(File(p), 600)?.asImageBitmap() } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        photo?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(20.dp))) }
        SoftField(title, { title = it }, "What it was", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, onCard = true)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${n(a.kcal)} kcal", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(10.dp))
            Text("${n(a.kcalLow)}–${n(a.kcalHigh)} · ${a.confidence} confidence", style = MaterialTheme.typography.bodySmall, color = t.muted,
                modifier = Modifier.padding(bottom = 5.dp))
        }
        MacroBar(a.proteinG, a.carbsG, a.fatG)
        if (a.items.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            a.items.forEach { i ->
                Row {
                    Text(i.name.replaceFirstChar { it.uppercase() } + (i.portion.takeIf { it.isNotBlank() && portion == 1.0 }?.let { " · $it" } ?: "") +
                        (if (i.grams > 0) " · ${i.grams} g" else ""), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text("${n(i.kcal)} kcal", style = MaterialTheme.typography.bodyMedium, color = t.muted)
                }
            }
        }
        Text("Fibre ${a.fiberG.roundToInt()} g · sugars ${a.sugarG.roundToInt()} g · sodium ${n(a.sodiumMg)} mg", style = MaterialTheme.typography.bodySmall, color = t.muted)
        a.note.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        day?.target?.let { target ->
            val left = target - day.eaten - a.kcal
            Text(if (left >= 0) "After this, about ${n(left)} kcal left of today's ${n(target)}." else "This would put today about ${n(-left)} kcal over your ${n(target)} target.",
                style = MaterialTheme.typography.bodyMedium, color = if (left >= 0) t.ok else t.amber)
        }
        Text("How much did you eat?", style = MaterialTheme.typography.labelMedium, color = t.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.25 to "¼", 0.5 to "½", 0.75 to "¾", 1.0 to "All", 1.5 to "1½×", 2.0 to "2×").forEach { (v, l) -> Toggle(l, portion == v) { portion = v } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("breakfast", "lunch", "dinner", "snack").forEach { m -> Toggle(m.replaceFirstChar { it.uppercase() }, meal == m) { meal = m } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (d.source == "cloud") Icons.Outlined.Cloud else Icons.Outlined.PhoneAndroid, null, tint = t.faint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text((if (d.source == "cloud") "Estimated by the cloud model" else "Estimated on this phone") +
                " · ${"%.1f".format(d.latencyMs / 1000.0)} s" + (if (d.source == "cloud" && d.photoPath != null) " · only the photo was sent" else ""),
                style = MaterialTheme.typography.labelSmall, color = t.faint,
                modifier = if (onLedger != null && d.source == "cloud") Modifier.clickable(role = Role.Button, onClick = onLedger) else Modifier)
        }
        d.fallback?.let { Text(it + ".", style = MaterialTheme.typography.labelSmall, color = t.faint) }
        if (d.warnings.isNotEmpty()) Text("Checked on the phone: " + d.warnings.joinToString("; ") + ".", style = MaterialTheme.typography.labelSmall, color = t.amber)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SolidPill("Log ${n(a.kcal)} kcal") { onLog(meal, portion, title) }
            SolidPill("Discard", solid = false, onClick = onDiscard)
        }
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
private fun SolidPill(label: String, solid: Boolean = true, onClick: () -> Unit) {
    val t = LocalTokens.current
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (solid) t.inkLabel else t.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (solid) t.ink else t.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp))
}

@Composable
private fun MealRow(m: FoodEntry, last: Boolean, onDelete: () -> Unit) {
    val t = LocalTokens.current
    val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, m.photoPath) {
        value = m.photoPath?.let { p -> withContext(Dispatchers.IO) { Health.decode(File(p), 160)?.asImageBitmap() } }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val th = thumb
        if (th != null) Image(th, null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
        else IconDisc(Icons.Outlined.Restaurant, t.amber, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(m.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${m.meal.replaceFirstChar { it.uppercase() }} · ${m.proteinG.roundToInt()} g protein", style = MaterialTheme.typography.bodySmall, color = t.muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(n(m.kcal), style = MaterialTheme.typography.titleSmall)
            Text("kcal", style = MaterialTheme.typography.labelSmall, color = t.faint)
        }
        IconButton(onClick = onDelete) { Icon(Icons.Outlined.Close, "Remove ${m.title}", tint = t.faint, modifier = Modifier.size(18.dp)) }
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(t.line))
}

@Composable
private fun WeekCard(week: List<HealthMath.Day>) {
    val t = LocalTokens.current
    if (week.none { it.eaten > 0 || it.steps > 0 }) return
    val target = week.lastOrNull()?.target
    val max = (week.maxOf { it.eaten }.coerceAtLeast(target ?: 0) * 1.15f).coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth().flatCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Last 7 days", style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val slot = size.width / 7; val bw = slot * 0.5f
            week.forEachIndexed { i, d ->
                val h = d.eaten / max * size.height
                val over = d.target != null && d.eaten > d.target
                drawRoundRect(if (over) t.amber else t.mint, Offset(i * slot + (slot - bw) / 2, size.height - h), Size(bw, h), CornerRadius(8f, 8f))
            }
            target?.let { val y = size.height - it / max * size.height
                drawLine(t.muted, Offset(0f, y), Offset(size.width, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
        }
        Row {
            week.forEach { d ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(d.day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.UK), style = MaterialTheme.typography.labelSmall, color = t.muted)
                    Text(when { d.eaten <= 0 -> "–"; d.eaten < 1000 -> "${d.eaten}"; else -> "%.1fk".format(Locale.UK, d.eaten / 1000.0) },
                        style = MaterialTheme.typography.labelSmall, color = t.faint)
                }
            }
        }
        Text("Kcal eaten each day" + (if (target != null) ". The dashed line is your ${n(target)} target." else "."),
            style = MaterialTheme.typography.bodySmall, color = t.faint)
    }
}

@Composable
private fun MovementCard(d: HealthMath.Day, source: String?, connected: Boolean, hcAvailable: Boolean, needStepPermission: Boolean,
                         onConnect: () -> Unit, onSteps: () -> Unit) {
    val t = LocalTokens.current
    // Steps and movement already show in the Today card; this card is only for connecting a source.
    if (d.steps > 0 && !(hcAvailable && !connected) && !needStepPermission) return
    Column(Modifier.fillMaxWidth().flatCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Where steps come from", style = MaterialTheme.typography.titleMedium)
        Text(when {
            connected && source == "health_connect" -> "Steps, active calories and workouts from Health Connect, read on this phone."
            source == "step_counter" -> "Steps from this phone's step counter, counted since Brain2 first checked today."
            connected -> "Connected to Health Connect. Nothing recorded there yet today."
            else -> "Connect Health Connect to read steps, workouts and active calories from your health apps. Nothing leaves the phone."
        }, style = MaterialTheme.typography.bodySmall, color = t.muted)
        if (d.steps > 0) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val frac = (d.steps.toFloat() / d.stepGoal).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))) {
                drawRect(t.fill2); drawRect(t.mint, size = Size(size.width * frac, size.height))
            }
            Text("${n(d.steps)} of ${n(d.stepGoal)} steps · about ${n(d.active)} kcal from movement", style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hcAvailable && !connected) SolidPill("Connect Health Connect", onClick = onConnect)
            if (needStepPermission) SolidPill("Count steps on this phone", solid = false, onClick = onSteps)
        }
    }
}

@Composable
private fun WeightCard(series: List<Double>, latest: Double?, target: Double?, inputOnly: Boolean = false, onLog: (Double) -> Unit) {
    val t = LocalTokens.current
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().flatCard(t).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // On the Weight page the trend card above already shows the latest and the line: here, only the field.
        if (inputOnly) Text("Log today's weight", style = MaterialTheme.typography.titleMedium)
        if (!inputOnly) Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(Icons.Outlined.MonitorWeight, t.violet, 40.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(latest?.let { "${HealthMath.fmt(it)} kg" } ?: "Weight", style = MaterialTheme.typography.titleMedium)
                Text(target?.let { "Goal ${HealthMath.fmt(it)} kg" } ?: "Log it to see the trend", style = MaterialTheme.typography.bodySmall, color = t.muted)
            }
        }
        if (!inputOnly && series.size >= 2) Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val lo = series.min() - 0.5; val hi = series.max() + 0.5
            val pts = series.mapIndexed { i, v -> Offset(i * size.width / (series.size - 1), (size.height * (1 - (v - lo) / (hi - lo))).toFloat()) }
            pts.zipWithNext().forEach { (a, b) -> drawLine(t.violet, a, b, 5f, cap = StrokeCap.Round) }
            pts.forEach { drawCircle(t.violet, 6f, it) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftField(input, { input = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, "Today's weight", Modifier.weight(1f), unit = "kg",
                keyboard = KeyboardType.Decimal, onCard = true)
            SolidPill("Log weight") { input.toDoubleOrNull()?.takeIf { it in 25.0..300.0 }?.let { onLog(it); input = "" } }
        }
    }
}

@Composable
private fun ProfileCard(p: HealthProfile?, onEdit: () -> Unit) {
    val t = LocalTokens.current
    val prof = p ?: HealthProfile()
    val target = HealthMath.target(prof)
    Column(Modifier.fillMaxWidth().flatCard(t).clickable(role = Role.Button, onClickLabel = "Edit your targets", onClick = onEdit).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your targets", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("Edit", style = MaterialTheme.typography.labelLarge, color = t.link)
        }
        if (target == null) Text((HealthMath.missingHint(prof) ?: "Add your height, weight and age") + ", and to count resting energy.",
            style = MaterialTheme.typography.bodyMedium, color = t.amber)
        else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(n(target.kcal), style = MaterialTheme.typography.headlineSmall)
                Text("  kcal a day · ${n(prof.stepGoal)} steps", style = MaterialTheme.typography.bodyMedium, color = t.muted, modifier = Modifier.padding(bottom = 3.dp))
            }
            Text(when (prof.goal) {
                "lose" -> "Losing ${HealthMath.fmt(prof.weeklyRateKg)} kg a week"; "gain" -> "Gaining ${HealthMath.fmt(prof.weeklyRateKg)} kg a week"; else -> "Keeping your weight"
            } + (prof.targetWeightKg?.takeIf { prof.goal != "maintain" }?.let { ", to ${HealthMath.fmt(it)} kg" } ?: "") + " · " + (HealthMath.ACTIVITY_LABEL[prof.activity] ?: ""),
                style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOfNotNull(prof.heightCm?.let { "${HealthMath.fmt(it)} cm" }, prof.weightKg?.let { "${HealthMath.fmt(it)} kg" }, HealthMath.age(prof)?.let { "$it years" },
                    HealthMath.bmi(prof)?.let { "BMI ${"%.1f".format(it)}" }).forEach { f ->
                    Text(f, style = MaterialTheme.typography.labelMedium, color = t.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(t.fill).padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- sheets

/** What each activity level means, in everyday terms. */
private val ACTIVITY_WHAT = mapOf(
    "sedentary" to "Desk job, little walking", "light" to "Walks or light exercise 1–3 days a week",
    "moderate" to "Exercise 3–5 days a week", "active" to "Hard exercise 6–7 days a week", "very_active" to "A physical job, or training twice a day",
)
private val ACTIVITY_ORDER = listOf("sedentary", "light", "moderate", "active", "very_active")

/**
 * Your targets: the daily target sits at the top and changes as you edit what's below (about you, how active you are,
 * your goal, steps). Everything stays on this phone. One Save, always in reach.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSheet(start: HealthProfile, onDismiss: () -> Unit, onSave: (HealthProfile) -> Unit) {
    val t = LocalTokens.current
    var height by remember { mutableStateOf(start.heightCm?.let(HealthMath::fmt) ?: "") }
    var weight by remember { mutableStateOf(start.weightKg?.let(HealthMath::fmt) ?: "") }
    var age by remember { mutableStateOf(start.birthYear?.let { (LocalDate.now().year - it).toString() } ?: "") }
    var sex by remember { mutableStateOf(start.sex) }
    var activity by remember { mutableStateOf(start.activity) }
    var goal by remember { mutableStateOf(start.goal) }
    var rate by remember { mutableStateOf(start.weeklyRateKg) }
    var targetW by remember { mutableStateOf(start.targetWeightKg?.let(HealthMath::fmt) ?: "") }
    var steps by remember { mutableStateOf(start.stepGoal) }
    var ownOn by remember { mutableStateOf(start.calorieTarget != null) }
    var own by remember { mutableStateOf(start.calorieTarget?.toString() ?: "") }
    val draft = start.copy(heightCm = height.toDoubleOrNull()?.takeIf { it in 100.0..250.0 }, weightKg = weight.toDoubleOrNull()?.takeIf { it in 25.0..300.0 },
        birthYear = age.toIntOrNull()?.takeIf { it in 10..110 }?.let { LocalDate.now().year - it }, sex = sex, activity = activity, goal = goal, weeklyRateKg = rate,
        targetWeightKg = if (goal == "maintain") start.targetWeightKg else targetW.toDoubleOrNull()?.takeIf { it in 25.0..300.0 }, stepGoal = steps,
        calorieTarget = if (ownOn) own.toIntOrNull()?.takeIf { it in 800..6000 } else null)
    val target = HealthMath.target(draft)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = t.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your targets", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp))
                Text("Worked out on this phone from what you enter below. Nothing here leaves it.", style = MaterialTheme.typography.bodySmall, color = t.muted,
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))

                // The result, live.
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(t.mint.copy(alpha = 0.10f)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (target == null) {
                        Text("Your daily target", style = MaterialTheme.typography.labelMedium, color = t.muted)
                        Text((HealthMath.missingHint(draft) ?: "Add your height, weight and age") + ".", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(n(target.kcal), style = MaterialTheme.typography.displaySmall)
                            Text("  kcal a day", style = MaterialTheme.typography.titleMedium, color = t.muted, modifier = Modifier.padding(bottom = 5.dp))
                        }
                        Text(target.why + ".", style = MaterialTheme.typography.bodyMedium, color = if (target.clamped) t.amber else t.text)
                        Text(listOfNotNull("${n(steps)} steps a day", HealthMath.bmr(draft)?.let { "resting energy ${n(it)} kcal" },
                            HealthMath.bmi(draft)?.let { "BMI ${"%.1f".format(it)}" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                }

                SheetSection("About you")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MeasureTile("Height", height, "cm", Modifier.weight(1f)) { height = it }
                    MeasureTile("Weight", weight, "kg", Modifier.weight(1f)) { weight = it }
                    MeasureTile("Age", age, "years", Modifier.weight(1f)) { age = it }
                }
                Segmented(listOf("female" to "Female", "male" to "Male", "other" to "Rather not say"), sex) { sex = it }
                Text("Used only for resting energy, which differs a little by sex.", style = MaterialTheme.typography.labelSmall, color = t.faint, modifier = Modifier.padding(start = 4.dp))

                SheetSection("How active you are")
                ActivityPicker(activity) { activity = it }

                SheetSection("Your goal")
                Segmented(listOf("lose" to "Lose weight", "maintain" to "Keep it", "gain" to "Gain weight"), goal) { goal = it }
                if (goal != "maintain") {
                    Segmented(listOf("0.25" to "¼ kg a week", "0.5" to "½ kg a week", "0.75" to "¾ kg a week"), HealthMath.fmt(rate)) { rate = it.toDouble() }
                    MeasureTile("Aiming for", targetW, "kg", Modifier.fillMaxWidth()) { targetW = it }
                }

                SheetSection("Every day")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(t.fill).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Steps", style = MaterialTheme.typography.labelMedium, color = t.muted)
                        Text(n(steps), style = MaterialTheme.typography.titleLarge)
                    }
                    StepButton(Icons.Outlined.Remove, "Fewer steps") { steps = (steps - 500).coerceAtLeast(1000) }
                    Spacer(Modifier.width(8.dp))
                    StepButton(Icons.Outlined.Add, "More steps") { steps = (steps + 500).coerceAtMost(30_000) }
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(t.fill).clickable(role = Role.Button) { ownOn = !ownOn }.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Set my own calorie target", style = MaterialTheme.typography.titleSmall)
                        Text("Instead of the one Brain2 works out", style = MaterialTheme.typography.bodySmall, color = t.muted)
                    }
                    androidx.compose.material3.Switch(ownOn, { ownOn = it }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.ink,
                        checkedThumbColor = t.inkLabel, uncheckedTrackColor = t.fill2, uncheckedThumbColor = t.card, uncheckedBorderColor = t.fill2))
                }
                if (ownOn) MeasureTile("My target", own, "kcal a day", Modifier.fillMaxWidth()) { own = it }
                Spacer(Modifier.height(4.dp))
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Save targets", style = MaterialTheme.typography.labelLarge, color = t.inkLabel, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(t.ink).clickable(role = Role.Button) { onSave(draft) }.padding(vertical = 16.dp))
            }
        }
    }
}

@Composable
private fun SheetSection(title: String) =
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp, top = 14.dp))

/** A number you can type straight into: a big figure with its unit, on a soft tile. */
@Composable
private fun MeasureTile(label: String, value: String, unit: String, modifier: Modifier, onChange: (String) -> Unit) {
    val t = LocalTokens.current
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(t.fill).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = t.muted)
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f, fill = false)) {
                if (value.isEmpty()) Text("–", style = MaterialTheme.typography.titleLarge, color = t.faint)
                androidx.compose.foundation.text.BasicTextField(value, { v -> onChange(v.filter { c -> c.isDigit() || c == '.' }.take(6)) },
                    textStyle = MaterialTheme.typography.titleLarge.copy(color = t.text), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(t.link),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.widthIn(min = 24.dp, max = 140.dp))
            }
            Text(" $unit", style = MaterialTheme.typography.bodySmall, color = t.muted, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

/** One choice of a few, as one control: the chosen one lifts out of the track. */
@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(t.fill).padding(4.dp)) {
        options.forEach { (k, l) ->
            val on = selected == k
            Text(l, style = MaterialTheme.typography.labelLarge, color = if (on) t.text else t.muted, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).then(if (on) Modifier.shadow(4.dp, RoundedCornerShape(50)) else Modifier).clip(RoundedCornerShape(50))
                    .background(if (on) t.card else Color.Transparent).clickable(role = Role.Button) { onPick(k) }.padding(vertical = 10.dp))
        }
    }
}

/** Five levels as rising bars; the chosen level is named and described underneath. */
@Composable
private fun ActivityPicker(selected: String, onPick: (String) -> Unit) {
    val t = LocalTokens.current
    val idx = ACTIVITY_ORDER.indexOf(selected).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(t.fill).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            ACTIVITY_ORDER.forEachIndexed { i, k ->
                Box(Modifier.weight(1f).fillMaxHeight(0.36f + 0.16f * i).clip(RoundedCornerShape(8.dp)).background(if (i <= idx) t.mint else t.fill2)
                    .clickable(role = Role.Button, onClickLabel = HealthMath.ACTIVITY_LABEL[k]) { onPick(k) })
            }
        }
        Column {
            Text(HealthMath.ACTIVITY_LABEL[ACTIVITY_ORDER[idx]] ?: "", style = MaterialTheme.typography.titleSmall)
            Text(ACTIVITY_WHAT[ACTIVITY_ORDER[idx]] ?: "", style = MaterialTheme.typography.bodySmall, color = t.muted)
        }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.size(40.dp).clip(CircleShape).background(t.card).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = t.text, modifier = Modifier.size(20.dp))
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypeMealSheet(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val t = LocalTokens.current
    var text by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = t.card,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("What did you eat?", style = MaterialTheme.typography.headlineSmall)
            SoftField(text, { text = it }, "Two eggs on toast and a latte", Modifier.fillMaxWidth(), singleLine = false, minLines = 2, onCard = true, autoFocus = true)
            SolidPill("Work out calories") { if (text.isNotBlank()) onDone(text.trim()) }
        }
    }
}

// ---------------------------------------------------------------- in the assistant

/** A health turn in Ask: the answer from the user's own logs, a meal to confirm, or a logged weight with Undo. */
@Composable
fun HealthCard(h: HealthTurn, graph: AppGraph, onOpenHealth: () -> Unit, onLedger: () -> Unit) {
    val t = LocalTokens.current
    val scope = rememberCoroutineScope()
    if (h.text == null && h.outcome == null && h.logged == null) return   // still working: the header shows progress
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(30.dp).clip(CircleShape).background(t.card), contentAlignment = Alignment.Center) { Mascot(30.dp, glow = false) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false).softCard(t).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            h.text?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            h.logged?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = t.ok) }
            when (val o = h.outcome) {
                is Health.Outcome.Ready -> if (h.logged == null) FoodDraftCard(o.draft, h.day, onLog = { meal, portion, title ->
                    scope.launch {
                        graph.health.save(o.draft, meal, portion, title = title)
                        val a = FoodCheck.scale(o.draft.analysis, portion)
                        h.logged = "Logged ${title ?: a.dish}: ${n(a.kcal)} kcal for $meal."
                        h.day = graph.health.day()
                    }
                }, onDiscard = { scope.launch { graph.health.discard(o.draft); h.outcome = null; h.logged = "Not logged." } }, onLedger = onLedger)
                is Health.Outcome.NotFood -> Text("That doesn't look like food, so nothing was logged.", style = MaterialTheme.typography.bodyLarge)
                is Health.Outcome.Failed -> Text(o.reason, style = MaterialTheme.typography.bodyLarge)
                null -> {}
            }
            h.weightId?.let { id ->
                if (!h.undone) Text("Undo", style = MaterialTheme.typography.labelLarge, color = t.link,
                    modifier = Modifier.clickable(role = Role.Button) { scope.launch { graph.health.undoWeight(id); h.undone = true; h.text = "Removed. Your weight wasn't changed." } })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.PhoneAndroid, null, tint = t.faint, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(6.dp))
                Text(when { h.outcome != null -> "Your totals are worked out on this phone"; h.byModel -> "On this phone, from your health log"
                    else -> "From your own logs, on this phone" },
                    style = MaterialTheme.typography.labelSmall, color = t.faint, modifier = Modifier.weight(1f))
                Text("Open Health", style = MaterialTheme.typography.labelMedium, color = t.link, modifier = Modifier.clickable(role = Role.Button, onClick = onOpenHealth))
            }
        }
    }
}
