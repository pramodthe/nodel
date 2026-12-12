package app.nodel.link

import app.nodel.agent.device.DeviceCall
import app.nodel.agent.device.DevicePlan
import app.nodel.agent.device.DeviceResult
import app.nodel.agent.device.DeviceTool
import app.nodel.agent.device.DeviceValidator
import app.nodel.agent.device.Engine
import app.nodel.agent.device.Tier
import app.nodel.agent.device.Understanding
import java.time.LocalDateTime

/**
 * What Nodel does with an action asked for on the Nodel device: the small desk board (an ESP32) that talks to the hub
 * on the user's computer, which passes phone actions here ([LinkService]).
 *
 * The phone decides, by its own rules, never the hub: every action is checked by [DeviceValidator] as if typed in Ask.
 * - Actions that need no screen ([HANDS_FREE]: the flashlight, ringing the phone to find it, volume, silent mode, the
 *   music) run at once, even with the phone locked, and are written to the activity log as usual.
 * - Every other action waits in a notification: a tap opens Ask with the action's card, where T1 needs a tap to confirm
 *   and T2 opens the app filled in. Nodel never calls, texts, emails or sets an alarm from a voice alone, and Android
 *   doesn't let an app open other apps' screens from the background anyway.
 * - Actions that read the calendar, the contacts or the location ([STAYS_ON_PHONE]) are refused: what the device hears
 *   goes through cloud speech services, and those stay on the phone.
 */
object LinkActions {
    /** Actions that need no screen, so they run straight away. All are T0 (harmless, reversible or read-only). */
    val HANDS_FREE = setOf(
        DeviceTool.FLASHLIGHT_ON, DeviceTool.FLASHLIGHT_OFF, DeviceTool.FLASHLIGHT_LEVEL, DeviceTool.MEDIA,
        DeviceTool.VOLUME, DeviceTool.VIBRATE, DeviceTool.RING, DeviceTool.RINGER_MODE, DeviceTool.BATTERY,
        DeviceTool.DO_NOT_DISTURB, DeviceTool.BRIGHTNESS, DeviceTool.AUTO_ROTATE,
    )

    /** Actions the link refuses: they read or send the calendar, contacts, location or Nodel's last answer. */
    val STAYS_ON_PHONE = setOf(
        DeviceTool.READ_CALENDAR, DeviceTool.FREE_TIME, DeviceTool.LOOKUP_CONTACT, DeviceTool.SHARE_LOCATION,
        DeviceTool.COPY_TEXT, DeviceTool.SHARE_TEXT, DeviceTool.MOVE_EVENT, DeviceTool.DELETE_EVENT,
    )

    /** The Nodel device's "fill the form on my phone" ([app.nodel.form.FormService]): not one of the phone's tools. */
    const val FILL_FORM = "fill_form"

    /** What to do with one asked action. */
    sealed interface Decision {
        /** Offer to fill the form on the screen ([app.nodel.form.FormService.request]). */
        data object Form : Decision
        /** Run [plan] now. */
        data class Run(val plan: DevicePlan) : Decision
        /** Put [plan] in a notification for the user to tap. */
        data class Tap(val plan: DevicePlan) : Decision
        /** Do nothing; tell the hub [text], as [state] ("clarify" or "failed"). */
        data class Say(val state: String, val text: String) : Decision
    }

    /**
     * Decides what to do with an action the hub sent.
     *
     * @param toolId Nodel's id for it, e.g. "ring_phone" or "set_alarm" ([DeviceTool.id]).
     * @param args Its details as the user said them, e.g. mapOf("time" to "6:30 tomorrow").
     * @return [Decision.Form] for [FILL_FORM], [Decision.Run] for a valid hands-free action, [Decision.Tap] for any other valid one, else [Decision.Say]
     *     with Nodel's question ("What time should the alarm ring?") or why not.
     */
    fun decide(toolId: String, args: Map<String, String>, now: LocalDateTime = LocalDateTime.now()): Decision {
        if (toolId == FILL_FORM) return Decision.Form
        val tool = DeviceTool.entries.firstOrNull { it.id == toolId }
            ?: return Decision.Say("failed", "Nodel can't do that from the desk device.")
        if (tool in STAYS_ON_PHONE) return Decision.Say("failed", "That stays on the phone: ask Nodel there.")
        return when (val u = DeviceValidator.validate(DeviceCall(tool, args, Engine.LINKED), now)) {
            is Understanding.Ready ->
                if (u.plan.tool in HANDS_FREE && u.plan.tier == Tier.T0 && !u.plan.asReminder) Decision.Run(u.plan) else Decision.Tap(u.plan)
            is Understanding.Clarify -> Decision.Say("clarify", u.question)
            is Understanding.NotUnderstood -> Decision.Say("failed", u.reason)
        }
    }

    /**
     * What to tell the hub after running a hands-free action.
     *
     * @return The state ("done" or "failed") and a short line, e.g. "done" to "Ringing for 30 seconds".
     */
    fun reply(result: DeviceResult): Pair<String, String> = when (result) {
        is DeviceResult.Done -> "done" to result.message
        is DeviceResult.Opened -> "done" to result.message
        is DeviceResult.NeedsPermission -> "failed" to "Nodel needs a permission on the phone first: open Nodel and allow it."
        is DeviceResult.NeedsAccess -> "failed" to "Nodel needs a switch turned on in the phone's settings first: open Nodel and try there."
        is DeviceResult.Failed -> "failed" to result.reason
        DeviceResult.OpenCamera -> "failed" to "Open Nodel on the phone to take the photo."
    }

    /**
     * What to tell the hub for an action left in a notification.
     *
     * @return E.g. "It's on the phone: tap the notification to call Mum."
     */
    fun tapText(plan: DevicePlan): String =
        "It's on the phone: tap the notification to " + plan.summary.replace(" · ", " ").replaceFirstChar { it.lowercase() } + "."
}
