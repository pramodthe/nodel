package app.brain2.agent.device

import android.content.Context
import android.util.Log
import app.brain2.agent.device.DeviceIntent
import app.brain2.agent.device.FunctionGemma
import app.brain2.agent.tasks.Agent
import app.brain2.agent.tasks.AgentOutcome
import app.brain2.agent.tasks.PlanArgs
import app.brain2.agent.tasks.Tool
import app.brain2.core.ai.AiClient
import app.brain2.core.ai.AiException
import app.brain2.core.data.AuditLog
import app.brain2.core.data.Brain2Database
import app.brain2.core.data.LedgerItem
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel
import app.brain2.core.privacy.Rehydrator
import com.google.ai.edge.litertlm.tool
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.Json

/**
 * The device agent (spec/agent-architecture.md §3.2): request → a validated plan → run → audit.
 * Understanding, cheapest and most private first:
 *   1. rules (no model),
 *   2. FunctionGemma on LiteRT-LM (if the model file is installed and the request is in its seven-tool domain),
 *   3. Qwen structured output (on the phone),
 *   4. only when the user taps "Try in the cloud" (a Fireworks key saved): cloud function calling over the redacted request.
 */
class DeviceAgent(
    context: Context,
    private val db: Brain2Database,
    private val ai: AiClient,
    private val agent: Agent,
) {
    val functionGemma = FunctionGemma(context)
    private val exec = DeviceExecutor(context)
    private val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }
    val canUseCloud get() = ai.cloudConfigured

    suspend fun understand(request: String, now: LocalDateTime = LocalDateTime.now(), useRules: Boolean = true,
                           useFunctionGemma: Boolean = true): Understanding {
        if (useRules) DeviceRules.parse(request)?.let { return DeviceValidator.validate(it, now) }
        if (useFunctionGemma && functionGemma.isInstalled() && DeviceRules.inFunctionGemmaDomain(request)) {
            runCatching { functionGemma.call(request, now) }.onFailure { Log.w("Brain2Device", "FunctionGemma failed", it) }.getOrNull()?.let { c ->
                val v = DeviceValidator.validate(c, now)
                if (v !is Understanding.NotUnderstood) return v
            }
        }
        val r = try { ai.deviceIntent(request, today(now)) } catch (e: AiException) {
            return Understanding.NotUnderstood("The model on this phone is ${e.failure.name.lowercase().replace('_', ' ')} right now")
        }
        Log.i("Brain2Device", "phone model \"$request\" → ${r.value} (${r.latencyMs} ms)")
        r.value.clarification?.takeIf { it.isNotBlank() && !it.equals("null", true) && DeviceTool.of(r.value.tool) == null }
            ?.let { return Understanding.Clarify(it, Engine.NANO) }
        val call = toCall(r.value, request) ?: return Understanding.NotUnderstood("That doesn't look like something I can do on this phone")
        return DeviceValidator.validate(call, now)
    }

    /** One understanding per step: several when the rules split the message ("turn on the torch and set a timer for 5 minutes"). */
    suspend fun understandAll(request: String, now: LocalDateTime = LocalDateTime.now()): List<Pair<String, Understanding>> =
        DeviceRules.steps(request)?.map { it.text to DeviceValidator.validate(it.call, now) } ?: listOf(request to understand(request, now))

    /** Cloud fallback, only on the user's tap: native function calling over the redacted request, logged in the ledger. */
    suspend fun understandInCloud(request: String, now: LocalDateTime = LocalDateTime.now()): Understanding {
        val scope = app.brain2.core.privacy.CloudScope.current()
        val outcome = CloudPayload.seal("Request: $request", scope, ConsentLevel.ONE_ITEM)
        val payload = (outcome as? CloudPayload.Outcome.Sealed)?.payload ?: run {
            val b = outcome as CloudPayload.Outcome.Blocked
            db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "device", consentLevel = "-", model = ai.cloudModel, payloadText = "",
                payloadBytes = b.redactedPreview.length, responseBytes = 0, assertionReportJson = b.report.toJson(), status = "blocked"))
            return Understanding.NotUnderstood("Blocked before sending: ${b.report.failures.joinToString()}")
        }
        val ledgerId = db.ledger().insert(LedgerItem(at = System.currentTimeMillis(), feature = "device", consentLevel = "one_item", model = ai.cloudModel,
            payloadText = payload.text, payloadBytes = payload.text.length, responseBytes = 0, assertionReportJson = payload.report.toJson(), status = "pending"))
        return try {
            val r = ai.deviceCloud(payload, tools, DevicePrompts.deviceCloudSystem(today(now)))
            db.ledger().finalize(ledgerId, "sent", payload.text, r.value?.toString()?.length ?: 0, ai.lastCloudModel)
            val (name, args) = r.value ?: return Understanding.NotUnderstood("The cloud model didn't find a phone action in that")
            val tool = DeviceTool.of(name) ?: return Understanding.NotUnderstood("The cloud model proposed an unknown action")
            DeviceValidator.validate(DeviceCall(tool, args.mapValues { Rehydrator.apply(it.value, payload.map) }, Engine.CLOUD), now)
        } catch (e: AiException) {
            db.ledger().fail(ledgerId, ai.cloudModel)
            Understanding.NotUnderstood("The cloud model is ${e.failure.name.lowercase().replace('_', ' ')}")
        }
    }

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
        Log.i("Brain2Device", "run ${plan.tool.id} by ${plan.engine} → $r")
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

    /** Maps Qwen's flat structured output onto the registry's parameters. */
    internal fun toCall(d: DeviceIntent, request: String): DeviceCall? {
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
            DeviceTool.CALL -> mapOf("person" to d.person)
            DeviceTool.SEND_MESSAGE -> mapOf("person" to d.person, "message" to d.message)
            DeviceTool.SEND_EMAIL -> mapOf("to" to d.person, "subject" to d.title, "body" to d.message)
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
        return DeviceCall(tool, a.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(), Engine.NANO)
    }

    companion object {
        private fun today(now: LocalDateTime) = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.UK))

        /** The registry as OpenAI-format tools for the cloud model (all parameters strings; times copied, resolved on the phone). */
        val tools: kotlinx.serialization.json.JsonArray by lazy {
            kotlinx.serialization.json.JsonArray(DeviceTool.entries.map { t ->
                kotlinx.serialization.json.buildJsonObject {
                    put("type", kotlinx.serialization.json.JsonPrimitive("function"))
                    put("function", kotlinx.serialization.json.buildJsonObject {
                        put("name", kotlinx.serialization.json.JsonPrimitive(t.id))
                        put("description", kotlinx.serialization.json.JsonPrimitive(t.description))
                        put("parameters", kotlinx.serialization.json.buildJsonObject {
                            put("type", kotlinx.serialization.json.JsonPrimitive("object"))
                            put("properties", kotlinx.serialization.json.buildJsonObject {
                                t.params.forEach { p -> put(p.name, kotlinx.serialization.json.buildJsonObject {
                                    put("type", kotlinx.serialization.json.JsonPrimitive("string"))
                                    put("description", kotlinx.serialization.json.JsonPrimitive(p.description))
                                }) }
                            })
                            put("required", kotlinx.serialization.json.JsonArray(t.params.filter { it.required }.map { kotlinx.serialization.json.JsonPrimitive(it.name) }))
                        })
                    })
                }
            })
        }
    }
}
