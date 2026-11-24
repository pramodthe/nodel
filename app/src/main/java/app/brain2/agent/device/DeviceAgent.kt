package app.brain2.agent.device

import app.brain2.trace.Tracing
import app.brain2.trace.Tracing.SpanType
import android.content.Context
import android.util.Log
import app.brain2.agent.Agent
import app.brain2.agent.AgentOutcome
import app.brain2.agent.PlanArgs
import app.brain2.agent.Tool
import app.brain2.ai.AiClient
import app.brain2.ai.AiException
import app.brain2.ai.DeviceIntent
import app.brain2.ai.Prompts
import app.brain2.data.AuditLog
import app.brain2.data.Brain2Database
import app.brain2.data.LedgerItem
import app.brain2.privacy.CloudPayload
import app.brain2.privacy.ConsentLevel
import app.brain2.privacy.Redactor
import app.brain2.privacy.Rehydrator
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * The device agent (spec/agent-architecture.md §3.2): request → a validated plan → run → audit.
 * Understanding, cheapest and most private first:
 *   1. rules (no model),
 *   2. Cactus Needle 3 tool calling on the phone, acted on only when its confidence is high,
 *   3. Qwen on the NPU, grammar-constrained (when Needle isn't sure),
 *   4. only when the user taps "Try in the cloud": Fireworks tool calling over the redacted request (the user's key).
 */
class DeviceAgent(
    context: Context,
    private val db: Brain2Database,
    private val ai: AiClient,
    private val agent: Agent,
) {
    private val exec = DeviceExecutor(context)
    private val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }
    val canUseCloud get() = ai.isCloudConfigured

    suspend fun understand(request: String, now: LocalDateTime = LocalDateTime.now(), useRules: Boolean = true,
                           useNeedle: Boolean = true): Understanding =
        Tracing.span("device_agent.understand", input = mapOf("request" to request, "rules" to useRules, "needle" to useNeedle)) { s ->
            understandImpl(request, now, useRules, useNeedle).also { s.output("understanding" to it.toString()) }
        }

    private suspend fun understandImpl(request: String, now: LocalDateTime, useRules: Boolean, useNeedle: Boolean): Understanding {
        if (useRules) DeviceRules.parse(request)?.let { Tracing.current()?.meta("engine" to "rules"); return DeviceValidator.validate(it, now) }
        if (useNeedle) {
            runCatching { ai.deviceCall(request) }.onFailure { Log.w("Brain2Device", "Needle failed", it) }.getOrNull()?.let { r ->
                val tool = DeviceTool.of(r.value.first)
                if (tool != null) {
                    val v = DeviceValidator.validate(DeviceCall(tool, r.value.second, Engine.NEEDLE), now)
                    if (v !is Understanding.NotUnderstood) return v
                }
            }
        }
        val r = try { ai.deviceIntent(request, today(now)) } catch (e: AiException) {
            return Understanding.NotUnderstood("The on-device model is ${e.failure.name.lowercase().replace('_', ' ')} right now")
        }
        Log.i("Brain2Device", "llm \"$request\" → ${r.value} (${r.latencyMs} ms)")
        r.value.clarification?.takeIf { it.isNotBlank() && !it.equals("null", true) && DeviceTool.of(r.value.tool) == null }
            ?.let { return Understanding.Clarify(it, Engine.LOCAL_LLM) }
        val call = toCall(r.value, request) ?: return Understanding.NotUnderstood("That doesn't look like something I can do on this phone")
        return DeviceValidator.validate(call, now)
    }

    /** Cloud fallback, only on the user's tap: native function calling over the redacted request, logged in the ledger. */
    suspend fun understandInCloud(request: String, now: LocalDateTime = LocalDateTime.now()): Understanding =
        Tracing.span("device_agent.cloud", input = mapOf("request" to request)) { s ->
            understandInCloudImpl(request, now).also { s.output("understanding" to it.toString()) }
        }

    private suspend fun understandInCloudImpl(request: String, now: LocalDateTime): Understanding {
        val scope = Redactor.scopeFrom(db.retrieval().aliases())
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
            val r = ai.deviceCloud(payload, cloudTools, Prompts.deviceCloudSystem(today(now)))
            db.ledger().finalize(ledgerId, "sent", payload.text, r.value?.toString()?.length ?: 0, ai.lastCloudModel)
            val (name, args) = r.value ?: return Understanding.NotUnderstood("The cloud model didn't find a phone action in that")
            val tool = DeviceTool.of(name) ?: return Understanding.NotUnderstood("The cloud model proposed an unknown action")
            DeviceValidator.validate(DeviceCall(tool, args.mapValues { Rehydrator.apply(it.value, payload.map) }, Engine.CLOUD), now)
        } catch (e: AiException) {
            db.ledger().finalize(ledgerId, "failed", "", 0, ai.cloudModel)
            Understanding.NotUnderstood("The cloud model is ${e.failure.name.lowercase().replace('_', ' ')}")
        }
    }

    /** Runs a plan and writes the audit entry (with an undo payload when Android allows one). */
    suspend fun run(plan: DevicePlan, fallback: Boolean = false): Pair<DeviceResult, Long?> =
        Tracing.span("device_agent.run", SpanType.TOOL, mapOf("plan" to plan.toString(), "fallback" to fallback)) { s ->
            runImpl(plan, fallback).also { s.output("result" to it.first.toString(), "audit_id" to it.second) }
        }

    private suspend fun runImpl(plan: DevicePlan, fallback: Boolean): Pair<DeviceResult, Long?> {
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

    /** Maps the on-device model's flat structured output onto the registry's parameters. */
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
            DeviceTool.MEDIA, DeviceTool.VOLUME -> mapOf("action" to d.option)
            DeviceTool.OPEN_APP -> mapOf("app" to (d.app ?: d.title))
            else -> emptyMap()
        }
        return DeviceCall(tool, a.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(), Engine.LOCAL_LLM)
    }

    companion object {
        private fun today(now: LocalDateTime) = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.UK))

        /** The registry as OpenAI-format tools for the cloud tier (the same definitions Needle uses). */
        val cloudTools by lazy { app.brain2.ai.Fireworks.openAiTools(app.brain2.ai.Needle.toolsJson(app.brain2.ai.Needle.Toolset.DEVICE)) }
    }
}
