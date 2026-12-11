package app.nodel.core.time

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * One event in the phone's calendar.
 *
 * @param start When it starts; for an all-day event, the day at midnight.
 * @param end When it ends; null when the calendar doesn't say.
 * @param allDay True for an all-day event, which has no time.
 * @param location Where, as the calendar has it; null when it doesn't say.
 */
data class CalendarEvent(val title: String, val start: LocalDateTime, val end: LocalDateTime?, val allDay: Boolean, val location: String?)

/**
 * The phone's calendar for answers: the events between two days, read from Android's calendar when a question needs
 * them and never kept. Plans' answers ([app.nodel.plans.PlansAsk]: "When am I seeing Priya?") and the phone agent's
 * reads ("What's on my calendar tomorrow?", "Am I free on Saturday?") both read it here. Reading needs the user's
 * calendar permission; without it there are no events.
 *
 * A debug build can stand in a made-up calendar ([debugEvents], `--es calendar maya`, Maya's events in
 * `testdata/maya/calendar.jsonl`); while it is set, the phone's own calendar is never read.
 */
class PhoneCalendar(private val context: Context) {
    // Named for Plans, which read the calendar first; kept, so a stand-in already set stays set.
    private val prefs = context.getSharedPreferences("plans_calendar", Context.MODE_PRIVATE)

    /**
     * The stand-in calendar, as JSON lines ([parse]), or null to read the phone's own. Debug builds only set it; while
     * it is set, the phone agent doesn't add, move or delete events in the phone's calendar either.
     */
    var debugEvents: String?
        get() = prefs.getString("debug_events", null)
        set(v) { prefs.edit().apply { if (v == null) remove("debug_events") else putString("debug_events", v) }.apply() }

    /**
     * Returns the events from the start of [from] to the end of [to], earliest first.
     *
     * @return The events, possibly none; null when Nodel may not read the calendar.
     */
    suspend fun events(from: LocalDate, to: LocalDate): List<CalendarEvent>? = withContext(Dispatchers.IO) {
        debugEvents?.let { lines -> return@withContext parse(lines).filter { it.start.toLocalDate() in from..to }.sortedBy { it.start } }
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return@withContext null
        val zone = ZoneId.systemDefault()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val out = mutableListOf<CalendarEvent>()
        runCatching {
            CalendarContract.Instances.query(context.contentResolver, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION), begin, end)?.use { c ->
                while (c.moveToNext()) {
                    val allDay = c.getInt(3) == 1
                    // An all-day event is stored at midnight UTC: its day is the UTC day, wherever the phone is.
                    fun time(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), if (allDay) ZoneOffset.UTC else zone)
                    out += CalendarEvent(c.getString(0)?.takeIf { it.isNotBlank() } ?: continue, time(c.getLong(1)),
                        if (c.isNull(2)) null else time(c.getLong(2)), allDay, c.getString(4)?.takeIf { it.isNotBlank() })
                }
            }
        }
        out.sortedBy { it.start }
    }

    companion object {
        @Serializable
        private data class Line(val title: String, val start: String, val end: String? = null, val all_day: Boolean = false, val location: String? = null)

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Returns the events in [lines], one JSON object a line, e.g.
         * `{"title": "Dinner with Priya", "start": "2026-12-17T19:30", "end": "2026-12-17T21:30", "location": "Priya's"}`;
         * an all-day event has `"all_day": true` and a day as its start. Lines that don't read are left out.
         */
        fun parse(lines: String): List<CalendarEvent> = lines.lineSequence().map { it.trim() }.filter { it.startsWith("{") }.mapNotNull { l ->
            runCatching {
                val e = json.decodeFromString(Line.serializer(), l)
                fun at(s: String) = if (s.length == 10) LocalDate.parse(s).atStartOfDay() else LocalDateTime.parse(s)
                CalendarEvent(e.title, at(e.start), e.end?.let(::at), e.all_day, e.location)
            }.getOrNull()
        }.toList()
    }
}
