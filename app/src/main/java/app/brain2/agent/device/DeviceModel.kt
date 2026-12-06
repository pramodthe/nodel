package app.brain2.agent.device

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.Schema
import app.brain2.core.ai.Source
import app.brain2.core.ai.fillPrompt
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What the device agent sends to the phone's model: structured output.

/** The device agent's prompts, versioned. */
object DevicePrompts {
    const val DEVICE_VERSION = "device.v6"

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
        "call" to Help("Phone a person (\"call Rosa\", \"ring Mum\").", "person = who to call."),
        "send_message" to Help("Send a text message, also to ask or tell a person something (\"ask Rosa if…\", \"tell Tom…\").", "person = who; message = the words to send."),
        "send_email" to Help("Write an email.", "person = who; title = subject; message = body."),
        "show_map" to Help("Show where a place is, or what is nearby, on the map; not the way there.", "place = what to show."),
        "get_directions" to Help("Get directions or navigate to a place, home included (\"take me to…\", \"how do I get to…\").", "place = destination; option = driving, walking, bicycling or transit."),
        "open_wifi_settings" to Help("Open the Wi-Fi settings.", ""),
        "open_settings" to Help("Open a settings page (Wi-Fi, Bluetooth, internet, volume, NFC, battery, display or location).", "option = which panel."),
        "control_media" to Help("Play, pause, stop or skip the music or video that is playing.", "option = play, pause, next or previous."),
        "set_volume" to Help("Change or mute the volume (\"mute\", \"turn it up\").", "option = up, down, mute, unmute or max; sound = media, ringtone, alarm or notification."),
        "open_app" to Help("Open an app, the camera or clock app included.", "app = the app's name."),
        "take_photo" to Help("Take a photo now (\"take a picture\", \"snap a photo\").", ""),
        "open_website" to Help("Open a web page.", "place = the web address or the site's name; option = the browser, if said."),
        "search_in_app" to Help("Search inside an app or site (YouTube, Spotify, Amazon, Google, the web).", "app = which one; title = what to search for."),
        "vibrate_phone" to Help("Make the phone buzz once, now.", "duration = how long, if said."),
        "ring_phone" to Help("Make this phone ring loudly so the user can find it; not a call to someone.", ""),
        "set_ringer_mode" to Help("Switch the phone to ring, vibrate or silent mode (\"put it on vibrate\", \"silent mode\").", "option = ring, vibrate or silent."),
        "battery_status" to Help("Say how much battery is left and whether it is charging.", ""),
        "dismiss_alarm" to Help("Turn off an alarm.", "time = which one, if said."),
        "snooze_alarm" to Help("Snooze the ringing alarm.", "duration = how long."),
        "record_video" to Help("Open the camera to record a video.", ""),
        "play_music" to Help("Play music.", "title = the song, artist, album or playlist; app = the music app, if said."),
        "share_text" to Help("Share some words through another app.", "message = what to share (\"that\" for your last answer); person = who, if said."),
        "copy_text" to Help("Copy some words.", "message = what to copy (\"that\" for your last answer)."),
        "lookup_contact" to Help("Look up a contact's phone number or email.", "person = whose details; option = number or email."),
        "set_flashlight_brightness" to Help("Make the flashlight brighter or dimmer.", "option = low, medium, high, brighter, dimmer or a percentage."),
        "do_not_disturb" to Help("Turn do not disturb on or off, to hold calls and notifications for a while.", "option = on or off; time = until when, if said."),
        "set_brightness" to Help("Change the screen brightness.", "option = up, down, max, min or a percentage."),
        "set_auto_rotate" to Help("Turn the screen's auto-rotate on or off.", "option = on or off."),
        "move_calendar_event" to Help("Move an event already in the calendar to a new time.", "title = which event; time = the new time."),
        "delete_calendar_event" to Help("Delete an event from the calendar.", "title = which event; time = which day, if said."),
        "share_location" to Help("Send the user's current location to someone.", "person = who."),
    )

    /**
     * The closed choice some actions have (their option field), each value with what it means, for d1 to choose:
     * a small model left these empty and asked ("Play, pause, next or previous?" for "Stop the music"). [UNSAID] means
     * the request doesn't say, and leaves the field to the language model or empty.
     */
    val OPTIONS: Map<String, Map<String, String>> = mapOf(
        "control_media" to mapOf("play" to "Start or resume playing.", "pause" to "Pause or stop what is playing.",
            "next" to "Skip to the next track.", "previous" to "Go back to the previous track."),
        "set_volume" to mapOf("up" to "Louder.", "down" to "Quieter.", "mute" to "Silence the sound.",
            "unmute" to "Turn the sound back on.", "max" to "As loud as it goes."),
        "set_ringer_mode" to mapOf("ring" to "Ring normally.", "vibrate" to "Vibrate, without ringing.",
            "silent" to "No ringing and no vibration."),
        "do_not_disturb" to mapOf("on" to "Turn do not disturb on.", "off" to "Turn do not disturb off."),
        "set_auto_rotate" to mapOf("on" to "Turn auto-rotate on.", "off" to "Turn auto-rotate off."),
        "set_brightness" to mapOf("up" to "Brighter.", "down" to "Dimmer.", "max" to "As bright as it goes.",
            "min" to "As dim as it goes.", UNSAID to "A level given as a number or percentage."),
        "set_flashlight_brightness" to mapOf("low" to "Low.", "medium" to "Medium.", "high" to "High.",
            "brighter" to "Brighter than now.", "dimmer" to "Dimmer than now.", UNSAID to "A level given as a number or percentage."),
        "get_directions" to mapOf("driving" to "By car.", "walking" to "On foot.", "bicycling" to "By bike.",
            "transit" to "By bus, train or other public transport.", UNSAID to "The request doesn't say how."),
        "lookup_contact" to mapOf("number" to "Their phone number.", "email" to "Their email address."),
        "open_settings" to mapOf("wifi" to "Wi-Fi.", "bluetooth" to "Bluetooth.", "internet" to "Mobile data, the internet or airplane mode.",
            "volume" to "Sound and volume.", "nfc" to "NFC.", "battery" to "Battery.", "display" to "The display or screen.",
            "location" to "Location."),
    )

    /** The value of an [OPTIONS] choice that means the request doesn't say. */
    const val UNSAID = "unsaid"

    /** d1's question for an action's closed choice. */
    const val OPTION_QUESTION = "Which of these does the user want?"

    /**
     * Actions whose only field is their closed choice, with no free value (a percentage) either: d1 decides them whole,
     * without the language model.
     */
    val OPTION_ONLY = setOf("control_media", "set_ringer_mode", "set_auto_rotate", "open_settings")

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

    /**
     * The fields of the action d1 chose, for the phone's model to fill from the request: the whole tool list (with it,
     * LFM3 fills fields far better than shown one action alone, which made it leave them empty and ask), and the action.
     */
    fun args(request: String, today: String, tool: String): String =
        device(request, today) + "\nNodel will do this action: $tool. Fill in its fields."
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
    onDeviceObject(DeviceIntent.serializer(), DevicePrompts.args(request, today, tool), maxTokens = 200,
        grammar = withTool(Schema.grammar(DeviceIntent.serializer().descriptor), tool)).let { it.copy(value = it.value.copy(tool = tool)) }

/**
 * [grammar] with its tool field narrowed to [tool], so the model fills in the fields of the action d1 chose instead of
 * choosing another (or none, and leaving every field empty).
 */
internal fun withTool(grammar: String, tool: String): String =
    grammar.replaceFirst(Regex("""("\\"tool\\":" ws )\("\\"[a-z_]+\\""(?: \| "\\"[a-z_]+\\"")*\)"""), "$1\"\\\\\"$tool\\\\\"\"")

/** Device action with the phone's model (raw request, on the phone only): structured output stands in for function calling. */
suspend fun AiClient.deviceIntent(request: String, today: String): AiResult<DeviceIntent> =
    onDeviceObject(DeviceIntent.serializer(), DevicePrompts.device(request, today), maxTokens = 200)

