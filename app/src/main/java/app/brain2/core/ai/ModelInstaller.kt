package app.brain2.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads an on-device model (LFM3-1.7B, d1-2B, LFM2.5-Embedding, LFM3-Omni-2B or LFM3-VL-2B) from Liquid AI's public Hugging Face repositories, once, with
 * resume (HTTP Range) and a size check. Nothing about the user is sent: it is a plain file download.
 */
object ModelInstaller {
    /** One model file to download: what to call it on screen, where it comes from, where it goes, its exact size. */
    data class Spec(val label: String, val url: String, val file: File, val bytes: Long)

    /** LFM3-1.7B (GGUF, Q8_0) for the NPU. */
    fun llm(local: LocalLlm) = Spec("LFM3-1.7B for the NPU (1.8 GB)",
        "https://huggingface.co/${LocalLlm.MODEL_REPO}/resolve/main/${LocalLlm.MODEL_FILE}", local.modelFile, LLM_BYTES)

    /** d1-2B (GGUF, Q8_0), the decision model, for the NPU. */
    fun d1(decider: Decider) = Spec("d1-2B decision model (1.8 GB)",
        "https://huggingface.co/${Decider.MODEL_REPO}/resolve/main/${Decider.MODEL_FILE}", decider.modelFile, D1_BYTES)

    /** LFM2.5-Embedding-350M (GGUF, Q8_0): finds notes and memories by meaning. */
    fun embedder(e: app.brain2.core.ai.LfmEmbedder) = Spec("LFM2.5-Embedding (380 MB)",
        "https://huggingface.co/${app.brain2.core.ai.LfmEmbedder.MODEL_REPO}/resolve/main/${app.brain2.core.ai.LfmEmbedder.MODEL_FILE}",
        e.modelFile, EMBED_BYTES)

    /** LFM3-Omni-2B (GGUF, 4-bit Q4_0) and its image and audio part: photos, the text in them, voice. Two files. */
    fun omni(o: LocalOmni) = listOf(
        Spec("LFM3-Omni-2B (1.0 GB)", "https://huggingface.co/${LocalOmni.MODEL_REPO}/resolve/main/${LocalOmni.MODEL_FILE}", o.modelFile, OMNI_BYTES),
        Spec("LFM3-Omni-2B image and audio part (510 MB)", "https://huggingface.co/${LocalOmni.MODEL_REPO}/resolve/main/${LocalOmni.MMPROJ_FILE}",
            o.mmprojFile, OMNI_MMPROJ_BYTES))

    /** LFM3-VL-2B (GGUF, Q8_0) and its image part: looks at meal photos (optional). Two files. */
    fun vision(v: LocalVlm) = listOf(
        Spec("LFM3-VL-2B (1.8 GB)", "https://huggingface.co/${LocalVlm.MODEL_REPO}/resolve/main/${LocalVlm.MODEL_FILE}", v.modelFile, VL_BYTES),
        Spec("LFM3-VL-2B image part (200 MB)", "https://huggingface.co/${LocalVlm.MODEL_REPO}/resolve/main/${LocalVlm.MMPROJ_FILE}",
            v.mmprojFile, VL_MMPROJ_BYTES))

    /** GLiNER2.5 base (780 MB in four files), at the revision tested in Nodel; optional. */
    fun gliner(g: Gliner) = Gliner.FILES.map { (name, bytes) ->
        Spec(if (name == "model.safetensors") "GLiNER2.5 base (780 MB)" else "GLiNER2.5 base: $name",
            "https://huggingface.co/${Gliner.REPO}/resolve/${Gliner.REVISION}/$name", File(g.dir, name), bytes)
    }

    /** d1's image part (203 MB), with which it sorts photos (a meal, a document, anything else). */
    fun d1Image(decider: Decider) = Spec("d1-2B image part (200 MB)",
        "https://huggingface.co/${Decider.MODEL_REPO}/resolve/main/${Decider.MMPROJ_FILE}", decider.mmprojFile, Decider.MMPROJ_BYTES)

    /** Whether [s] is fully downloaded. */
    fun installed(s: Spec) = s.file.length() == s.bytes

    /**
     * Downloads [s], resuming a partial file, and moves it into place when complete.
     *
     * @param s What to download, e.g. [llm].
     * @param onProgress Called with 0..1 as the download goes.
     * @return "ready" once the file is in place (also when it already was).
     * @throws IllegalStateException If the server answers with an error or the download is incomplete.
     */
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

    /**
     * Downloads every file of [specs] that isn't already in place, one after another, e.g. LFM3 and d1 together.
     *
     * @param specs The files, e.g. `listOf(llm(..), d1(..))`.
     * @param onProgress Called with 0..1 over all of them, by bytes.
     * @return "ready" once all are in place.
     * @throws IllegalStateException As [install], at the first file that fails; the files before it stay installed.
     */
    suspend fun installAll(specs: List<Spec>, onProgress: (Float) -> Unit): String {
        val missing = specs.filterNot(::installed)
        val total = missing.sumOf { it.bytes }.toFloat()
        var done = 0L
        for (s in missing) {
            install(s) { onProgress((done + it * s.bytes) / total) }
            done += s.bytes
        }
        onProgress(1f)
        return "ready"
    }

    private const val LLM_BYTES = 1_846_238_496L   // LFM3-1.7B-Q8_0.gguf
    private const val D1_BYTES = 1_846_240_576L    // d1-2B-Q8_0.gguf
    private const val EMBED_BYTES = 379_216_640L   // LFM2.5-Embedding-350M-Q8_0.gguf
    private const val OMNI_BYTES = 1_049_617_920L         // LFM3-Omni-2B-Q4_0.gguf
    private const val OMNI_MMPROJ_BYTES = 506_842_528L    // mmproj-LFM3-Omni-2B-Q8_0.gguf
    private const val VL_BYTES = 1_846_238_496L           // LFM3-VL-2B-Q8_0.gguf
    private const val VL_MMPROJ_BYTES = 203_031_872L      // mmproj-LFM3-VL-2B-Q8_0.gguf
}
