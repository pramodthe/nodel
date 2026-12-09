package app.nodel.memory

import android.content.Context

/** The user's memory settings, kept in the app's preferences. */
object MemoryPrefs {
    private const val FILE = "memory"
    private const val CHAT_AT = "chat_saved_at"
    private const val SOURCES = "sources_migrated"
    private const val CALENDAR = "learn_calendar"
    private const val CONTACTS = "learn_contacts"
    private const val CHAT_SESSION = "chat_session"
    private const val VALUE_FACTS = "value_facts"
    private const val ASK_WHO_LINES = "ask_who_lines"
    private const val YOUR_NAME = "your_name"

    /** The user's name, e.g. "Maya Hart", so documents addressed to them are theirs ([YourName]); null until given. */
    fun yourName(context: Context): String? = prefs(context).getString(YOUR_NAME, null)?.takeIf { it.isNotBlank() }

    /** Saves the user's name; blank clears it (what was already folded into the user stays). */
    fun setYourName(context: Context, name: String) = prefs(context).edit().putString(YOUR_NAME, name.trim()).commit()

    /**
     * Returns the memory session the chat writes to now, e.g. "chat-1764501234567": one conversation for memory, as
     * relate-memory has one per chat. "chat" until the chat is first cleared.
     */
    fun chatSession(context: Context): String = prefs(context).getString(CHAT_SESSION, null) ?: NodelMemory.CHAT

    /**
     * Starts a new chat session, because the user cleared the chat: what follows is a new conversation for memory. The
     * old session stays in memory, with the facts learned from it.
     *
     * @return The new session's id, e.g. "chat-1764501234567".
     */
    fun newChatSession(context: Context): String =
        "${NodelMemory.CHAT}-${System.currentTimeMillis()}".also { prefs(context).edit().putString(CHAT_SESSION, it).apply() }

    /**
     * Returns whether memory also stores times, dates, amounts and counts as facts (relate-memory's value facts):
     * "the meeting moved to 4:30 PM" then ends the 3 PM time in the graph, instead of leaving both only in the
     * messages. Off by default, as in relate-memory, which calls them experimental. Read when memory opens.
     */
    fun valueFacts(context: Context): Boolean = prefs(context).getBoolean(VALUE_FACTS, false)

    /** Whether Ask gives LFM3 who-did-what lines under the notes (`retrieval/WhoDidWhat`; an experiment, off by default). */
    fun askWhoLines(context: Context): Boolean = prefs(context).getBoolean(ASK_WHO_LINES, false)

    /** Turns the who-did-what lines on or off (debug: `--ez ask_who_lines true|false`). */
    fun setAskWhoLines(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ASK_WHO_LINES, on).commit()

    /** Turns value facts on or off; it applies the next time memory opens (after Nodel restarts). */
    fun setValueFacts(context: Context, on: Boolean) = prefs(context).edit().putBoolean(VALUE_FACTS, on).commit()

    /**
     * Makes [session] the memory session the chat writes to, e.g. to put one back after the debug evaluation.
     *
     * @param session A session id, e.g. "chat-1764501234567".
     */
    fun useChatSession(context: Context, session: String) = prefs(context).edit().putString(CHAT_SESSION, session).commit()

    /** The time of the newest chat turn already saved to memory (epoch ms); null before the first one. */
    fun chatSavedAt(context: Context): Long? = prefs(context).getLong(CHAT_AT, -1L).takeIf { it >= 0 }

    /** Records that chat turns up to [at] (epoch ms) are in memory. */
    fun setChatSavedAt(context: Context, at: Long) = prefs(context).edit().putLong(CHAT_AT, at).apply()

    /** True once memory has moved from notes saved as chat messages to sources (see SourceMigration). */
    fun sourcesMigrated(context: Context): Boolean = prefs(context).getBoolean(SOURCES, false)

    /** Records that the move to sources is done. */
    fun setSourcesMigrated(context: Context) = prefs(context).edit().putBoolean(SOURCES, true).apply()

    /** True if memory learns from the calendar (see CalendarConnector). Off by default. */
    fun calendar(context: Context): Boolean = prefs(context).getBoolean(CALENDAR, false)

    /** Saves whether memory learns from the calendar; off forgets what it taught at the next sync. */
    fun setCalendar(context: Context, on: Boolean) = prefs(context).edit().putBoolean(CALENDAR, on).apply()

    /** True if memory learns from starred contacts (see ContactsConnector). Off by default. */
    fun contacts(context: Context): Boolean = prefs(context).getBoolean(CONTACTS, false)

    /** Saves whether memory learns from starred contacts; off forgets what they taught at the next sync. */
    fun setContacts(context: Context, on: Boolean) = prefs(context).edit().putBoolean(CONTACTS, on).apply()

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
