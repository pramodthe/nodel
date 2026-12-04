package app.brain2.memory

import android.content.Context

/** The user's memory settings, kept in the app's preferences. */
object MemoryPrefs {
    private const val FILE = "memory"
    private const val WHERE = "extractor"
    private const val CHAT_AT = "chat_saved_at"
    private const val SOURCES = "sources_migrated"
    private const val CALENDAR = "learn_calendar"
    private const val CONTACTS = "learn_contacts"
    private const val CHAT_SESSION = "chat_session"
    private const val VALUE_FACTS = "value_facts"
    private const val ONE_AGENT = "one_agent"

    /**
     * Returns the memory session the chat writes to now, e.g. "chat-1764501234567": one conversation for memory, as
     * relate-memory has one per chat. "chat" until the chat is first cleared.
     */
    fun chatSession(context: Context): String = prefs(context).getString(CHAT_SESSION, null) ?: Brain2Memory.CHAT

    /**
     * Starts a new chat session, because the user cleared the chat: what follows is a new conversation for memory. The
     * old session stays in memory, with the facts learned from it.
     *
     * @return The new session's id, e.g. "chat-1764501234567".
     */
    fun newChatSession(context: Context): String =
        "${Brain2Memory.CHAT}-${System.currentTimeMillis()}".also { prefs(context).edit().putString(CHAT_SESSION, it).apply() }

    /**
     * Returns whether memory also stores times, dates, amounts and counts as facts (relate-memory's value facts):
     * "the meeting moved to 4:30 PM" then ends the 3 PM time in the graph, instead of leaving both only in the
     * messages. Off by default, as in relate-memory, which calls them experimental. Read when memory opens.
     */
    fun valueFacts(context: Context): Boolean = prefs(context).getBoolean(VALUE_FACTS, false)

    /**
     * Returns whether the chat is one memory agent (every message to it, as relate-memory's agent) rather than the
     * router with Brain2's agents (phone commands, reminders, health logging, web search, cards). Off by default until
     * those abilities are the one agent's tools.
     */
    fun oneAgent(context: Context): Boolean = prefs(context).getBoolean(ONE_AGENT, false)

    /** Turns the one-agent chat on or off; it applies to the next message. */
    fun setOneAgent(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ONE_AGENT, on).commit()

    /** Turns value facts on or off; it applies the next time memory opens (after Brain2 restarts). */
    fun setValueFacts(context: Context, on: Boolean) = prefs(context).edit().putBoolean(VALUE_FACTS, on).commit()

    /**
     * Makes [session] the memory session the chat writes to, e.g. to put one back after the debug evaluation.
     *
     * @param session A session id, e.g. "chat-1764501234567".
     */
    fun useChatSession(context: Context, session: String) = prefs(context).edit().putString(CHAT_SESSION, session).commit()

    /**
     * Where facts are extracted and memory's questions answered: on the phone (the default), or by the cloud model with
     * names hidden on the phone first. The cloud is used only when the user also saved a Fireworks key. A note that
     * mentions health is always extracted on the phone, whatever this says.
     */
    fun where(context: Context): Brain2ChatModel.Where =
        runCatching { Brain2ChatModel.Where.valueOf(prefs(context).getString(WHERE, null).orEmpty()) }.getOrDefault(Brain2ChatModel.Where.ON_DEVICE)

    /** The time of the newest chat turn already saved to memory (epoch ms); null before the first one. */
    fun chatSavedAt(context: Context): Long? = prefs(context).getLong(CHAT_AT, -1L).takeIf { it >= 0 }

    /** Records that chat turns up to [at] (epoch ms) are in memory. */
    fun setChatSavedAt(context: Context, at: Long) = prefs(context).edit().putLong(CHAT_AT, at).apply()

    /** Saves the user's choice, e.g. `Where.CLOUD`. */
    fun setWhere(context: Context, where: Brain2ChatModel.Where) = prefs(context).edit().putString(WHERE, where.name).apply()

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
