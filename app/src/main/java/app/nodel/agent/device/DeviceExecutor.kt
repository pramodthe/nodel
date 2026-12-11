package app.nodel.agent.device

import android.Manifest
import android.app.NotificationManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

data class CalEvent(val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean, val place: String?)

sealed interface DeviceResult {
    /** Nodel did it. [undo] when Android lets it be reversed. */
    data class Done(val message: String, val undo: DeviceUndo? = null, val events: List<CalEvent>? = null,
                    val free: List<Pair<LocalDateTime, LocalDateTime>>? = null, val clock: Boolean = false, val timer: Boolean = false) : DeviceResult
    /** Another app is open, prefilled; the user finishes there (T2, or Nodel's fallback). */
    data class Opened(val message: String) : DeviceResult
    data class NeedsPermission(val permissions: List<String>, val why: String, val skipLabel: String) : DeviceResult
    /** A switch the user turns on once in system settings ([settingsAction], for Nodel's package), then tries again. */
    data class NeedsAccess(val why: String, val settingsAction: String, val forPackage: Boolean) : DeviceResult
    data class Failed(val reason: String) : DeviceResult
    /** Open Nodel's own camera capture (the photo becomes a note). */
    data object OpenCamera : DeviceResult
}

/**
 * How to reverse an action, kept in the audit log. [kind] says which; the other fields are what it needs, e.g. the
 * volume before ([volume], on [stream]), an event's old times ([start], [end]), or a deleted event ([event]).
 */
@Serializable data class DeviceUndo(
    val kind: String, val eventId: Long? = null, val volume: Int? = null, val torchOn: Boolean? = null,
    val stream: Int? = null, val value: Int? = null, val mode: Int? = null,
    val start: Long? = null, val end: Long? = null, val event: Map<String, String>? = null,
)

/** Runs validated plans with Android APIs and intents. Never sends, calls or invites: T2 opens the app prefilled. */
class DeviceExecutor(private val context: Context) {
    private fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    // The calendar is read where Plans reads it, so a debug build's stand-in covers both.
    private val calendar = app.nodel.core.time.PhoneCalendar(context)
    // With the stand-in set (a debug setting), the phone's own calendar isn't touched at all.
    private fun standIn(): DeviceResult? = calendar.debugEvents?.let {
        DeviceResult.Failed("A made-up calendar stands in for this phone's (a debug setting), so Nodel doesn't change the real one.")
    }

    private fun start(i: Intent): Boolean = try {
        context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

    /** [fallback]: the user declined a permission, so use an intent that needs none (or skip the contact lookup). */
    suspend fun run(p: DevicePlan, fallback: Boolean = false): DeviceResult = withContext(Dispatchers.IO) {
        val a = p.text
        when (p.tool) {
            DeviceTool.FLASHLIGHT_ON, DeviceTool.FLASHLIGHT_OFF -> torch(p.tool == DeviceTool.FLASHLIGHT_ON)
            DeviceTool.SET_TIMER -> {
                val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, p.seconds!!).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                a["label"]?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                if (start(i)) DeviceResult.Done("Timer set for ${DeviceValidator.duration(p.seconds)}", clock = true, timer = true)
                else DeviceResult.Failed("No clock app on this phone can set timers.")
            }
            DeviceTool.SET_ALARM -> {
                val at = p.at!!
                val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, at.hour).putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                a["label"]?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                if (start(i)) DeviceResult.Done("Alarm set for ${DeviceValidator.whenText(at, LocalDateTime.now())}", clock = true)
                else DeviceResult.Failed("No clock app on this phone can set alarms.")
            }
            DeviceTool.SHOW_ALARMS -> if (start(Intent(AlarmClock.ACTION_SHOW_ALARMS))) DeviceResult.Opened("Opened your alarms") else DeviceResult.Failed("No clock app found.")
            DeviceTool.CREATE_EVENT -> createEvent(p, fallback)
            DeviceTool.READ_CALENDAR, DeviceTool.FREE_TIME -> readCalendar(p)
            DeviceTool.CREATE_CONTACT -> {
                val i = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
                    .putExtra(ContactsContract.Intents.Insert.NAME, listOfNotNull(a["first_name"], a["last_name"]).joinToString(" "))
                a["phone_number"]?.let { i.putExtra(ContactsContract.Intents.Insert.PHONE, it) }
                a["email"]?.let { i.putExtra(ContactsContract.Intents.Insert.EMAIL, it) }
                if (start(i)) DeviceResult.Opened("Opened Contacts with the details filled in. Tap save there.") else DeviceResult.Failed("No contacts app found.")
            }
            DeviceTool.CALL -> {
                val who = a["person"].orEmpty()
                var number = numberOf(who)
                if (number == null && !fallback) { if (!has(Manifest.permission.READ_CONTACTS)) return@withContext needContacts(who); number = lookupPhone(who) }
                start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number.orEmpty()))))
                DeviceResult.Opened(if (number != null) "Opened the dialler with $who's number. Tap call when you're ready." else "Opened the dialler. I couldn't find $who's number.")
            }
            DeviceTool.SEND_MESSAGE -> {
                val who = a["person"].orEmpty()
                var number = numberOf(who)
                if (number == null && !fallback) { if (!has(Manifest.permission.READ_CONTACTS)) return@withContext needContacts(who); number = lookupPhone(who) }
                start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number.orEmpty()))).putExtra("sms_body", a["message"]))
                DeviceResult.Opened(if (number != null) "Opened Messages with the text to $who. You send it." else "Opened Messages with the text. Pick $who as the recipient, then send.")
            }
            DeviceTool.SEND_EMAIL -> {
                val to = a["to"].orEmpty()
                var address = to.takeIf { '@' in it }
                if (address == null && !fallback) { if (!has(Manifest.permission.READ_CONTACTS)) return@withContext needContacts(to); address = lookupEmail(to) }
                val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_SUBJECT, a["subject"]).putExtra(Intent.EXTRA_TEXT, a["body"])
                address?.let { i.putExtra(Intent.EXTRA_EMAIL, arrayOf(it)) }
                if (start(i)) DeviceResult.Opened("Opened your email app with the draft. You send it.") else DeviceResult.Failed("No email app found.")
            }
            DeviceTool.SHOW_MAP -> {
                val q = a["query"].orEmpty()
                val name = a["label"] ?: q
                // A saved place is its coordinates: a pin with its name ("geo:0,0?q=lat,lon(Seafront Dental Practice)").
                val geo = if (COORDS.matches(q)) "$q($name)" else q
                if (start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(geo)))) ||
                    start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(q))))) DeviceResult.Opened("Opened $name in Maps")
                else DeviceResult.Failed("No maps app found.")
            }
            DeviceTool.DIRECTIONS -> {
                val d = a["destination"].orEmpty()
                val url = "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(d)}&travelmode=${a["mode"] ?: "driving"}"
                if (start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) DeviceResult.Opened("Opened directions to ${a["label"] ?: d}") else DeviceResult.Failed("No maps app found.")
            }
            DeviceTool.OPEN_WIFI -> if (start(Intent(Settings.Panel.ACTION_WIFI)) || start(Intent(Settings.ACTION_WIFI_SETTINGS))) DeviceResult.Opened("Opened Wi-Fi settings") else DeviceResult.Failed("Couldn't open Wi-Fi settings.")
            DeviceTool.OPEN_SETTINGS -> {
                val i = when (a["panel"]) {
                    "wifi" -> Intent(Settings.Panel.ACTION_WIFI); "internet" -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                    "volume" -> Intent(Settings.Panel.ACTION_VOLUME); "nfc" -> Intent(Settings.Panel.ACTION_NFC)
                    "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS); "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
                    "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS); "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    else -> Intent(Settings.ACTION_SETTINGS)
                }
                if (start(i) || start(Intent(Settings.ACTION_SETTINGS))) DeviceResult.Opened("Opened ${p.summary.removePrefix("Open ")}") else DeviceResult.Failed("Couldn't open settings.")
            }
            DeviceTool.MEDIA -> {
                val am = context.getSystemService(AudioManager::class.java)
                val code = when (a["action"]) { "play" -> KeyEvent.KEYCODE_MEDIA_PLAY; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; else -> KeyEvent.KEYCODE_MEDIA_PREVIOUS }
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                DeviceResult.Done(when (a["action"]) { "play" -> "Playing"; "pause" -> "Paused"; "next" -> "Skipped to the next track"; else -> "Back to the previous track" })
            }
            DeviceTool.VOLUME -> volume(a["action"].orEmpty(), a["sound"] ?: "media")
            DeviceTool.OPEN_APP -> openApp(a["app"].orEmpty())
            DeviceTool.TAKE_PHOTO -> DeviceResult.OpenCamera
            DeviceTool.OPEN_WEBSITE -> if (view(a["url"].orEmpty(), null, a["browser"])) DeviceResult.Opened("Opened ${a["label"]}")
                else DeviceResult.Failed("No browser on this phone could open ${a["label"]}.")
            DeviceTool.SEARCH_APP -> if (view(a["url"].orEmpty(), a["alt"], a["browser"])) DeviceResult.Opened("Opened ${a["label"]} results for ${a["query"]}")
                else DeviceResult.Failed("Couldn't open ${a["label"]}.")
            DeviceTool.VIBRATE -> {
                val v = context.getSystemService(VibratorManager::class.java).defaultVibrator
                if (!v.hasVibrator()) DeviceResult.Failed("This phone can't vibrate.")
                else { v.vibrate(VibrationEffect.createOneShot((p.seconds ?: 1) * 1000L, VibrationEffect.DEFAULT_AMPLITUDE)); DeviceResult.Done("Buzzed for ${DeviceValidator.duration(p.seconds ?: 1)}") }
            }
            DeviceTool.RING -> PhoneRinger.start(context, 30)?.let { r ->
                DeviceResult.Done("Ringing for 30 seconds" + if (r.exact) "" else
                    ". Afterwards your alarm volume will be ${r.volumeAfter}%: Android doesn't let apps set it lower.", DeviceUndo("ring"))
            } ?: DeviceResult.Failed("No ringtone to play on this phone.")
            DeviceTool.RINGER_MODE -> ringerMode(a["mode"].orEmpty())
            DeviceTool.BATTERY -> battery()
            DeviceTool.DISMISS_ALARM -> {
                val i = Intent(AlarmClock.ACTION_DISMISS_ALARM)
                p.at?.let { at -> i.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                    .putExtra(AlarmClock.EXTRA_HOUR, at.hour).putExtra(AlarmClock.EXTRA_MINUTES, at.minute) }   // 24-hour, so no EXTRA_IS_PM
                    ?: i.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
                if (start(i)) DeviceResult.Done("Asked your clock to turn off ${p.at?.let { "the ${it.format(TIME).lowercase()} alarm" } ?: "your next alarm"}", clock = true)
                else DeviceResult.Failed("Your clock app can't turn alarms off for Nodel. Open your alarms instead.")
            }
            DeviceTool.SNOOZE_ALARM -> {
                val i = Intent(AlarmClock.ACTION_SNOOZE_ALARM)
                p.seconds?.let { i.putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, (it / 60).coerceAtLeast(1)) }
                // Android can't tell Nodel whether an alarm is ringing, so this says what was asked, not that it snoozed.
                if (start(i)) DeviceResult.Opened("Asked your clock to snooze" + (p.seconds?.let { " for ${DeviceValidator.duration(it)}" } ?: "") +
                    ". If no alarm was ringing, nothing changed.")
                else DeviceResult.Failed("Your clock app can't snooze alarms for Nodel.")
            }
            DeviceTool.RECORD_VIDEO -> if (start(Intent(MediaStore.ACTION_VIDEO_CAPTURE))) DeviceResult.Opened("Opened the camera for a video")
                else DeviceResult.Failed("No camera app here can record video for Nodel.")
            DeviceTool.PLAY_MUSIC -> playMusic(a["query"].orEmpty(), a["app"])
            DeviceTool.SHARE_TEXT -> {
                val text = a["text"].orEmpty()
                if (text.isBlank() || text == DeviceValidator.LAST) DeviceResult.Failed("There's nothing to share yet.")
                else if (start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share")))
                    DeviceResult.Opened("Opened the share sheet. Pick the app" + (a["person"]?.let { " and $it" } ?: "") + ", then send.")
                else DeviceResult.Failed("Nothing on this phone can share text.")
            }
            DeviceTool.COPY_TEXT -> {
                val text = a["text"].orEmpty()
                if (text.isBlank() || text == DeviceValidator.LAST) DeviceResult.Failed("There's nothing to copy yet.")
                else withContext(Dispatchers.Main) {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nodel", text))
                    DeviceResult.Done("Copied")
                }
            }
            DeviceTool.LOOKUP_CONTACT -> {
                val who = a["person"].orEmpty()
                if (!has(Manifest.permission.READ_CONTACTS)) return@withContext if (fallback) DeviceResult.Failed("Nodel needs contacts access to look up $who.") else needContacts(who)
                val number = if (a["what"] != "email") lookupPhone(who) else null
                val email = if (a["what"] != "number") lookupEmail(who) else null
                if (number == null && email == null) DeviceResult.Failed("I couldn't find ${if (a["what"] == "email") "an email" else if (a["what"] == "number") "a number" else "details"} for $who in your contacts.")
                else DeviceResult.Done("$who: " + listOfNotNull(number, email).joinToString(" · "))
            }
            DeviceTool.FLASHLIGHT_LEVEL -> torchLevel(a["level"].orEmpty())
            DeviceTool.DO_NOT_DISTURB -> doNotDisturb(a["mode"] == "on", p.at)
            DeviceTool.BRIGHTNESS -> brightness(a["level"].orEmpty())
            DeviceTool.AUTO_ROTATE -> autoRotate(a["mode"] == "on")
            DeviceTool.MOVE_EVENT -> moveEvent(a["title"].orEmpty(), p.at!!, fallback)
            DeviceTool.DELETE_EVENT -> deleteEvent(a["title"].orEmpty(), p.day, fallback)
            DeviceTool.SHARE_LOCATION -> shareLocation(a["person"].orEmpty(), fallback)
        }
    }

    suspend fun undo(u: DeviceUndo): Boolean = withContext(Dispatchers.IO) {
        when (u.kind) {
            "torch" -> torch(u.torchOn == true) is DeviceResult.Done
            "volume" -> context.getSystemService(AudioManager::class.java).let { am ->
                val stream = u.stream ?: AudioManager.STREAM_MUSIC
                am.setStreamVolume(stream, u.volume ?: 0, AudioManager.FLAG_SHOW_UI)
                // Android can refuse part of it, e.g. it keeps the alarm volume above a minimum for apps.
                am.getStreamVolume(stream) == (u.volume ?: 0)
            }
            "ring" -> { PhoneRinger.stop(); true }
            "ringer" -> runCatching { context.getSystemService(AudioManager::class.java).ringerMode = u.mode ?: AudioManager.RINGER_MODE_NORMAL }.isSuccess
            "dnd" -> context.getSystemService(NotificationManager::class.java).let { nm ->
                DndOffWorker.schedule(context, null)
                nm.isNotificationPolicyAccessGranted && runCatching { nm.setInterruptionFilter(u.mode ?: NotificationManager.INTERRUPTION_FILTER_ALL) }.isSuccess }
            "brightness" -> Settings.System.canWrite(context) && runCatching {
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, u.mode ?: Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                u.value?.let { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, it) }
            }.isSuccess
            "rotate" -> Settings.System.canWrite(context) && runCatching { Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, u.value ?: 1) }.isSuccess
            "event_move" -> has(Manifest.permission.WRITE_CALENDAR) && context.contentResolver.update(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, u.eventId ?: -1),
                ContentValues().apply { put(CalendarContract.Events.DTSTART, u.start); put(CalendarContract.Events.DTEND, u.end) }, null, null) > 0
            "event_restore" -> has(Manifest.permission.WRITE_CALENDAR) && runCatching {
                context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, ContentValues().apply {
                    u.event.orEmpty().forEach { (k, v) -> if (k in LONG_COLUMNS) put(k, v.toLong()) else put(k, v) }
                })
            }.getOrNull() != null
            "event" -> has(Manifest.permission.WRITE_CALENDAR) &&
                context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, u.eventId ?: -1), null, null) > 0
            else -> false
        }
    }

    // ------------------------------------------------------------------ actions

    private fun streamOf(sound: String) = when (sound) {
        "ringtone" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM; "notification" -> AudioManager.STREAM_NOTIFICATION
        else -> AudioManager.STREAM_MUSIC
    }

    private fun volume(action: String, sound: String): DeviceResult {
        val am = context.getSystemService(AudioManager::class.java)
        val stream = streamOf(sound)
        val before = am.getStreamVolume(stream)
        try {
            when (action) {
                "up" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "down" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "mute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "unmute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                else -> am.setStreamVolume(stream, am.getStreamMaxVolume(stream), AudioManager.FLAG_SHOW_UI)
            }
        } catch (_: SecurityException) {
            // Silencing the ringtone or notifications is a Do Not Disturb change, which needs its own access.
            return needsDnd("Turning the $sound sound right down changes Do Not Disturb, which Android lets Nodel do only after you allow it once.")
        }
        val now = am.getStreamVolume(stream); val max = am.getStreamMaxVolume(stream)
        val name = if (sound == "media") "Media" else sound.replaceFirstChar { it.uppercase() }
        // Android keeps some sounds above a minimum for apps (the alarm, on recent versions): say so rather than "done".
        if (action in setOf("down", "mute") && now == before && now > 0)
            return DeviceResult.Failed("Android doesn't let apps turn the $sound volume lower than ${now * 100 / max.coerceAtLeast(1)}%. Use the volume buttons or Settings.")
        return DeviceResult.Done(if (action == "mute") "$name muted" else "$name volume ${now * 100 / max.coerceAtLeast(1)}%", DeviceUndo("volume", volume = before, stream = stream))
    }

    private fun ringerMode(mode: String): DeviceResult {
        val am = context.getSystemService(AudioManager::class.java)
        val before = am.ringerMode
        val target = when (mode) { "vibrate" -> AudioManager.RINGER_MODE_VIBRATE; "silent" -> AudioManager.RINGER_MODE_SILENT; else -> AudioManager.RINGER_MODE_NORMAL }
        return try {
            am.ringerMode = target
            DeviceResult.Done(when (mode) { "vibrate" -> "On vibrate"; "silent" -> "On silent"; else -> "Ringer on" }, DeviceUndo("ringer", mode = before))
        } catch (_: SecurityException) {
            needsDnd("Silent mode is part of Do Not Disturb, which Android lets Nodel change only after you allow it once.")
        }
    }

    private fun battery(): DeviceResult {
        val bm = context.getSystemService(BatteryManager::class.java)
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val full = if (charging) bm.computeChargeTimeRemaining().takeIf { it > 0 }?.let { (it / 1000).toInt() } else null
        return DeviceResult.Done("Battery at $level%" + when {
            full != null -> ", charging: full in about ${DeviceValidator.duration((full / 60).coerceAtLeast(1) * 60)}"
            charging -> ", charging"
            else -> ", not charging"
        })
    }

    private fun playMusic(query: String, app: String?): DeviceResult {
        val pkg = app?.let { MUSIC_APPS[it.lowercase().trim().removeSuffix(" app")] }
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, query)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        if ((pkg != null && start(Intent(i).setPackage(pkg))) || (pkg == null && start(i)))
            return DeviceResult.Opened("Playing $query" + (app?.let { " in ${it.replaceFirstChar { c -> c.uppercase() }}" } ?: ""))
        // The app can't play from a search: show its results instead.
        val t = WebTargets.search(app ?: "youtube music", query)
        return if (view(t.url, t.alt, null)) DeviceResult.Opened("Opened ${t.label} results for $query. Tap one to play.") else DeviceResult.Failed("No music app here can play that.")
    }

    private fun torchLevel(level: String): DeviceResult {
        if (Build.VERSION.SDK_INT < 33) return DeviceResult.Failed("Changing the flashlight's brightness needs Android 13 or newer.")
        val cm = context.getSystemService(CameraManager::class.java)
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        val id = ids.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return DeviceResult.Failed("This phone has no flashlight.")
        val max = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
        if (max <= 1) return DeviceResult.Failed("This phone's flashlight has only one brightness.")
        val current = runCatching { cm.getTorchStrengthLevel(id) }.getOrDefault(max / 2)
        val step = (max / 4).coerceAtLeast(1)
        val target = when (level) {
            "low" -> (max / 5).coerceAtLeast(1); "medium" -> (max / 2).coerceAtLeast(1); "high" -> max
            "brighter" -> (current + step).coerceAtMost(max); "dimmer" -> (current - step).coerceAtLeast(1)
            else -> (max * (level.toIntOrNull() ?: 50) / 100).coerceIn(1, max)
        }
        return try {
            cm.turnOnTorchWithStrengthLevel(id, target)
            DeviceResult.Done("Flashlight at ${target * 100 / max}%", DeviceUndo("torch", torchOn = false))
        } catch (e: Exception) { DeviceResult.Failed("The camera is busy, so the flashlight can't be changed right now.") }
    }

    private fun needsDnd(why: String) = DeviceResult.NeedsAccess(why, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, forPackage = false)

    private fun needsWriteSettings(what: String) = DeviceResult.NeedsAccess(
        "Android lets Nodel change the $what only after you allow \"Modify system settings\" for Nodel once.", Settings.ACTION_MANAGE_WRITE_SETTINGS, forPackage = true)

    private fun doNotDisturb(on: Boolean, until: LocalDateTime?): DeviceResult {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return needsDnd("Android lets Nodel turn Do Not Disturb on or off only after you allow it once.")
        val before = nm.currentInterruptionFilter
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        DndOffWorker.schedule(context, if (on) until else null)
        return DeviceResult.Done(if (!on) "Do Not Disturb off" else "Do Not Disturb on" + (until?.let { " until ${DeviceValidator.whenText(it, LocalDateTime.now())}" } ?: ""),
            DeviceUndo("dnd", mode = before))
    }

    private fun brightness(level: String): DeviceResult {
        if (!Settings.System.canWrite(context)) return needsWriteSettings("screen brightness")
        val cr = context.contentResolver
        val mode = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val before = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val target = when (level) {
            "up" -> before + 51; "down" -> before - 51; "max" -> 255; "min" -> 5
            else -> 255 * (level.toIntOrNull() ?: 50) / 100
        }.coerceIn(5, 255)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, target)
        return DeviceResult.Done("Brightness ${target * 100 / 255}%" + if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) ", adaptive brightness off" else "",
            DeviceUndo("brightness", value = before, mode = mode))
    }

    private fun autoRotate(on: Boolean): DeviceResult {
        if (!Settings.System.canWrite(context)) return needsWriteSettings("screen rotation")
        val cr = context.contentResolver
        val before = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
        return DeviceResult.Done(if (on) "Auto-rotate on" else "Auto-rotate off", DeviceUndo("rotate", value = before))
    }

    private fun needCalendar(fallback: Boolean): DeviceResult =
        if (fallback) DeviceResult.Failed("Nodel needs calendar access to change your calendar.")
        else DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            "Nodel needs calendar access to change the event. Your calendar stays on this phone.", "Not now")

    /** The next event (in the coming 60 days, or on [day]) whose title contains [title]; null if none. Single events only. */
    private fun findEvent(title: String, day: LocalDate?): Map<String, String>? {
        val zone = ZoneId.systemDefault()
        val from = (day?.atStartOfDay(zone) ?: java.time.ZonedDateTime.now(zone)).toInstant().toEpochMilli()
        val to = (day?.plusDays(1)?.atStartOfDay(zone) ?: java.time.ZonedDateTime.now(zone).plusDays(60)).toInstant().toEpochMilli()
        // "the dentist appointment" finds "Dentist": the last word only says what kind of thing it is.
        val key = title.lowercase().trim().removePrefix("the ").removePrefix("my ")
            .let { k -> k.replace(Regex("\\s+(?:event|appointment|meeting|booking)$"), "").ifBlank { k } }
        return runCatching {
            CalendarContract.Instances.query(context.contentResolver, arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.RRULE, CalendarContract.Instances.ALL_DAY), from, to)?.use { c ->
                val all = buildList { while (c.moveToNext()) add(listOf(c.getLong(0).toString(), c.getString(1).orEmpty(), c.getLong(2).toString(), c.getLong(3).toString(),
                    c.getString(4).orEmpty(), (c.getInt(5) == 1).toString())) }
                all.sortedBy { it[2].toLong() }.firstOrNull { it[1].lowercase().contains(key) }
                    ?.let { mapOf("id" to it[0], "title" to it[1], "begin" to it[2], "end" to it[3], "repeats" to (it[4].isNotBlank()).toString(), "allDay" to it[5]) }
            }
        }.getOrNull()
    }

    private fun moveEvent(title: String, at: LocalDateTime, fallback: Boolean): DeviceResult {
        standIn()?.let { return it }
        if (!(has(Manifest.permission.READ_CALENDAR) && has(Manifest.permission.WRITE_CALENDAR))) return needCalendar(fallback)
        val e = findEvent(title, null) ?: return DeviceResult.Failed("I couldn't find “$title” in your calendar in the next 60 days.")
        if (e["repeats"] == "true") return DeviceResult.Failed("“${e["title"]}” repeats, so change it in your calendar app.")
        // An all-day event is stored as whole days in UTC; giving it a clock time would break it.
        if (e["allDay"] == "true") return DeviceResult.Failed("“${e["title"]}” is an all-day event, so move it in your calendar app.")
        val id = e.getValue("id").toLong(); val oldStart = e.getValue("begin").toLong(); val oldEnd = e.getValue("end").toLong()
        val start = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val n = runCatching { context.contentResolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
            ContentValues().apply { put(CalendarContract.Events.DTSTART, start); put(CalendarContract.Events.DTEND, start + (oldEnd - oldStart)) }, null, null) }.getOrDefault(0)
        return if (n > 0) DeviceResult.Done("Moved “${e["title"]}” to ${DeviceValidator.whenText(at, LocalDateTime.now())}", DeviceUndo("event_move", eventId = id, start = oldStart, end = oldEnd))
            else DeviceResult.Failed("Your calendar didn't let Nodel change “${e["title"]}”.")
    }

    private fun deleteEvent(title: String, day: LocalDate?, fallback: Boolean): DeviceResult {
        standIn()?.let { return it }
        if (!(has(Manifest.permission.READ_CALENDAR) && has(Manifest.permission.WRITE_CALENDAR))) return needCalendar(fallback)
        val e = findEvent(title, day) ?: return DeviceResult.Failed("I couldn't find “$title” in your calendar.")
        if (e["repeats"] == "true") return DeviceResult.Failed("“${e["title"]}” repeats, so delete it in your calendar app.")
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.getValue("id").toLong())
        // Everything needed to put it back, for Undo.
        val saved = runCatching {
            context.contentResolver.query(uri, RESTORE_COLUMNS, null, null, null)?.use { c ->
                if (!c.moveToFirst()) null else RESTORE_COLUMNS.withIndex().mapNotNull { (i, col) -> c.getString(i)?.let { col to it } }.toMap()
            }
        }.getOrNull()
        val n = runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0)
        val whenText = DeviceValidator.whenText(LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(e.getValue("begin").toLong()), ZoneId.systemDefault()), LocalDateTime.now())
        return if (n > 0) DeviceResult.Done("Deleted “${e["title"]}” ($whenText)", saved?.let { DeviceUndo("event_restore", event = it) })
            else DeviceResult.Failed("Your calendar didn't let Nodel delete “${e["title"]}”.")
    }

    private suspend fun shareLocation(person: String, fallback: Boolean): DeviceResult {
        val canLocate = has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!canLocate && !fallback) return DeviceResult.NeedsPermission(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            "Nodel reads your location on this phone and puts it in the message. Nodel doesn't send it anywhere; you send the message.", "Send without location")
        val where = if (canLocate) currentLocation() else null
        val text = where?.let { "I'm here: https://maps.google.com/?q=%.5f,%.5f".format(Locale.ROOT, it.latitude, it.longitude) }.orEmpty()
        var number = numberOf(person)
        if (number == null && has(Manifest.permission.READ_CONTACTS)) number = lookupPhone(person)
        start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number.orEmpty()))).putExtra("sms_body", text))
        return DeviceResult.Opened(when {
            where == null && canLocate -> "Opened Messages. The phone couldn't find your location just now, so add it yourself."
            where == null -> "Opened Messages without your location."
            number == null -> "Opened Messages with your location. Pick $person as the recipient, then send."
            else -> "Opened Messages with your location for $person. You send it."
        })
    }

    @android.annotation.SuppressLint("MissingPermission")   // checked by the caller
    private suspend fun currentLocation(): android.location.Location? {
        val lm = context.getSystemService(LocationManager::class.java)
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { lm.isProviderEnabled(it) }
            ?: return null
        val fresh = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<android.location.Location?> { cont ->
                val cancel = android.os.CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                lm.getCurrentLocation(provider, cancel, context.mainExecutor) { cont.resume(it) }
            }
        }
        return fresh ?: lm.getLastKnownLocation(provider)
    }

    private fun torch(on: Boolean): DeviceResult {
        val cm = context.getSystemService(CameraManager::class.java)
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        val id = ids.firstOrNull { val c = cm.getCameraCharacteristics(it)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true && c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            ?: ids.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return DeviceResult.Failed("This phone has no flashlight.")
        return try {
            cm.setTorchMode(id, on)
            DeviceResult.Done(if (on) "Flashlight on" else "Flashlight off", DeviceUndo("torch", torchOn = !on))
        } catch (e: Exception) { DeviceResult.Failed("The camera is busy, so the flashlight can't be switched right now.") }
    }

    private fun createEvent(p: DevicePlan, fallback: Boolean): DeviceResult {
        standIn()?.let { return it }
        val zone = ZoneId.systemDefault()
        val startMs = p.at!!.atZone(zone).toInstant().toEpochMilli(); val endMs = p.end!!.atZone(zone).toInstant().toEpochMilli()
        val canWrite = has(Manifest.permission.WRITE_CALENDAR) && has(Manifest.permission.READ_CALENDAR)
        if (!canWrite && !fallback) return DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            "Nodel needs calendar access to add the event for you. Your calendar stays on this phone.", "Use the Calendar app instead")
        if (canWrite) {
            val calId = writableCalendar()
            if (calId != null) {
                val v = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calId); put(CalendarContract.Events.TITLE, p.text["title"])
                    put(CalendarContract.Events.DTSTART, startMs); put(CalendarContract.Events.DTEND, endMs)
                    put(CalendarContract.Events.EVENT_TIMEZONE, zone.id); p.text["place"]?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
                    put(CalendarContract.Events.DESCRIPTION, "Added by Nodel")
                }
                val uri = runCatching { context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) }.getOrNull()
                if (uri != null) return DeviceResult.Done("Added “${p.text["title"]}” to your calendar", DeviceUndo("event", eventId = ContentUris.parseId(uri)))
            }
        }
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs).putExtra(CalendarContract.Events.TITLE, p.text["title"])
        p.text["place"]?.let { i.putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
        return if (start(i)) DeviceResult.Opened("Opened your calendar with the event filled in. Tap save there.") else DeviceResult.Failed("No calendar app found.")
    }

    private fun writableCalendar(): Long? = runCatching {
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
            "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}",
            null, "${CalendarContract.Calendars.IS_PRIMARY} DESC")?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }.getOrNull()

    private suspend fun readCalendar(p: DevicePlan): DeviceResult {
        val day = p.day!!
        val read = calendar.events(day, day) ?: return DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CALENDAR),
            "Nodel needs calendar access to read your calendar. Nothing from it leaves this phone.", "Not now")
        // An event with no end (the stand-in's may have none) ends when it starts, or at the end of its day if all-day.
        val events = read.map { e -> CalEvent(e.title, e.start, e.end ?: if (e.allDay) e.start.plusDays(1) else e.start, e.allDay, e.location) }
        val now = LocalDateTime.now()
        val dayWord = DeviceValidator.dayWord(day, now)
        if (p.tool == DeviceTool.READ_CALENDAR)
            return DeviceResult.Done(if (events.isEmpty()) "Nothing in your calendar $dayWord" else "${events.size} ${if (events.size == 1) "event" else "events"} $dayWord", events = events)
        // Free time: gaps of at least p.seconds between the plan's hours (8:00 to 20:00, or the part of the day asked about),
        // from now if today.
        val opens = day.atTime(p.text["from"]?.toIntOrNull() ?: 8, 0)
        var cursor = maxOf(opens, if (day == now.toLocalDate()) now.withSecond(0).withNano(0).plusMinutes((15 - now.minute % 15).toLong() % 15) else opens)
        val endOfDay = day.atStartOfDay().plusHours((p.text["to"]?.toIntOrNull() ?: 20).toLong())
        val free = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        events.filter { !it.allDay }.forEach { e ->
            if (e.start.isAfter(cursor) && java.time.Duration.between(cursor, minOf(e.start, endOfDay)).seconds >= (p.seconds ?: 1800)) free += cursor to minOf(e.start, endOfDay)
            if (e.end.isAfter(cursor)) cursor = e.end
        }
        if (endOfDay.isAfter(cursor) && java.time.Duration.between(cursor, endOfDay).seconds >= (p.seconds ?: 1800)) free += cursor to endOfDay
        return DeviceResult.Done(if (free.isEmpty()) "No free time $dayWord" else "Free $dayWord", free = free)
    }

    private companion object {
        // "50.820800,-0.145200": a saved place's coordinates, as PlaceFinder gives them.
        val COORDS = Regex("^-?\\d+(?:\\.\\d+)?,-?\\d+(?:\\.\\d+)?$")
        val TIME: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("h:mm a", Locale.UK)
        val MUSIC_APPS = mapOf("spotify" to "com.spotify.music", "youtube music" to "com.google.android.apps.youtube.music",
            "yt music" to "com.google.android.apps.youtube.music", "apple music" to "com.apple.android.music", "deezer" to "deezer.android.app",
            "soundcloud" to "com.soundcloud.android", "amazon music" to "com.amazon.mp3", "tidal" to "com.aspiro.tidal")
        val RESTORE_COLUMNS = arrayOf(CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND, CalendarContract.Events.EVENT_TIMEZONE, CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.ALL_DAY)
        val LONG_COLUMNS = setOf(CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND, CalendarContract.Events.ALL_DAY)
    }

    private fun numberOf(s: String) = s.takeIf { Regex("^[+\\d][\\d ()-]{5,}$").matches(it.trim()) }?.replace(Regex("[^+\\d]"), "")

    private fun needContacts(who: String) = DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CONTACTS),
        "Nodel looks up $who in your contacts on this phone. Contacts are never sent anywhere.", "Continue without contacts")

    /** Contact lookups stay on the phone (R31.6). Caller checks READ_CONTACTS first; null = not found. */
    private fun lookupPhone(name: String): String? {
        return runCatching {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(name)),
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.TYPE), null, null, null)?.use { c ->
                val all = buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) }
                (all.firstOrNull { it.second == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE } ?: all.firstOrNull())?.first
            }
        }.getOrNull()
    }

    private fun lookupEmail(name: String): String? {
        return runCatching {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI, Uri.encode(name)),
                arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    /** Opens a link: in the named browser if it's installed, else wherever Android sends it; [alt] if the first link has no handler. */
    private fun view(url: String, alt: String?, browser: String?): Boolean {
        val pkg = WebTargets.browserPackage(browser)
        fun open(u: String) = (pkg != null && u.startsWith("http") && start(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(pkg))) ||
            start(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
        return open(url) || (alt != null && open(alt))
    }

    private fun openApp(name: String): DeviceResult {
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        fun key(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val k = key(name)
        val best = apps.firstOrNull { key(it.first) == k } ?: apps.firstOrNull { key(it.first).startsWith(k) }
            ?: apps.firstOrNull { k.length >= 3 && key(it.first).contains(k) }
            // Not installed, but a well-known site ("open Wikipedia"): open the website instead.
            ?: return WebTargets.site(name)?.let { t -> if (view(t.url, null, null)) DeviceResult.Opened("${t.label} isn't installed, so I opened its website") else null }
                ?: DeviceResult.Failed("I couldn't find an app called $name.")
        val i = pm.getLaunchIntentForPackage(best.second) ?: return DeviceResult.Failed("${best.first} can't be opened from here.")
        return if (start(i)) DeviceResult.Opened("Opened ${best.first}") else DeviceResult.Failed("Couldn't open ${best.first}.")
    }
}
