package app.nodel.memory.sources

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The user's calendar, for memory: each event from [pastDays] ago to [aheadDays] ahead, as one line the user wrote,
 * e.g. "Calendar: Dinner with Anna at Gion, Friday 5 December 2026, 19:00–21:00." (a calendar is the user's own
 * plan, so the author is the user). A repeating event is one item per time it happens. An event about health is learned
 * on the phone only. Read on this phone only, with the calendar permission; without it, nothing changes in memory.
 *
 * @param maxEvents The most events taken, nearest first, e.g. 200 (each is one learning call).
 */
class CalendarConnector(
    private val context: Context,
    private val pastDays: Long = 30,
    private val aheadDays: Long = 60,
    private val maxEvents: Int = 200,
) : Connector {
    override val prefix = PREFIX

    override suspend fun items(): List<SourceItem>? {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.OWNER_ACCOUNT, CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
        return withContext(Dispatchers.IO) {
            runCatching {
                CalendarContract.Instances.query(context.contentResolver, cols,
                    now.minusDays(pastDays).toInstant().toEpochMilli(), now.plusDays(aheadDays).toInstant().toEpochMilli())?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            // A public holidays calendar isn't the user's life: learned, "Guru Nanak Jayanti" became a person.
                            if (holidays(c.getString(6), c.getString(7))) continue
                            val title = c.getString(1)?.trim().orEmpty().ifEmpty { continue }
                            val begin = c.getLong(2); val end = c.getLong(3)
                            val place = c.getString(4)?.trim()?.takeIf { it.isNotEmpty() }
                            add(Event(c.getLong(0), title, begin, end, place, c.getInt(5) == 1))
                        }
                    }
                }
            }.getOrNull()
        }?.sortedBy { kotlin.math.abs(it.begin - now.toInstant().toEpochMilli()) }?.take(maxEvents)?.map { e ->
            SourceItem(
                id = "$PREFIX${e.id}-${e.begin}",
                text = text(e.title, e.place, e.begin, e.end, e.allDay, zone),
                kind = "event",
                title = e.title,
            )
        }
    }

    private data class Event(val id: Long, val title: String, val begin: Long, val end: Long, val place: String?, val allDay: Boolean)

    companion object {
        const val PREFIX = "event-"

        /**
         * Whether a calendar is a public one of holidays (Google's "Holidays in India", a phone's "Public holidays"), which
         * memory doesn't learn from: its days aren't about the user, and their names were taken for people.
         *
         * @param owner The calendar's owner account, e.g. "en.indian#holiday@group.v.calendar.google.com".
         * @param name The calendar's name, e.g. "Holidays in India".
         */
        fun holidays(owner: String?, name: String?): Boolean =
            owner?.contains("#holiday@", ignoreCase = true) == true || owner?.endsWith("holiday@group.v.calendar.google.com", ignoreCase = true) == true ||
                name?.let { Regex("(?i)\\bholidays?\\b").containsMatchIn(it) } == true
        private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)
        private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

        /**
         * One event as the line memory reads.
         *
         * @return e.g. "Calendar: Dinner with Anna at Gion, Friday 5 December 2026, 19:00–21:00.", or for an all-day
         *     event "Calendar: Anna's birthday, Friday 5 December 2026 (all day)."
         */
        fun text(title: String, place: String?, begin: Long, end: Long, allDay: Boolean, zone: ZoneId): String {
            // An all-day event is stored at midnight UTC: read its day there, or it can land on the day before.
            val start = Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneId.of("UTC") else zone)
            val stop = Instant.ofEpochMilli(end).atZone(if (allDay) ZoneId.of("UTC") else zone)
            val where = place?.let { " at $it" }.orEmpty()
            val time = when {
                allDay -> " (all day)"
                end <= begin -> ", ${start.format(TIME)}"
                stop.toLocalDate() == start.toLocalDate() -> ", ${start.format(TIME)}–${stop.format(TIME)}"
                else -> ", ${start.format(TIME)} until ${stop.format(DAY)} ${stop.format(TIME)}"
            }
            return "Calendar: ${title.trimEnd('.')}$where, ${start.format(DAY)}$time."
        }
    }
}
