package app.brain2.health

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.data.FoodEntry
import app.brain2.core.data.HealthProfile
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.LedgerItem
import app.brain2.core.data.WeightEntry
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel
import app.brain2.health.FoodAnalysis
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The health agent (task 54). Profile, goals, food, weight and movement live on the phone. A meal photo goes to
 * the cloud model (the user's choice: a plate identifies no one) — only the downscaled photo and a fixed prompt,
 * recorded in the privacy ledger — with the phone's model (Qwen) as the fallback. Numbers are checked by [FoodCheck]
 * and every total is computed in code.
 */
class Health(private val context: Context, private val db: Brain2Database, private val ai: AiClient) {
    private val cloudConfigured get() = ai.cloudConfigured
    val activity = ActivitySource(context, db)

    /**
     * What the user told Brain2 about themselves that a health answer must respect, e.g. "allergic to peanuts".
     * Set by the app (from memory); read on the phone only.
     */
    @Volatile var aboutUser: suspend () -> List<String> = { emptyList() }

    /** An analysed meal waiting for the user to confirm (nothing is logged until they tap Log). */
    data class Draft(
        val analysis: FoodAnalysis, val warnings: List<String>, val source: String, val model: String,
        val photoPath: String?, val latencyMs: Long, val meal: String, val fallback: String? = null,
    )

    sealed interface Outcome {
        data class Ready(val draft: Draft) : Outcome
        data class NotFood(val photoPath: String?) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    /** Copies a picked/shared photo into Brain2's private storage. */
    suspend fun importPhoto(uri: android.net.Uri): File = withContext(Dispatchers.IO) {
        val f = newPhotoFile()
        context.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        f
    }

    fun newPhotoFile(): File = File(File(context.filesDir, "food").apply { mkdirs() }, "meal-${System.currentTimeMillis()}.jpg")

    suspend fun analyzePhoto(file: File, hint: String? = null, meal: String? = null): Outcome {
        val bmp = withContext(Dispatchers.IO) { decode(file, 1024) } ?: return Outcome.Failed("Couldn't open that photo")
        val mealNow = meal ?: FoodCheck.mealAt(LocalTime.now().hour)
        var fallback: String? = null
        if (cloudConfigured) {
            val ledgerId = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "food_photo", consentLevel = "photo_only",
                model = ai.cloudModel, payloadText = ledgerText(bmp, hint), payloadBytes = 0, responseBytes = 0, assertionReportJson = "[]", status = "pending"))
            try {
                val r = ai.foodCloud(bmp, hint)
                db.ledger().finalize(ledgerId, "sent", ledgerText(bmp, hint), r.value.dish.length, ai.lastCloudModel)
                return outcome(r.value, "cloud", ai.lastCloudModel, file, r.latencyMs, mealNow, null)
            } catch (e: AiException) {
                db.ledger().fail(ledgerId, ai.cloudModel)
                fallback = "The cloud model wasn't reachable (${e.failure.name.lowercase().replace('_', ' ')}), so the model on this phone estimated it from your words"
            }
        } else fallback = "No cloud key saved, so the model on this phone estimated it from your words"
        // The phone's model reads text only: without the cloud, a photo can be estimated only from what the user said.
        if (hint.isNullOrBlank()) return Outcome.Failed("The model on this phone can't see photos. Say what's in the meal " +
            "(for example \"porridge with banana\"), or save a Fireworks key in You to estimate from the photo.")
        return try {
            val r = ai.foodOnDevice(HealthPrompts.foodText(hint))
            outcome(r.value, "on_device", ai.onDeviceModelName(), file, r.latencyMs, mealNow, fallback)
        } catch (e: AiException) { Outcome.Failed("Couldn't estimate this meal right now (${e.failure.name.lowercase().replace('_', ' ')}). Try again in a moment.") }
    }

    /** A meal in words: on the phone, or in the cloud sealed (names redacted) when a key is saved. */
    suspend fun analyzeText(description: String, meal: String? = null): Outcome {
        val mealNow = meal ?: FoodCheck.mealAt(LocalTime.now().hour)
        var fallback: String? = null
        if (cloudConfigured) {
            when (val sealed = CloudPayload.seal(HealthPrompts.foodText(description), app.brain2.core.privacy.CloudScope.current(), ConsentLevel.ONE_ITEM)) {
                is CloudPayload.Outcome.Sealed -> {
                    val p = sealed.payload
                    val ledgerId = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "food_text", consentLevel = "one_item",
                        model = ai.cloudModel, payloadText = p.text, payloadBytes = p.text.length, responseBytes = 0, assertionReportJson = p.report.toJson(), status = "pending"))
                    try {
                        val r = ai.foodTextCloud(p)
                        db.ledger().finalize(ledgerId, "sent", p.text, r.value.dish.length, ai.lastCloudModel)
                        return outcome(r.value, "cloud", ai.lastCloudModel, null, r.latencyMs, mealNow, null)
                    } catch (e: AiException) {
                        db.ledger().fail(ledgerId, ai.cloudModel)
                        fallback = "The cloud model wasn't reachable, so the model on this phone estimated it"
                    }
                }
                is CloudPayload.Outcome.Blocked -> fallback = "Brain2 kept this on the phone (it contained details it won't send)"
            }
        }
        return try {
            val r = ai.foodOnDevice(HealthPrompts.foodText(description))
            outcome(r.value, "on_device", ai.onDeviceModelName(), null, r.latencyMs, mealNow, fallback)
        } catch (e: AiException) { Outcome.Failed("Couldn't estimate that right now. Try again in a moment.") }
    }

    private fun outcome(a: FoodAnalysis, source: String, model: String, file: File?, ms: Long, meal: String, fallback: String?): Outcome {
        if (!a.isFood && a.items.isEmpty()) return Outcome.NotFood(file?.absolutePath)
        val c = FoodCheck.check(a)
        if (c.a.kcal <= 0) return Outcome.NotFood(file?.absolutePath)
        return Outcome.Ready(Draft(c.a, c.warnings, source, model, file?.absolutePath, ms, meal, fallback))
    }

    /** Logs the draft (scaled to the share eaten) for [day]. */
    suspend fun save(d: Draft, meal: String, portion: Double, day: LocalDate = LocalDate.now(), title: String? = null): Long {
        val a = FoodCheck.scale(d.analysis, portion)
        return db.health().insertFood(FoodEntry(at = System.currentTimeMillis(), day = day.toString(), meal = meal,
            title = title?.takeIf { it.isNotBlank() } ?: a.dish, kcal = a.kcal, kcalLow = a.kcalLow, kcalHigh = a.kcalHigh,
            proteinG = a.proteinG, carbsG = a.carbsG, fatG = a.fatG, fiberG = a.fiberG, sugarG = a.sugarG, sodiumMg = a.sodiumMg,
            itemsJson = FoodCheck.itemsJson(a.items), portion = portion, photoPath = d.photoPath, source = d.source, model = d.model,
            confidence = a.confidence, note = a.note.ifBlank { null }))
    }

    suspend fun deleteFood(id: Long) {
        db.health().food(id)?.photoPath?.let { File(it).delete() }
        db.health().deleteFood(id)
    }

    suspend fun discard(d: Draft) { d.photoPath?.let { withContext(Dispatchers.IO) { File(it).delete() } } }

    suspend fun profile(): HealthProfile = db.health().profile() ?: HealthProfile()
    suspend fun saveProfile(p: HealthProfile) = db.health().saveProfile(p.copy(id = 1, updatedAt = System.currentTimeMillis()))

    /** Logs a weight and makes it the profile's current weight. */
    suspend fun logWeight(kg: Double, day: LocalDate = LocalDate.now()): Long {
        val id = db.health().insertWeight(WeightEntry(day = day.toString(), kg = kg, source = "you", at = System.currentTimeMillis()))
        saveProfile(profile().copy(weightKg = kg))
        return id
    }

    suspend fun day(day: LocalDate = LocalDate.now()): HealthMath.Day =
        HealthMath.day(day, db.health().profile(), db.health().foodOn(day.toString()), db.health().activity(day.toString()))

    suspend fun week(end: LocalDate = LocalDate.now()): List<HealthMath.Day> {
        val start = end.minusDays(6)
        val p = db.health().profile()
        val food = db.health().foodBetween(start.toString(), end.toString()).groupBy { it.day }
        val act = db.health().activityBetween(start.toString(), end.toString()).associateBy { it.day }
        return (0..6).map { start.plusDays(it.toLong()) }.map { d -> HealthMath.day(d, p, food[d.toString()].orEmpty(), act[d.toString()]) }
    }

    /** A health question answered from the user's own logs, on the phone. Refreshes today's movement first. */
    suspend fun answer(q: HealthRequest.Query, today: LocalDate = LocalDate.now(), withCard: Boolean = false): String {
        runCatching { withContext(Dispatchers.IO) { activity.refresh(today) } }
        val week = week(today)
        val meals = db.health().foodBetween(today.minusDays(6).toString(), today.toString())
        return HealthAnswers.answer(q, week.last(), week[5], week, meals, db.health().profile(), db.health().weights(), today, withCard)
    }

    /** The health log as context for the model (computed on the phone). */
    suspend fun context(today: LocalDate = LocalDate.now()): String {
        runCatching { withContext(Dispatchers.IO) { activity.refresh(today) } }
        return HealthContext.render(db.health().profile(), week(today), db.health().foodBetween(today.minusDays(6).toString(), today.toString()),
            db.health().weights(), today)
    }

    /** A free-form health question: the phone's model (Qwen) over the health log. Health data never goes to the cloud. */
    suspend fun chat(question: String, recent: List<Pair<String, String>> = emptyList()): String {
        val history = recent.takeLast(2).joinToString("\n") { (q, a) -> "User: $q\nBrain2: ${a.take(400)}" }
        val today = LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.UK))
        return try {
            val told = runCatching { aboutUser() }.getOrDefault(emptyList())
            val log = context() + if (told.isEmpty()) "" else "\n\nWHAT THE USER TOLD KEPT ABOUT THEMSELVES\n" + told.joinToString("\n") { "- $it" }
            ai.onDeviceText(HealthPrompts.healthChat(question, log, today, history)).value.ifBlank { "The model on this phone didn't answer. Try again in a moment." }
        } catch (e: AiException) { "The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now. Try again in a moment." }
    }

    /** Removes a logged weight (Undo) and puts the profile back on the latest remaining one. */
    suspend fun undoWeight(id: Long) {
        db.health().deleteWeight(id)
        db.health().weights().firstOrNull()?.let { saveProfile(profile().copy(weightKg = it.kg)) }
    }

    private fun ledgerText(bmp: Bitmap, hint: String?) =
        "[meal photo, ${bmp.width}×${bmp.height}, re-encoded: no location or camera data]\n" + HealthPrompts.food(hint)

    companion object {
        /** Decodes [file] at most [maxSide] px on its longest side, upright (camera photos carry their rotation in EXIF). */
        fun decode(file: File, maxSide: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, o)
            if (o.outWidth <= 0) return null
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val raw = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val rotation = runCatching {
                when (android.media.ExifInterface(file.absolutePath).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                }
            }.getOrDefault(0f)
            val scale = minOf(1f, maxSide.toFloat() / maxOf(raw.width, raw.height))
            if (rotation == 0f && scale >= 1f) return raw
            val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
            return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        }
    }
}
