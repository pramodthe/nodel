package app.brain2.ai

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The optional cloud tier: Fireworks AI's OpenAI-compatible chat completions, with the user's own API key.
 * Off until a key is saved on the You screen. It is only ever called with a sealed, redacted [app.brain2.privacy.CloudPayload]
 * (callers enforce that), and every call is listed in the privacy ledger. Structured calls reuse the on-device GBNF
 * grammar from [Schema] (Fireworks "grammar" response format), so cloud and phone produce the same shapes.
 */
class Fireworks(context: Context) {
    private val prefs = context.getSharedPreferences("brain2_cloud", Context.MODE_PRIVATE)

    val isConfigured get() = !apiKey.isNullOrBlank()
    var apiKey: String?
        get() = prefs.getString(KEY, null)
        set(v) { prefs.edit().apply { if (v.isNullOrBlank()) remove(KEY) else putString(KEY, v.trim()) }.apply() }
    var model: String
        get() = prefs.getString(MODEL, null) ?: DEFAULT_MODEL
        set(v) { prefs.edit().putString(MODEL, v.trim().ifEmpty { DEFAULT_MODEL }).apply() }

    data class Reply(val text: String, val toolName: String?, val toolArgs: Map<String, String>, val model: String, val ms: Long)

    /** One chat turn. Pass [grammar] for structured output, or [tools] (OpenAI function format) for a tool call. */
    suspend fun chat(system: String?, user: String, grammar: String? = null, tools: JsonArray? = null, maxTokens: Int = 1024): Reply =
        withContext(Dispatchers.IO) {
            val key = apiKey?.takeIf { it.isNotBlank() }
                ?: throw AiException(AiFailure.CLOUD_UNAVAILABLE, IllegalStateException("no Fireworks API key"))
            val m = model
            val body = buildJsonObject {
                put("model", m)
                put("max_tokens", maxTokens)
                put("temperature", 0)
                put("reasoning_effort", "none")
                putJsonArray("messages") {
                    system?.let { add(buildJsonObject { put("role", "system"); put("content", it) }) }
                    add(buildJsonObject { put("role", "user"); put("content", user) })
                }
                grammar?.let { putJsonObject("response_format") { put("type", "grammar"); put("grammar", it) } }
                tools?.let { put("tools", it); put("tool_choice", "auto") }
            }
            val t0 = SystemClock.elapsedRealtime()
            val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 90_000
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val failure = when (code) { 401, 403 -> AiFailure.POLICY; 429 -> AiFailure.QUOTA; in 500..599 -> AiFailure.BUSY; else -> AiFailure.OTHER }
                    throw AiException(failure, IllegalStateException("Fireworks HTTP $code: ${text.take(200)}"))
                }
                val msg = Schema.json.parseToJsonElement(text).jsonObject["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject
                val call = (msg["tool_calls"] as? JsonArray)?.firstOrNull()?.jsonObject?.get("function")?.jsonObject
                val args = call?.get("arguments")?.let { a ->
                    val o = (a as? JsonObject) ?: runCatching { Schema.json.parseToJsonElement(a.jsonPrimitive.content).jsonObject }.getOrNull()
                    o?.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull ?: v.toString() }
                }.orEmpty()
                Reply((msg["content"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim(), call?.get("name")?.jsonPrimitive?.contentOrNull,
                    args, m, SystemClock.elapsedRealtime() - t0)
            } catch (e: AiException) { throw e } catch (e: Exception) {
                throw AiException(AiFailure.CLOUD_UNAVAILABLE, e)
            } finally { conn.disconnect() }
        }

    companion object {
        const val ENDPOINT = "https://api.fireworks.ai/inference/v1/chat/completions"
        /** Serverless, same family as the on-device model; changeable on the You screen. */
        const val DEFAULT_MODEL = "accounts/fireworks/models/qwen3p8-max"
        private const val KEY = "fireworks_api_key"
        private const val MODEL = "fireworks_model"

        /** Needle's tool JSON (name/description/parameters) wrapped in the OpenAI function format. */
        fun openAiTools(needleTools: String): JsonArray = JsonArray(Schema.json.parseToJsonElement(needleTools).jsonArray.map { t ->
            buildJsonObject { put("type", "function"); put("function", t) }
        })
    }
}
