package app.nodel.agent.device

import android.content.Context
import android.util.Log
import app.nodel.agent.device.DeviceIntent
import app.nodel.agent.tasks.Agent
import app.nodel.agent.tasks.AgentOutcome
import app.nodel.agent.tasks.PlanArgs
import app.nodel.agent.tasks.Tool
import app.nodel.core.ai.AiClient
import app.nodel.core.ai.AiException
import app.nodel.core.data.AuditLog
import app.nodel.core.data.NodelDatabase
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json

/**
 * The device agent: request → a validated plan → run → audit.
 * Understanding, cheapest and most private first:
 *   1. rules (no model),
 *   2. d1 chooses the action, and the language model fills in its fields (none for an action without any),
 *   3. without d1 on the phone, the language model does both in one call, with structured output.
 */
class DeviceAgent(
    context: Context,
    private val db: NodelDatabase,
    private val ai: AiClient,
    private val agent: Agent,
) {
    private val exec = DeviceExecutor(context)
    private val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }

    /**
     * Understands one request: what to do, validated on the phone.
     *
     * @param useRules False skips the rules, to measure the models alone (DeviceBench).
     * @param useDecider False skips d1, to measure the language model alone.
     */
    suspend fun understand(request: String, now: LocalDateTime = LocalDateTime.now(), useRules: Boolean = true,
                           useDecider: Boolean = true): Understanding = located(named(understood(request, now, useRules, useDecider), request))

    // An action that is never guessed: turning off an alarm needs the word "alarm" ("Turn off." right after the torch went
    // on was taken for the next alarm, at 0.29, and the alarm was turned off). Asked instead.
    private fun named(u: Understanding, request: String): Understanding {
        val plan = (u as? Understanding.Ready)?.plan ?: return u
        return if (DeviceRules.namesItsObject(plan.tool, request)) u
            else Understanding.Clarify("Turn off what? Say which, for example \"turn off the flashlight\" or \"turn off my 7am alarm\".", plan.engine)
    }

    /**
     * Finds where a place the user names is, from what Nodel knows ([app.nodel.places.PlaceFinder]); set by AppGraph, null
     * in tests, where Maps gets the words as typed.
     */
    var places: (suspend (String) -> app.nodel.places.PlaceFinderRules.Result?)? = null

    // A map or directions plan goes to the place memory knows ("my dentist" → the user's dentist), with where Nodel knew it
    // from shown on the card; a home memory has no address for is said, not sent to Maps.
    private suspend fun located(u: Understanding): Understanding {
        val plan = (u as? Understanding.Ready)?.plan ?: return u
        val key = when (plan.tool) { DeviceTool.SHOW_MAP -> "query"; DeviceTool.DIRECTIONS -> "destination"; else -> return u }
        val asked = plan.text[key] ?: return u
        return when (val r = places?.invoke(asked)) {
            null -> u
            is app.nodel.places.PlaceFinderRules.Result.Missing -> Understanding.NotUnderstood(r.why)
            is app.nodel.places.PlaceFinderRules.Result.Found -> Understanding.Ready(plan.copy(
                summary = if (plan.tool == DeviceTool.DIRECTIONS) "Directions to ${r.label}" else "Show ${r.label} on the map",
                detail = listOfNotNull(plan.detail, r.why.replaceFirstChar { it.uppercase() }).joinToString(" · "),
                text = plan.text + mapOf(key to r.maps, "label" to r.label)))
        }
    }

    private suspend fun understood(request: String, now: LocalDateTime, useRules: Boolean, useDecider: Boolean): Understanding {
        if (useRules) DeviceRules.parse(request)?.let { return DeviceValidator.validate(it, now) }
        if (useDecider && ai.decider.isInstalled()) return withDecider(request, now)
        val r = try { ai.deviceIntent(request, today(now)) } catch (e: AiException) {
            return Understanding.NotUnderstood("The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now")
        }
        Log.i("NodelDevice", "phone model \"$request\" → ${r.value} (${r.latencyMs} ms)")
        r.value.clarification?.takeIf { it.isNotBlank() && !it.equals("null", true) && DeviceTool.of(r.value.tool) == null }
            ?.let { return Understanding.Clarify(it, Engine.LFM3) }
        val call = toCall(r.value, request) ?: return Understanding.NotUnderstood("That doesn't look like something I can do on this phone")
        return DeviceValidator.validate(call, now)
    }

    // d1 chooses the action among every tool (or none); the language model fills in only that tool's fields.
    private suspend fun withDecider(request: String, now: LocalDateTime): Understanding {
        val probs = try {
            ai.decider.choose("Request: $request", DevicePrompts.D1_QUESTION, DevicePrompts.d1Options())
        } catch (e: AiException) {
            return Understanding.NotUnderstood("The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now")
        }
        val (id, p) = probs.maxByOrNull { it.value } ?: return Understanding.NotUnderstood("The model on this phone didn't answer")
        Log.i("NodelDevice", "d1 \"$request\" → $id (%.2f)".format(p))
        val tool = DeviceTool.of(id) ?: return Understanding.NotUnderstood("That doesn't look like something I can do on this phone")
        // An unsure choice is acted on only when the request names the action: a misheard sentence rang the phone at 0.21.
        if (p < DeviceRules.UNSURE && !DeviceRules.namesAction(tool, request))
            return Understanding.NotUnderstood("I wasn't sure which phone action you meant, so I didn't do anything")
        val needsText = !DevicePrompts.TOOLS[tool.id]?.fields.isNullOrEmpty() && tool.id !in DevicePrompts.OPTION_ONLY
        var fields = if (!needsText) DeviceIntent(tool = tool.id) else try {
            ai.deviceArgs(request, today(now), tool.id).value.also { Log.i("NodelDevice", "phone model fields → $it") }
        } catch (e: AiException) {
            return Understanding.NotUnderstood("The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now")
        }
        // A closed choice (play or pause, on or off, which settings page…) is d1's, as the action was.
        DevicePrompts.OPTIONS[tool.id]?.let { choices ->
            val pick = runCatching { ai.decider.choose("Request: $request", DevicePrompts.OPTION_QUESTION, choices) }
                .getOrNull()?.maxByOrNull { it.value }?.key
            Log.i("NodelDevice", "d1 option for ${tool.id} → $pick")
            if (pick != null && pick != DevicePrompts.UNSAID) fields = fields.copy(option = pick)
        }
        val call = toCall(fields, request, Engine.D1) ?: return Understanding.NotUnderstood("That doesn't look like something I can do on this phone")
        val v = DeviceValidator.validate(call, now)
        // Something the action needs is missing: the model's own question, if it wrote one, is more natural.
        val question = fields.clarification?.takeIf { it.isNotBlank() && !it.equals("null", true) }
        return if (v is Understanding.Clarify && question != null) Understanding.Clarify(question, Engine.D1) else v
    }

    /** One understanding per step: several when the rules split the message ("turn on the torch and set a timer for 5 minutes"). */
    suspend fun understandAll(request: String, now: LocalDateTime = LocalDateTime.now()): List<Pair<String, Understanding>> =
        DeviceRules.steps(request)?.map { it.text to located(DeviceValidator.validate(it.call, now)) } ?: listOf(request to understand(request, now))

    /** Runs a plan and writes the audit entry (with an undo payload when Android allows one). */
    suspend fun run(plan: DevicePlan, fallback: Boolean = false): Pair<DeviceResult, Long?> {
        if (plan.asReminder) {
            val label = plan.text["label"] ?: "Alarm"
            val id = agent.execute(AgentOutcome.Preview(UUID.randomUUID().toString(), Tool.ADD_ACTION, PlanArgs(text = label, dueAt = plan.at.toString()),
                "Add to-do: $label", "Reminder ${plan.at}", plan.engine.name))
            return DeviceResult.Done("Reminder set: $label, ${DeviceValidator.whenText(plan.at!!, LocalDateTime.now())}") to id
        }
        val r = exec.run(plan, fallback)
        val auditId = when (r) {
            is DeviceResult.Done, is DeviceResult.Opened -> {
                val undo = (r as? DeviceResult.Done)?.undo
                db.audit().insert(AuditLog(at = System.currentTimeMillis(), planId = UUID.randomUUID().toString(), tool = "device.${plan.tool.id}",
                    argsJson = kotlinx.serialization.json.JsonObject(plan.text.mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) }).toString(),
                    preview = plan.summary + (plan.detail?.let { " · $it" } ?: ""), inferenceSource = plan.engine.name,
                    undoJson = undo?.let { json.encodeToString(DeviceUndo.serializer(), it) } ?: "{}", state = if (undo != null) "done" else "completed"))
            }
            else -> null
        }
        Log.i("NodelDevice", "run ${plan.tool.id} by ${plan.engine} → $r")
        return r to auditId
    }

    /** Undo from the chat card or the activity log (called through Agent.undo for "device.*" entries). */
    suspend fun undo(entry: AuditLog): Boolean {
        if (entry.state != "done") return false
        val u = runCatching { json.decodeFromString(DeviceUndo.serializer(), entry.undoJson) }.getOrNull() ?: return false
        val ok = exec.undo(u)
        if (ok) db.audit().setState(entry.id, "undone")
        return ok
    }

    companion object {
        /** Maps the phone's model's flat structured output onto the registry's parameters. */
        internal fun toCall(d: DeviceIntent, request: String, engine: Engine = Engine.LFM3): DeviceCall? {
            val tool = DeviceTool.of(d.tool) ?: return null
            val a = when (tool) {
                DeviceTool.SET_TIMER -> mapOf("duration" to (d.duration ?: d.time), "label" to d.title)
                DeviceTool.SET_ALARM -> mapOf("time" to d.time, "label" to d.title)
                DeviceTool.CREATE_EVENT -> mapOf("title" to d.title, "datetime" to d.time, "duration" to d.duration, "place" to d.place)
                DeviceTool.READ_CALENDAR -> mapOf("day" to d.time)
                DeviceTool.FREE_TIME -> mapOf("day" to d.time, "duration" to d.duration)
                DeviceTool.CREATE_CONTACT -> mapOf("first_name" to d.person,
                    "phone_number" to Regex("\\+?\\d[\\d ()-]{6,}\\d").find(request)?.value,
                    "email" to Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+").find(request)?.value)
                // Who to call, text or email: the model sometimes leaves it empty though the request names them ("Write an email to
                // Dr Okafor asking…" came back with no person); then the name after "call", "text" or "email to" is taken.
                DeviceTool.CALL -> mapOf("person" to (d.person ?: recipient(request)))
                DeviceTool.SEND_MESSAGE -> mapOf("person" to (d.person ?: recipient(request)), "message" to d.message)
                DeviceTool.SEND_EMAIL -> mapOf("to" to (d.person ?: recipient(request)), "subject" to d.title, "body" to d.message)
                DeviceTool.SHOW_MAP -> mapOf("query" to (d.place ?: d.title))
                DeviceTool.DIRECTIONS -> mapOf("destination" to d.place, "mode" to d.option)
                DeviceTool.OPEN_SETTINGS -> mapOf("panel" to d.option)
                DeviceTool.MEDIA -> mapOf("action" to d.option)
                DeviceTool.VOLUME -> mapOf("action" to d.option, "sound" to d.sound)
                DeviceTool.VIBRATE -> mapOf("duration" to d.duration)
                DeviceTool.RINGER_MODE, DeviceTool.AUTO_ROTATE -> mapOf("mode" to d.option)
                DeviceTool.DISMISS_ALARM -> mapOf("time" to d.time)
                DeviceTool.SNOOZE_ALARM -> mapOf("duration" to d.duration)
                DeviceTool.PLAY_MUSIC -> mapOf("query" to (d.title ?: d.message), "app" to d.app)
                DeviceTool.SHARE_TEXT -> mapOf("text" to (d.message ?: d.title), "person" to d.person)
                DeviceTool.COPY_TEXT -> mapOf("text" to (d.message ?: d.title))
                DeviceTool.LOOKUP_CONTACT -> mapOf("person" to d.person, "what" to d.option)
                DeviceTool.FLASHLIGHT_LEVEL, DeviceTool.BRIGHTNESS -> mapOf("level" to d.option)
                DeviceTool.DO_NOT_DISTURB -> mapOf("mode" to d.option, "until" to d.time)
                DeviceTool.MOVE_EVENT -> mapOf("title" to d.title, "datetime" to d.time)
                DeviceTool.DELETE_EVENT -> mapOf("title" to d.title, "day" to d.time)
                DeviceTool.SHARE_LOCATION -> mapOf("person" to d.person)
                DeviceTool.OPEN_APP -> mapOf("app" to (d.app ?: d.title))
                DeviceTool.OPEN_WEBSITE -> mapOf("site" to (d.place ?: d.title ?: d.app), "browser" to d.option)
                DeviceTool.SEARCH_APP -> mapOf("app" to d.app, "query" to (d.title ?: d.message), "browser" to d.option)
                else -> emptyMap()
            }
            return DeviceCall(tool, a.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(), engine)
        }

        private fun today(now: LocalDateTime) = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.UK))

        /**
         * The person a request names right after "email", "text", "message" or "call", if written with a capital.
         *
         * @param request What the user asked, e.g. "Write an email to Dr Okafor asking to move my appointment".
         * @return E.g. "Dr Okafor", or "Mum" for "Text Mum I'm late"; null if no capitalised name follows.
         */
        internal fun recipient(request: String): String? = RECIPIENT.find(request)?.groupValues?.get(1)

        private val RECIPIENT = Regex("(?i:\\b(?:e-?mail|mail|message|text|call|ring|phone))(?: (?i:to|for))? " +
            "((?:(?:Dr|Mr|Mrs|Ms|Mx|Prof)\\.? )?[A-Z][\\w'’-]*(?: (?!I\\b|I'|I’)[A-Z][\\w'’-]*)?)")
    }
}
