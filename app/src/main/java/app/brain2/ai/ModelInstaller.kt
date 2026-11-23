package app.brain2.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads Brain2's on-device models from their public Hugging Face repositories, once, with resume (HTTP Range)
 * and a size check. Nothing about the user is sent: these are plain file downloads.
 */
object ModelInstaller {
    data class Spec(val label: String, val url: String, val file: File, val bytes: Long)

    fun needle(ai: AiClient) = Spec("Cactus Needle 3 (35 MB)", Needle.MODEL_URL, ai.needle.modelFile, NEEDLE_BYTES)
    fun llm(ai: AiClient) = Spec("Qwen3.5-4B for the NPU (2.6 GB)",
        "https://huggingface.co/${LocalLlm.MODEL_REPO}/resolve/main/${LocalLlm.MODEL_FILE}", ai.local.modelFile, LLM_BYTES)

    fun installed(s: Spec) = s.file.length() == s.bytes

    /** Downloads [s] (resuming a partial file), reporting progress 0..1. Returns a short status line. */
    suspend fun install(s: Spec, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        if (installed(s)) return@withContext "ready"
        s.file.parentFile?.mkdirs()
        val part = File(s.file.path + ".part")
        var have = part.length()
        val conn = (URL(s.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 60_000; instanceFollowRedirects = true
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            if (code == 200) have = 0 else if (code != 206) error("HTTP $code")
            RandomAccessFile(part, "rw").use { out ->
                out.seek(have)
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var last = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); have += n
                        if (have - last > 4_000_000) { last = have; onProgress(have.toFloat() / s.bytes) }
                    }
                }
            }
        } finally { conn.disconnect() }
        check(part.length() == s.bytes) { "incomplete download: ${part.length()} of ${s.bytes} bytes" }
        check(part.renameTo(s.file)) { "could not move the model into place" }
        onProgress(1f)
        "ready"
    }

    private const val NEEDLE_BYTES = 35_335_380L
    private const val LLM_BYTES = 2_583_221_408L
}
