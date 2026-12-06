package app.brain2.agent.device

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.Source
import app.brain2.core.ai.fillPrompt
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What the device agent sends to the phone's model: structured output.

/** The device agent's prompts, versioned. */
object DevicePrompts {
    const val DEVICE_VERSION = "device.v5"

    /** One phone action: what it does (all d1 reads) and the fields it needs (for the language model). */
    data class Help(val what: String, val fields: String)

    /** Every phone action, by tool id: one list for d1's options and the language model's prompts. */
    val TOOLS: Map<String, Help> = linkedMapOf(
        "turn_on_flashlight" to Help("Turn the flashlight (torch) on: the user wants light.", ""),
        "turn_off_flashlight" to Help("Turn the flashlight (torch) off.", ""),
        "set_timer" to Help("Start a countdown timer for a length of time from now (\"10 minutes\", \"for 3 minutes\").", "duration = how long."),
        "set_alarm" to Help("Set an alarm clock for a clock time (\"at 7\", \"6:30 tomorrow\").", "time = when; title = what it is for."),
        "show_alarms" to Help("Open the list of alarms and timers.", ""),
        "create_calendar_event" to Help("Put a new event in the calendar.", "title; time = when it starts; duration; place."),
        "read_calendar" to Help("Say what is in the calendar on a day.", "time = the day."),
        "find_free_time" to Help("Find free time in the calendar on a day.", "time = the day; duration = how long."),
        "create_contact" to Help("Save a new contact.", "person = the name; message = phone number or email if given."),
        "call" to Help("Phone someone.", "person = who to call."),
        "send_message" to Help("Send a text message, also to ask or tell a person something (\"ask Rosa if…\", \"tell Tom…\").", "person = who; message = the words to send."),
        "send_email" to Help("Write an email.", "person = who; title = subject; message = body."),
        "show_map" to Help("Show a place on the map.", "place = what to show."),
        "get_directions" to Help("Get directions to a place.", "place = destination; option = driving, walking, bicycling or transit."),
        "open_wifi_settings" to Help("Open the Wi-Fi settings.", ""),
        "open_settings" to Help("Open a settings page (Wi-Fi, Bluetooth, internet, volume, NFC, battery, display or location).", "option = which panel."),
        "control_media" to Help("Play, pause or skip what is playing.", "option = play, pause, next or previous."),
        "set_volume" to Help("Change the volume.", "option = up, down, mute, unmute or max; sound = media, ringtone, alarm or notification."),
        "open_app" to Help("Open an app.", "app = the app's name."),
        "take_photo" to Help("Open the camera to take a photo.", ""),
        "open_website" to Help("Open a web page.", "place = the web address or the site's name; option = the browser, if said."),
        "search_in_app" to Help("Search inside an app or site (YouTube, Spotify, Amazon, Google, the web).", "app = which one; title = what to search for."),
        "vibrate_phone" to Help("Make the phone buzz.", "duration = how long, if said."),
        "ring_phone" to Help("Ring the phone loudly so the user can find it.", ""),
        "set_ringer_mode" to Help("Switch the phone to ring, vibrate or silent.", "option = ring, vibrate or silent."),
        "battery_status" to Help("Say how much battery is left and whether it is charging.", ""),
        "dismiss_alarm" to Help("Turn off an alarm.", "time = which one, if said."),
        "snooze_alarm" to Help("Snooze the ringing alarm.", "duration = how long."),
        "record_video" to Help("Open the camera to record a video.", ""),
        "play_music" to Help("Play music.", "title = the song, artist, album or playlist; app = the music app, if said."),
        "share_text" to Help("Share some words through another app.", "message = what to share (\"that\" for your last answer); person = who, if said."),
        "copy_text" to Help("Copy some words.", "message = what to copy (\"that\" for your last answer)."),
        "lookup_contact" to Help("Look up a contact's phone number or email.", "person = whose details; option = number or email."),
        "set_flashlight_brightness" to Help("Make the flashlight brighter or dimmer.", "option = low, medium, high, brighter, dimmer or a percentage."),
        "do_not_disturb" to Help("Turn do not disturb on or off.", "option = on or off; time = until when, if said."),
        "set_brightness" to Help("Change the screen brightness.", "option = up, down, max, min or a percentage."),
        "set_auto_rotate" to Help("Turn the screen's auto-rotate on or off.", "option = on or off."),
        "move_calendar_event" to Help("Move an event already in the calendar to a new time.", "title = which event; time = the new time."),
        "delete_calendar_event" to Help("Delete an event from the calendar.", "title = which event; time = which day, if said."),
        "share_location" to Help("Send the user's current location to someone.", "person = who."),
    )

    /** "none": not an action, so d1 can say so. */
    const val NONE = "none"
    private const val NONE_HELP = "Not something to do on the phone: a question, something to remember, or anything else."

    /** The rules both models read, for the choices that are easy to get wrong. */
    private const val RULES = "set_timer is for a length of time from now (\"in 10 minutes\", \"for 3 minutes\"); set_alarm is for " +
        "a clock time (\"at 7\", \"6:30\"). Asking or telling a person something (\"ask Rosa if…\", \"tell Tom…\", " +
        "\"let Priya know…\") is send_message, never a calendar tool. A complaint about the screen, the sound or the light " +
        "means changing that setting."

    /** d1's question: which action the request asks for. */
    const val D1_QUESTION = "Which action on the phone does the user ask for? $RULES"

    /** d1's options: each action with what it does, and [NONE]. */
    fun d1Options(): Map<String, String> = TOOLS.mapValues { it.value.what } + (NONE to NONE_HELP)

    /** Device actions with the phone's model (structured output). Times and durations are copied, never computed. */
    fun device(request: String, today: String): String = fillPrompt("""
        You turn ONE request into an action on the user's Android phone. Today is {{today}}.
        Tools:
        {{tools}}
        - none: the request is not something to do on the phone.
        {{rules}}
        Copy names, places, times, durations and message words exactly as the user wrote them. Never compute dates.

        Request: {{request}}
    """, "request" to request, "today" to today, "rules" to RULES,
        "tools" to TOOLS.entries.joinToString("\n") { (id, h) -> "- $id: ${h.what}" + if (h.fields.isEmpty()) "" else " ${h.fields}" })

    /** The fields of one chosen action (d1 chose it), for the phone's model to fill from the request. */
    fun args(request: String, today: String, tool: String): String = fillPrompt("""
        The user asked their Android phone for something, and Nodel will do this: {{tool}}: {{what}}
        Fill in its fields from the request: {{fields}} Today is {{today}}.
        Copy names, places, times, durations and message words exactly as the user wrote them. Never compute dates.
        Leave the other fields null. If something the action needs is missing, ask one short question in clarification.

        Request: {{request}}
    """, "request" to request, "today" to today, "tool" to tool, "what" to (TOOLS[tool]?.what ?: ""),
        "fields" to (TOOLS[tool]?.fields ?: ""))
}

/**
 * The phone's model gets no native function calling here (structured output is more reliable on a small model), so device actions use
 * structured output: one tool name plus flat, copied arguments. The validator resolves everything on the phone.
 */
@Serializable
@Generable(description = "One action to take on the user's Android phone")
data class DeviceIntent(
    @Guide(description = "One of: turn_on_flashlight, turn_off_flashlight, set_timer, set_alarm, show_alarms, create_calendar_event, read_calendar, find_free_time, create_contact, call, send_message, send_email, show_map, get_directions, open_wifi_settings, open_settings, control_media, set_volume, open_app, take_photo, open_website, search_in_app, vibrate_phone, ring_phone, set_ringer_mode, battery_status, dismiss_alarm, snooze_alarm, record_video, play_music, share_text, copy_text, lookup_contact, set_flashlight_brightness, do_not_disturb, set_brightness, set_auto_rotate, move_calendar_event, delete_calendar_event, share_location, none")
    val tool: String,
    @Guide(description = "The title of a calendar event, the subject of an email, what a timer or alarm is for, or what to search for. Null if none.")
    val title: String? = null,
    @Guide(description = "When, copied exactly as the user said it (e.g. 'tomorrow at 1pm', '6:30', 'Friday'). Never compute a date. Null if none.")
    val time: String? = null,
    @Guide(description = "How long, copied exactly as said (e.g. '10 minutes', '2 hours'). Null if none.")
    val duration: String? = null,
    @Guide(description = "A person's name, phone number or email address, exactly as written. Null if none.")
    val person: String? = null,
    @Guide(description = "The words of a text message or email body, exactly as the user wants them sent. Null if none.")
    val message: String? = null,
    @Guide(description = "A place, address or destination, or a web address or site name, exactly as written. Null if none.")
    val place: String? = null,
    @Guide(description = "open_settings: wifi, bluetooth, internet, volume, nfc, battery, display or location. control_media: play, pause, next or previous. set_volume: up, down, mute, unmute or max. get_directions: driving, walking, bicycling or transit. Null otherwise. set_ringer_mode: ring, vibrate or silent. do_not_disturb and set_auto_rotate: on or off. set_brightness: up, down, max, min or a percentage. set_flashlight_brightness: low, medium, high, brighter, dimmer or a percentage. lookup_contact: number or email.")
    val option: String? = null,
    @Guide(description = "For open_app: the app's name. For search_in_app: the app or site to search. For play_music: the music app, if said. Null otherwise.")
    val app: String? = null,
    @Guide(description = "For set_volume: which sound, one of media, ringtone, alarm or notification. Null if not said.")
    val sound: String? = null,
    @Guide(description = "If the request is unclear, one short question to ask the user; else null")
    val clarification: String? = null,
)

/**
 * The fields of the action d1 chose, filled by the phone's model from the request. [tool] is kept whatever the model
 * writes in its own tool field.
 */
suspend fun AiClient.deviceArgs(request: String, today: String, tool: String): AiResult<DeviceIntent> =
    onDeviceObject(DeviceIntent.serializer(), DevicePrompts.args(request, today, tool), maxTokens = 200).let { it.copy(value = it.value.copy(tool = tool)) }

/** Device action with the phone's model (raw request, on the phone only): structured output stands in for function calling. */
suspend fun AiClient.deviceIntent(request: String, today: String): AiResult<DeviceIntent> =
    onDeviceObject(DeviceIntent.serializer(), DevicePrompts.device(request, today), maxTokens = 200)

