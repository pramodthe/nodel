package app.brain2.agent.device

import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.ai.AiResult
import app.brain2.core.ai.Source
import app.brain2.core.ai.fillPrompt
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.ai.Generable
import app.brain2.core.ai.Guide
import kotlinx.serialization.Serializable

// What the device agent sends to its models: structured output from Qwen on the phone, or function calling in the cloud.

/** The device agent's prompts, versioned. */
object DevicePrompts {
    const val DEVICE_VERSION = "device.v4"

    /** Device actions with Qwen (structured output). Times and durations are copied, never computed. */
    fun device(request: String, today: String): String = fillPrompt("""
        You turn ONE request into an action on the user's Android phone. Today is {{today}}.
        Tools:
        - turn_on_flashlight / turn_off_flashlight: the torch or light.
        - set_timer: a countdown. duration = how long.
        - set_alarm: an alarm clock. time = when; title = what it is for.
        - show_alarms: open the alarms list.
        - create_calendar_event: title, time (when it starts), duration, place.
        - read_calendar: what is on a day. time = the day.
        - find_free_time: free gaps on a day. time = the day; duration = how long.
        - create_contact: person = the name; message = phone number or email if given.
        - call: person = who to call.
        - send_message: a text message. person = who; message = the words to send.
        - send_email: person = who; title = subject; message = body.
        - show_map: place = what to show.
        - get_directions: place = destination; option = driving, walking, bicycling or transit.
        - open_wifi_settings; open_settings: option = which panel.
        - control_media: option = play, pause, next or previous.
        - set_volume: option = up, down, mute, unmute or max; sound = media, ringtone, alarm or notification.
        - open_app: app = the app's name.
        - take_photo.
        - open_website: place = the web address or the site's name; option = the browser, if said.
        - search_in_app: search inside an app or site. app = which one (YouTube, Spotify, Amazon, Google, "web"…); title = what to search for.
        - vibrate_phone: make the phone buzz. duration = how long, if said.
        - ring_phone: ring loudly so the user can find the phone.
        - set_ringer_mode: option = ring, vibrate or silent.
        - battery_status: how much battery is left, whether it is charging.
        - dismiss_alarm: turn off an alarm. time = which one, if said. snooze_alarm: snooze the ringing alarm; duration = how long.
        - record_video: open the camera for a video.
        - play_music: title = the song, artist, album or playlist; app = the music app, if said.
        - share_text: share some words through another app. message = what to share ("that" for your last answer); person = who, if said.
        - copy_text: message = what to copy ("that" for your last answer).
        - lookup_contact: person = whose details; option = number or email.
        - set_flashlight_brightness: option = low, medium, high, brighter, dimmer or a percentage.
        - do_not_disturb: option = on or off; time = until when, if said.
        - set_brightness: screen brightness. option = up, down, max, min or a percentage.
        - set_auto_rotate: option = on or off.
        - move_calendar_event: an event already in the calendar. title = which event; time = the new time.
        - delete_calendar_event: title = which event; time = which day, if said.
        - share_location: person = who to send the user's location to.
        - none: the request is not something to do on the phone.
        Asking or telling a person something ("ask Rosa if…", "tell Tom…", "let Priya know…") is send_message, never a calendar tool.
        Copy names, places, times, durations and message words exactly as the user wrote them. Never compute dates.

        Request: {{request}}
    """, "request" to request, "today" to today)

    /** The cloud fallback for device commands: native function calling over a redacted request. */
    fun deviceCloudSystem(today: String) = "You control the user's Android phone through the given functions. Today is $today. " +
        "Call exactly one function for the request. Copy names (including tokens like [PERSON_1]), places, times, durations and message words " +
        "exactly as written; never compute dates (copy phrases like 'tomorrow at 1pm' as they are)."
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

/** Device action with the phone's model (raw request, on the phone only): structured output stands in for function calling. */
suspend fun AiClient.deviceIntent(request: String, today: String): AiResult<DeviceIntent> =
    onDeviceObject(DeviceIntent.serializer(), DevicePrompts.device(request, today), maxTokens = 200)

/**
 * Cloud function calling (Fireworks, only on the user's tap): the redacted request plus the device tools.
 *
 * @param payload The sealed request.
 * @param tools The device tools in the OpenAI function format.
 * @param system The instructions, with today's date.
 * @return The first call's tool name and its arguments as text (tokens like [PERSON_1] are restored by the caller);
 *   null if the model answered without calling a tool.
 * @throws AiException If there is no key, no network, or the call failed.
 */
suspend fun AiClient.deviceCloud(payload: CloudPayload, tools: kotlinx.serialization.json.JsonArray, system: String): AiResult<Pair<String, Map<String, String>>?> {
    val r = cloudTools(payload, system, tools)
    return AiResult(r.value.toolName?.let { it to r.value.toolArgs }, Source.IN_CLOUD, r.latencyMs)
}
