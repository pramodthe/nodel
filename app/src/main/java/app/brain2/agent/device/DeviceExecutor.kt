package app.brain2.agent.device

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.LocalDateTime
import java.time.ZoneId

data class CalEvent(val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean, val place: String?)

sealed interface DeviceResult {
    /** Brain2 did it. [undo] when Android lets it be reversed. */
    data class Done(val message: String, val undo: DeviceUndo? = null, val events: List<CalEvent>? = null,
                    val free: List<Pair<LocalDateTime, LocalDateTime>>? = null, val clock: Boolean = false) : DeviceResult
    /** Another app is open, prefilled; the user finishes there (T2, or Brain2's fallback). */
    data class Opened(val message: String) : DeviceResult
    data class NeedsPermission(val permissions: List<String>, val why: String, val skipLabel: String) : DeviceResult
    data class Failed(val reason: String) : DeviceResult
    /** Open Brain2's own camera capture (the photo becomes a note). */
    data object OpenCamera : DeviceResult
}

@Serializable data class DeviceUndo(val kind: String, val eventId: Long? = null, val volume: Int? = null, val torchOn: Boolean? = null)

/** Runs validated plans with Android APIs and intents. Never sends, calls or invites: T2 opens the app prefilled. */
class DeviceExecutor(private val context: Context) {
    private fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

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
                if (start(i)) DeviceResult.Done("Timer set for ${DeviceValidator.duration(p.seconds)}", clock = true)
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
                if (start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q)))) ||
                    start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(q))))) DeviceResult.Opened("Opened $q in Maps")
                else DeviceResult.Failed("No maps app found.")
            }
            DeviceTool.DIRECTIONS -> {
                val d = a["destination"].orEmpty()
                val url = "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(d)}&travelmode=${a["mode"] ?: "driving"}"
                if (start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) DeviceResult.Opened("Opened directions to $d") else DeviceResult.Failed("No maps app found.")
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
            DeviceTool.VOLUME -> {
                val am = context.getSystemService(AudioManager::class.java)
                val before = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                when (a["action"]) {
                    "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    "unmute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    else -> am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), AudioManager.FLAG_SHOW_UI)
                }
                val now = am.getStreamVolume(AudioManager.STREAM_MUSIC); val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                DeviceResult.Done(if (a["action"] == "mute") "Media muted" else "Media volume ${now * 100 / max.coerceAtLeast(1)}%", DeviceUndo("volume", volume = before))
            }
            DeviceTool.OPEN_APP -> openApp(a["app"].orEmpty())
            DeviceTool.TAKE_PHOTO -> DeviceResult.OpenCamera
        }
    }

    suspend fun undo(u: DeviceUndo): Boolean = withContext(Dispatchers.IO) {
        when (u.kind) {
            "torch" -> torch(u.torchOn == true) is DeviceResult.Done
            "volume" -> { context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, u.volume ?: 0, AudioManager.FLAG_SHOW_UI); true }
            "event" -> has(Manifest.permission.WRITE_CALENDAR) &&
                context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, u.eventId ?: -1), null, null) > 0
            else -> false
        }
    }

    // ------------------------------------------------------------------ actions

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
        val zone = ZoneId.systemDefault()
        val startMs = p.at!!.atZone(zone).toInstant().toEpochMilli(); val endMs = p.end!!.atZone(zone).toInstant().toEpochMilli()
        val canWrite = has(Manifest.permission.WRITE_CALENDAR) && has(Manifest.permission.READ_CALENDAR)
        if (!canWrite && !fallback) return DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            "Brain2 needs calendar access to add the event for you. Your calendar stays on this phone.", "Use the Calendar app instead")
        if (canWrite) {
            val calId = writableCalendar()
            if (calId != null) {
                val v = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calId); put(CalendarContract.Events.TITLE, p.text["title"])
                    put(CalendarContract.Events.DTSTART, startMs); put(CalendarContract.Events.DTEND, endMs)
                    put(CalendarContract.Events.EVENT_TIMEZONE, zone.id); p.text["place"]?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
                    put(CalendarContract.Events.DESCRIPTION, "Added by Brain2")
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

    private fun readCalendar(p: DevicePlan): DeviceResult {
        if (!has(Manifest.permission.READ_CALENDAR)) return DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CALENDAR),
            "Brain2 needs calendar access to read your calendar. Nothing from it leaves this phone.", "Not now")
        val zone = ZoneId.systemDefault()
        val day = p.day!!
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli(); val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val events = mutableListOf<CalEvent>()
        runCatching {
            CalendarContract.Instances.query(context.contentResolver,
                arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION), from, to)?.use { c ->
                while (c.moveToNext()) events += CalEvent(c.getString(0) ?: "(no title)",
                    LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(1)), zone),
                    LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(2)), zone), c.getInt(3) == 1, c.getString(4)?.takeIf { it.isNotBlank() })
            }
        }
        events.sortBy { it.start }
        val now = LocalDateTime.now()
        val dayWord = DeviceValidator.dayWord(day, now)
        if (p.tool == DeviceTool.READ_CALENDAR)
            return DeviceResult.Done(if (events.isEmpty()) "Nothing in your calendar $dayWord" else "${events.size} ${if (events.size == 1) "event" else "events"} $dayWord", events = events)
        // Free time: gaps of at least p.seconds between 8:00 and 20:00 (from now, if today).
        var cursor = maxOf(day.atTime(8, 0), if (day == now.toLocalDate()) now.withSecond(0).withNano(0).plusMinutes((15 - now.minute % 15).toLong() % 15) else day.atTime(8, 0))
        val endOfDay = day.atTime(20, 0)
        val free = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        events.filter { !it.allDay }.forEach { e ->
            if (e.start.isAfter(cursor) && java.time.Duration.between(cursor, minOf(e.start, endOfDay)).seconds >= (p.seconds ?: 1800)) free += cursor to minOf(e.start, endOfDay)
            if (e.end.isAfter(cursor)) cursor = e.end
        }
        if (endOfDay.isAfter(cursor) && java.time.Duration.between(cursor, endOfDay).seconds >= (p.seconds ?: 1800)) free += cursor to endOfDay
        return DeviceResult.Done(if (free.isEmpty()) "No free time $dayWord" else "Free $dayWord", free = free)
    }

    private fun numberOf(s: String) = s.takeIf { Regex("^[+\\d][\\d ()-]{5,}$").matches(it.trim()) }?.replace(Regex("[^+\\d]"), "")

    private fun needContacts(who: String) = DeviceResult.NeedsPermission(listOf(Manifest.permission.READ_CONTACTS),
        "Brain2 looks up $who in your contacts on this phone. Contacts are never sent anywhere.", "Continue without contacts")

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

    private fun openApp(name: String): DeviceResult {
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        fun key(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val k = key(name)
        val best = apps.firstOrNull { key(it.first) == k } ?: apps.firstOrNull { key(it.first).startsWith(k) }
            ?: apps.firstOrNull { k.length >= 3 && key(it.first).contains(k) } ?: return DeviceResult.Failed("I couldn't find an app called $name.")
        val i = pm.getLaunchIntentForPackage(best.second) ?: return DeviceResult.Failed("${best.first} can't be opened from here.")
        return if (start(i)) DeviceResult.Opened("Opened ${best.first}") else DeviceResult.Failed("Couldn't open ${best.first}.")
    }
}
