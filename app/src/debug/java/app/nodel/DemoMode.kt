package app.nodel

import android.content.Context
import android.util.Log
import app.nodel.memory.MemoryPrefs

/**
 * One switch for a demo on a phone that is used every day: Maya's made-up calendar, place and Health stand in for the
 * owner's, and memory stops learning from the phone's calendar and starred contacts, so nothing of the owner's shows in
 * a demo. Turning it off puts back what was there before.
 *
 * On, it:
 * - keeps whether "Learn from my calendar" and "Learn from starred contacts" were on, then turns both off; memory then
 *   forgets what it learned from them (SourceSync forgets the sources of a connector that is off);
 * - sets Maya's calendar (`maya_calendar.jsonl`, from `testdata/maya/calendar.jsonl`) for Plans and the phone agent;
 * - sets Maya's place in Brighton ([MAYA_HERE]) for "near me";
 * - adds Maya's meals, weights, profile and a week of steps ([DemoHealth]).
 *
 * Off, it removes the three stand-ins and turns the learning switches back to how they were, so memory learns the
 * calendar and contacts again: a few minutes of model work while Nodel is open. Debug builds only (the stand-ins are
 * debug features); `--ez demo_mode true|false`, and You → Demo mode.
 */
object DemoMode {
    /** Maya's place: central Brighton, near her made-up street. */
    const val MAYA_HERE = "50.8270,-0.1400"

    /** True while demo mode is on. */
    fun on(context: Context): Boolean = prefs(context).getBoolean(ON, false)

    /**
     * Turns demo mode on or off; does nothing if it already is.
     *
     * @param on True for Maya's stand-ins, false to put the owner's back.
     * @return What changed, one line for the log and a toast.
     */
    suspend fun set(context: Context, graph: AppGraph, on: Boolean): String {
        if (on == on(context)) return if (on) "Demo mode is already on." else "Demo mode is already off."
        val p = prefs(context)
        val said = if (on) {
            p.edit().putBoolean(WAS_CALENDAR, MemoryPrefs.calendar(context)).putBoolean(WAS_CONTACTS, MemoryPrefs.contacts(context)).apply()
            MemoryPrefs.setCalendar(context, false)
            MemoryPrefs.setContacts(context, false)
            graph.phoneCalendar.debugEvents = context.assets.open("maya_calendar.jsonl").bufferedReader().use { it.readText() }
            graph.maps.debugHere = MAYA_HERE
            val health = runCatching { DemoHealth.fill(graph) }.getOrElse { "no Health (${it.message})" }
            "Demo mode on: Maya's calendar, place and Health ($health); learning from your calendar and contacts paused."
        } else {
            graph.phoneCalendar.debugEvents = null
            graph.maps.debugHere = null
            val health = runCatching { DemoHealth.clear(graph) }.getOrElse { "Health left (${it.message})" }
            MemoryPrefs.setCalendar(context, p.getBoolean(WAS_CALENDAR, false))
            MemoryPrefs.setContacts(context, p.getBoolean(WAS_CONTACTS, false))
            "Demo mode off: your calendar, place and steps again ($health); learning switches as they were."
        }
        p.edit().putBoolean(ON, on).apply()
        // Memory forgets (or learns again) the calendar and contacts.
        graph.syncSources()
        Log.i("NodelDebug", said)
        return said
    }

    private fun prefs(context: Context) = context.getSharedPreferences("demo_mode", Context.MODE_PRIVATE)
    private const val ON = "on"
    private const val WAS_CALENDAR = "was_calendar"
    private const val WAS_CONTACTS = "was_contacts"
}
