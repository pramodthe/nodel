package app.brain2.agent.device

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Tiers (spec/agent-architecture.md §3.5):
 *  T0 runs at once (harmless, reversible or read-only),
 *  T1 one tap to confirm, then Brain2 does it,
 *  T2 Brain2 opens the app prefilled and the user finishes (calls, messages, email, new contacts). Brain2 never sends.
 */
enum class Tier { T0, T1, T2 }

data class Param(val name: String, val description: String, val required: Boolean = false)

/**
 * The device tool registry: the single definition that the rules, Needle, the on-device LLM, the cloud tier and the
 * validator all read. The same definitions become Needle's tool set and the cloud tier's OpenAI-format tools.
 */
enum class DeviceTool(val id: String, val tier: Tier, val description: String, val label: String, val params: List<Param> = emptyList()) {
    FLASHLIGHT_ON("turn_on_flashlight", Tier.T0, "Turns the flashlight on.", "Flashlight"),
    FLASHLIGHT_OFF("turn_off_flashlight", Tier.T0, "Turns the flashlight off.", "Flashlight"),
    SET_TIMER("set_timer", Tier.T0, "Starts a countdown timer.", "Timer", listOf(
        Param("duration", "How long, copied as the user said it, e.g. '10 minutes'.", true),
        Param("label", "What the timer is for, if said."))),
    SET_ALARM("set_alarm", Tier.T1, "Sets an alarm on the phone's clock.", "Alarm", listOf(
        Param("time", "When the alarm should ring, copied as the user said it, e.g. '6:30 tomorrow'.", true),
        Param("label", "What the alarm is for, if said."))),
    SHOW_ALARMS("show_alarms", Tier.T0, "Opens the list of alarms and timers.", "Alarms"),
    CREATE_EVENT("create_calendar_event", Tier.T1, "Creates a new calendar event.", "Calendar", listOf(
        Param("title", "The title of the event.", true),
        Param("datetime", "When it starts, copied as the user said it, e.g. 'tomorrow at 1pm'.", true),
        Param("duration", "How long it lasts, if said, e.g. '2 hours'."),
        Param("place", "Where it is, if said."))),
    READ_CALENDAR("read_calendar", Tier.T0, "Shows the calendar events on a day.", "Calendar", listOf(
        Param("day", "Which day, copied as the user said it, e.g. 'tomorrow' or 'Friday'. Today if not said."))),
    FREE_TIME("find_free_time", Tier.T0, "Finds free time in the calendar on a day.", "Free time", listOf(
        Param("day", "Which day, copied as the user said it. Today if not said."),
        Param("duration", "How long a gap is needed, if said, e.g. '1 hour'."))),
    CREATE_CONTACT("create_contact", Tier.T2, "Creates a contact in the phone's contact list.", "New contact", listOf(
        Param("first_name", "The first name of the contact.", true),
        Param("last_name", "The last name of the contact."),
        Param("phone_number", "The phone number of the contact."),
        Param("email", "The email address of the contact."))),
    CALL("call", Tier.T2, "Opens the phone dialler to call a person or a number.", "Call", listOf(
        Param("person", "Who to call: a name or a phone number.", true))),
    SEND_MESSAGE("send_message", Tier.T2, "Writes a text message for the user to send.", "Text message", listOf(
        Param("person", "Who to text: a name or a phone number.", true),
        Param("message", "The message text.", true))),
    SEND_EMAIL("send_email", Tier.T2, "Sends an email.", "Email", listOf(
        Param("to", "The email address of the recipient, or their name.", true),
        Param("subject", "The subject of the email.", true),
        Param("body", "The body of the email."))),
    SHOW_MAP("show_map", Tier.T0, "Shows a location on the map.", "Map", listOf(
        Param("query", "The location to search for. May be the name of a place, a business, or an address.", true))),
    DIRECTIONS("get_directions", Tier.T0, "Opens directions to a place in Maps.", "Directions", listOf(
        Param("destination", "Where to go.", true),
        Param("mode", "One of: driving, walking, bicycling, transit. Driving if not said."))),
    OPEN_WIFI("open_wifi_settings", Tier.T0, "Opens the Wi-Fi settings.", "Wi-Fi"),
    OPEN_SETTINGS("open_settings", Tier.T0, "Opens a settings panel on the phone.", "Settings", listOf(
        Param("panel", "One of: wifi, bluetooth, internet, volume, nfc, battery, display, location, settings.", true))),
    MEDIA("control_media", Tier.T0, "Plays, pauses or skips the music or video that is playing.", "Media", listOf(
        Param("action", "One of: play, pause, next, previous.", true))),
    VOLUME("set_volume", Tier.T0, "Changes the media volume.", "Volume", listOf(
        Param("action", "One of: up, down, mute, unmute, max.", true))),
    OPEN_APP("open_app", Tier.T0, "Opens an app on the phone.", "Open app", listOf(
        Param("app", "The app's name.", true))),
    TAKE_PHOTO("take_photo", Tier.T0, "Takes a photo and keeps it as a note.", "Photo");

    companion object {
        fun of(id: String?) = id?.trim()?.lowercase()?.let { s -> entries.firstOrNull { it.id == s } }
    }
}

/** Which component understood the request (shown under the result, and recorded in the audit log). */
enum class Engine(val label: String) {
    RULES("Understood on this phone by rules"),
    NEEDLE("Understood on this phone by Cactus Needle"),
    LOCAL_LLM("Understood on this phone by Qwen on the NPU"),
    CLOUD("Understood in the cloud (Fireworks) · names hidden"),
}

/** A proposed call, before validation. Argument values are strings exactly as the model or rule produced them. */
data class DeviceCall(val tool: DeviceTool, val args: Map<String, String>, val engine: Engine) {
    fun arg(name: String) = args[name]?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
}

/** A validated, executable plan: dates and durations resolved on the phone, ready for the executor. */
data class DevicePlan(
    val tool: DeviceTool,
    val engine: Engine,
    val tier: Tier,
    val summary: String,
    val detail: String? = null,
    val at: LocalDateTime? = null,
    val end: LocalDateTime? = null,
    val day: LocalDate? = null,
    val seconds: Int? = null,
    val text: Map<String, String> = emptyMap(),
    /** A clock alarm can only ring at the next occurrence of a time; anything else becomes a Brain2 reminder. */
    val asReminder: Boolean = false,
)

sealed interface Understanding {
    data class Ready(val plan: DevicePlan) : Understanding
    data class Clarify(val question: String, val engine: Engine) : Understanding
    /** Nothing on the phone could turn this into a valid call; the cloud may be offered (with consent). */
    data class NotUnderstood(val reason: String) : Understanding
}
