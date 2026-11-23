package app.brain2.retrieval

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads EmbeddingGemma (184 MB, Gemma terms) from Google's MediaPipe model storage into private
 * storage during onboarding (design.md §18: never in the APK). Only the model file is fetched — no user data.
 */
object ModelDownloader {
    const val URL_STR = "https://storage.googleapis.com/mediapipe-models/text_embedder/embedding_gemma/int4int8/latest/embedding_gemma.task"
    const val EXPECTED_SHA256 = "913b7a1edc7c7c3d1da3979ec1d0648ed9e0a370f181bb59ab177ca4b97707ad"
    const val SIZE_BYTES = 183_816_181L

    fun target(context: Context) = File(File(context.filesDir, "models").apply { mkdirs() }, "embedding_gemma.task")

    /** Returns a short status; [onProgress] gets 0..1. A hash mismatch is reported but the file is retained (the URL is "latest"). */
    suspend fun download(context: Context, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        val dst = target(context)
        val part = File(dst.path + ".part")
        val conn = (URL(URL_STR).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: SIZE_BYTES
        val md = MessageDigest.getInstance("SHA-256")
        conn.inputStream.use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(1 shl 16); var read = 0L; var last = 0f
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); md.update(buf, 0, n); read += n
                    val p = read.toFloat() / total
                    if (p - last >= 0.01f) { last = p; onProgress(p) }
                }
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        part.renameTo(dst)
        onProgress(1f)
        val ok = sha == EXPECTED_SHA256
        Log.i("Brain2Models", "embedder downloaded ${dst.length()} bytes sha=$sha ${if (ok) "(verified)" else "(differs from pinned hash)"}")
        if (ok) "verified" else "downloaded (newer version than pinned)"
    }
}
