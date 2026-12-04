package app.brain2.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Base64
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
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The optional cloud tier: Fireworks AI's OpenAI-compatible chat completions, with the user's own API key.
 *
 * Off until a key is saved on the You screen. [AiClient] only calls it with a sealed, redacted
 * [app.brain2.core.privacy.CloudPayload] (or, for a meal estimate, the photo alone), and every call is listed in the
 * privacy ledger by the feature that makes it. Structured calls send the same GBNF grammar as the phone ([Schema]),
 * through Fireworks' "grammar" response format, so cloud and phone give the same shapes.
 */
class Fireworks(context: Context) {
    private val prefs = context.getSharedPreferences("brain2_cloud", Context.MODE_PRIVATE)

    /** Whether a key is saved, so cloud calls can be made. */
    val isConfigured get() = !apiKey.isNullOrBlank()

    /** The user's Fireworks API key; null or blank removes it. */
    var apiKey: String?
        get() = prefs.getString(KEY, null)
        set(v) { prefs.edit().apply { if (v.isNullOrBlank()) remove(KEY) else putString(KEY, v.trim()) }.apply() }

    /** The model for every cloud call, e.g. "accounts/fireworks/models/qwen3p8-max"; blank restores the default. */
    var model: String
        get() = prefs.getString(MODEL, null) ?: DEFAULT_MODEL
        set(v) { prefs.edit().putString(MODEL, v.trim().ifEmpty { DEFAULT_MODEL }).apply() }

    /**
     * One reply.
     *
     * @property text The reply's text, trimmed; empty when the model only called a tool.
     * @property toolName The tool it called, or null.
     * @property toolArgs That call's arguments, each as text.
     * @property model The model that answered.
     * @property ms How long the request took.
     */
    data class Reply(val text: String, val toolName: String?, val toolArgs: Map<String, String>, val model: String, val ms: Long)

    /**
     * One chat turn.
     *
     * @param system The system message, or null for none.
     * @param user The user message: sealed text only.
     * @param grammar A GBNF grammar the answer must match (structured output), or null.
     * @param tools Tools in the OpenAI function format, or null; the model may call one.
     * @param image A photo to send with the message, or null. Downscaled and sent as JPEG, without location data.
     * @param maxTokens The longest answer, in tokens.
     * @return The reply.
     * @throws AiException CLOUD_UNAVAILABLE with no key or no network; POLICY for a refused key; QUOTA when rate
     *   limited; BUSY when Fireworks is overloaded; OTHER for anything else.
     */
    suspend fun chat(system: String?, user: String, grammar: String? = null, tools: JsonArray? = null, image: Bitmap? = null,
                     maxTokens: Int = 1024): Reply = withContext(Dispatchers.IO) {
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
                add(buildJsonObject {
                    put("role", "user")
                    if (image == null) put("content", user) else putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", user) })
                        add(buildJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + jpegBase64(image)) }
                        })
                    }
                })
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
        /** The OpenAI-compatible base address, for clients that add "/chat/completions" themselves (the ADK agent). */
        const val BASE_URL = "https://api.fireworks.ai/inference/v1"
        /** Serverless, same family as the on-device model; changeable on the You screen. */
        const val DEFAULT_MODEL = "accounts/fireworks/models/qwen3p8-max"
        private const val KEY = "fireworks_api_key"
        private const val MODEL = "fireworks_model"
        private const val IMAGE_MAX_SIDE = 1024

        // A fresh JPEG of the pixels carries no EXIF, so no location or camera data leaves with it.
        private fun jpegBase64(image: Bitmap): String {
            val scale = IMAGE_MAX_SIDE.toFloat() / maxOf(image.width, image.height)
            val b = if (scale < 1f) Bitmap.createScaledBitmap(image, (image.width * scale).toInt(), (image.height * scale).toInt(), true) else image
            val out = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, 85, out)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }
}
