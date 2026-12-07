package app.brain2.core.ai

import android.content.Context
import app.brain2.core.ai.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException

/**
 * Liquid's d1 decision model on the phone: it answers questions about a text with a probability for each answer, in
 * one pass, without writing anything. Faster and steadier than asking the language model to choose (in the phone
 * function tests: 33 of 33 right in about 0.1 s, against 30 of 33 in about 1 s).
 *
 * It runs in its own engine process ([Engine.D1]), started on the first question and kept loaded; one request at a
 * time. Each question is read on its own terms, but the questions of one request are read in one pass (up to
 * [PER_PASS]), so a request should hold questions about the same text.
 */
class Decider(private val context: Context) {
    val modelFile = File(context.filesDir, "models/$MODEL_FILE")
    /** d1's image part (203 MB): with it, d1 answers questions about a photo ([chooseAbout]). */
    val mmprojFile = File(context.filesDir, "models/$MMPROJ_FILE")
    private val lock = Mutex()
    @Volatile private var ready = false
    /** Where the model was loaded ("npu" or "cpu"); empty until loaded. */
    @Volatile var unit: String = ""
        private set

    fun isInstalled() = modelFile.length() > MIN_BYTES

    /** True when d1 and its complete image part are on the phone, so [chooseAbout] can answer. */
    fun seesPictures() = isInstalled() && mmprojFile.length() == MMPROJ_BYTES

    /**
     * Asks yes-or-no questions about [state].
     *
     * @param state The text the questions are about, e.g. one message.
     * @param questions Each question by an id of the caller's, e.g. "q3" to "Does the message say that Tom lives in
     *     Manchester?". Asked [PER_PASS] at a time.
     * @return The probability of yes for each id, 0 to 1. Empty if [questions] is.
     * @throws AiException MODEL_UNAVAILABLE if the model isn't downloaded or won't load; OTHER if a request fails.
     */
    suspend fun yesNo(state: String, questions: Map<String, String>): Map<String, Double> {
        if (questions.isEmpty()) return emptyMap()
        val out = HashMap<String, Double>()
        for (chunk in questions.entries.chunked(PER_PASS)) {
            val answers = ask(state, buildJsonObject {
                chunk.forEach { (id, q) -> put(id, buildJsonObject { put("type", "noul"); put("instructions", q) }) }
            })
            chunk.forEach { (id, _) -> out[id] = answers[id]?.jsonObject?.get("noul")?.jsonPrimitive?.doubleOrNull ?: 0.0 }
        }
        return out
    }

    /**
     * Asks which of [options] fits [state].
     *
     * @param instructions The question, e.g. "Which phone action does the user ask for?".
     * @param options Each option with what it means (read by the model; a name alone tells it little), e.g.
     *     "set_alarm" to "Set an alarm for a time".
     * @return The probability of each option, summing to 1.
     * @throws AiException As for [yesNo].
     */
    suspend fun choose(state: String, instructions: String, options: Map<String, String?>): Map<String, Double> {
        val answers = ask(state, buildJsonObject {
            put("c", buildJsonObject {
                put("type", "choice"); put("instructions", instructions)
                put("criteria", buildJsonObject { options.forEach { (k, v) -> put(k, v) } })
            })
        })
        val probs = answers["c"]?.jsonObject?.get("probabilities")?.jsonObject ?: return emptyMap()
        return probs.mapValues { it.value.jsonPrimitive.doubleOrNull ?: 0.0 }
    }

    /**
     * Asks which of [options] fits [photo], e.g. whether it shows a meal, a document or something else. One pass, about
     * 0.7 s on the phone; the photo is sent downscaled to [PHOTO_SIDE] pixels to the engine on the phone's 127.0.0.1.
     *
     * @return The probability of each option, summing to 1.
     * @throws AiException MODEL_UNAVAILABLE if d1 or its image part isn't on the phone; OTHER if the request fails.
     */
    suspend fun chooseAbout(photo: android.graphics.Bitmap, instructions: String, options: Map<String, String?>, maxSide: Int = PHOTO_SIDE): Map<String, Double> {
        if (!seesPictures()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MMPROJ_FILE is not on the phone"))
        val question = buildJsonObject {
            put("c", buildJsonObject {
                put("type", "choice"); put("instructions", instructions)
                put("criteria", buildJsonObject { options.forEach { (k, v) -> put(k, v) } })
            })
        }
        val files = listOf("data:image/jpeg;base64," + jpegBase64(photo, maxSide))
        val answers = try { ask(null, question, files) } catch (e: AiException) {
            // An engine started before the image part arrived can't read photos: start it again, once.
            close(); ask(null, question, files)
        }
        val probs = answers["c"]?.jsonObject?.get("probabilities")?.jsonObject ?: return emptyMap()
        return probs.mapValues { it.value.jsonPrimitive.doubleOrNull ?: 0.0 }
    }

    private fun jpegBase64(photo: android.graphics.Bitmap, maxSide: Int): String {
        val scale = minOf(1f, maxSide.toFloat() / maxOf(photo.width, photo.height))
        val small = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(photo, (photo.width * scale).toInt(), (photo.height * scale).toInt(), true) else photo
        val out = java.io.ByteArrayOutputStream()
        small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }

    /** Loads the model if needed; returns how long that took in ms (0 when already loaded). */
    suspend fun warmUp(): Long = lock.withLock {
        withContext(Dispatchers.IO) { val t0 = System.currentTimeMillis(); ensure(); System.currentTimeMillis() - t0 }
    }

    /** Stops the engine and frees the model's memory. */
    suspend fun close() {
        Engine.D1.stop(context)
        ready = false; unit = ""
    }

    private suspend fun ask(state: String?, questions: JsonObject, files: List<String> = emptyList()): JsonObject = lock.withLock {
        withContext(Dispatchers.IO) {
            ensure()
            val body = buildJsonObject {
                put("state", state); put("questions", questions)
                if (files.isNotEmpty()) put("files", kotlinx.serialization.json.JsonArray(files.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            }.toString()
            val (code, text) = try {
                Engine.D1.request("POST", "/v1/systemone", body, TIME_LIMIT_MS)
            } catch (e: IOException) {
                ready = false   // the engine went away (crash or low memory): load again next time
                throw AiException(AiFailure.OTHER, e)
            }
            if (code == 401) ready = false
            if (code !in 200..299) throw AiException(AiFailure.OTHER, IOException("d1 answered HTTP $code: ${text.take(200)}"))
            Json.parseToJsonElement(text).jsonObject["answers"]?.jsonObject
                ?: throw AiException(AiFailure.OTHER, IOException("d1 sent no answers"))
        }
    }

    private suspend fun ensure() {
        if (ready) return
        if (!isInstalled()) throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE is not downloaded"))
        // d1 reads its whole prompt in one batch, so the batch must hold the longest one. The image part (mmproj) is
        // loaded only if it was downloaded: questions about text don't need it.
        val mmproj = File(modelFile.parentFile, MMPROJ_FILE).takeIf { it.isFile }
        val args = listOf("-m", modelFile.path, "-c", "$CONTEXT", "-b", "$CONTEXT", "-ub", "$CONTEXT", "-np", "1") +
            (mmproj?.let { listOf("--mmproj", it.path, "--mmproj-device", "none") } ?: emptyList())
        unit = Engine.D1.load(context, args, LocalLlm.UNITS, LOAD_TIMEOUT_MS, TAG)
            ?: throw AiException(AiFailure.MODEL_UNAVAILABLE, IllegalStateException("$MODEL_FILE failed to load"))
        ready = true
    }

    companion object {
        const val TAG = "Brain2Decide"
        const val MODEL_FILE = "d1-2B-Q8_0.gguf"
        const val MMPROJ_FILE = "mmproj-d1-2B-Q8_0.gguf"
        /** The image part's exact size, as on Hugging Face. */
        const val MMPROJ_BYTES = 203_031_584L
        /** The longest side a photo is sent at. */
        const val PHOTO_SIDE = 384
        /** Hugging Face source of [MODEL_FILE]. */
        const val MODEL_REPO = "LiquidAI/d1-2B-GGUF"
        /** How many questions d1 reads after the text in one pass, as it was trained. */
        const val PER_PASS = 16
        private const val MIN_BYTES = 1_500_000_000L
        private const val CONTEXT = 8192
        private const val LOAD_TIMEOUT_MS = 90_000L
        private const val TIME_LIMIT_MS = 30_000
    }
}
