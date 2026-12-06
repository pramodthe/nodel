package app.brain2.spike

import android.os.SystemClock
import kotlinx.coroutines.launch
import app.brain2.core.ai.AiClient
import app.brain2.core.ai.ModelInstaller
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel

/**
 * Model lab checks for the phone's model (LFM3-1.7B on the NPU) and the optional cloud model (Fireworks): status,
 * download, warm-up, a one-word hello on each, and whether cancelling a call stops the phone's generation.
 *
 * @param context For the engine's log.
 * @param ai The app's models.
 * @param log Where each result line goes (the lab screen and logcat).
 */
class SpikeRunner(private val context: android.content.Context, private val ai: AiClient, private val log: (String) -> Unit) {

    /** Logs whether the phone's model is downloaded, where it is loaded, and whether a cloud key is saved. */
    fun status() {
        log("Phone model: ${ai.modelStatus()} · ${ai.onDeviceModelName()} · ${ai.local.modelFile.length() / 1_000_000} MB on disk")
        log("Cloud: " + if (ai.cloudConfigured) "Fireworks key saved · ${ai.cloudModel}" else "no Fireworks key (phone only)")
    }

    /** Downloads the phone's model (1.8 GB, resumable), logging progress every 10%. */
    suspend fun download() {
        var last = -1
        val r = runCatching {
            ModelInstaller.install(ModelInstaller.llm(ai.local)) { p ->
                val pct = (p * 100).toInt()
                if (pct / 10 != last / 10) { last = pct; log("downloaded $pct%") }
            }
        }
        log(r.fold({ "download: $it" }, { "download FAILED: ${it.message}" }))
    }

    /** Loads the phone's model and logs how long it took and on which unit. */
    suspend fun warmUp() {
        val r = runCatching { ai.warmUp() }
        log(r.fold({ "warm-up done in $it ms on ${ai.onDeviceModelName()}" }, { "warm-up FAILED: ${it.message}" }))
    }

    /**
     * Starts a long generation on the phone, cancels it after 1.5 s, and logs the engine's own account of how many
     * tokens it wrote: a few dozen means the cancel stopped it, hundreds that it ran on.
     */
    suspend fun cancel() {
        ai.warmUp()
        val job = kotlinx.coroutines.coroutineScope {
            val j = launch { runCatching { ai.onDeviceText("Count from 1 to 400, one number per line.", maxTokens = 1200) } }
            kotlinx.coroutines.delay(1_500); j.cancel(); j.join(); j
        }
        log("[cancel] call cancelled: ${job.isCancelled}")
        kotlinx.coroutines.delay(2_000)   // let the engine finish writing its log
        val lines = app.brain2.core.ai.engine.Engine.LLM.logFile(context).readLines()
        lines.filter { "eval time" in it || "stop processing" in it || "cancel" in it }.takeLast(3).forEach { log("[cancel] engine: ${it.trim()}") }
        hello()   // the engine still answers afterwards
    }

    /** Asks the phone's model, then the cloud model if a key is saved, for one word, and logs each answer and time. */
    suspend fun hello() {
        val prompt = "Reply with exactly one word: ready"
        val t0 = SystemClock.elapsedRealtime()
        runCatching { ai.onDeviceText(prompt, maxTokens = 8).value }
            .onSuccess { log("[phone] ${ai.onDeviceModelName()} in ${SystemClock.elapsedRealtime() - t0} ms: $it") }
            .onFailure { log("[phone] FAILED after ${SystemClock.elapsedRealtime() - t0} ms: ${it.message?.take(200)}") }
        if (!ai.cloudConfigured) { log("[cloud] skipped: no Fireworks key"); return }
        val t1 = SystemClock.elapsedRealtime()
        val payload = (CloudPayload.seal(prompt, emptyList(), ConsentLevel.ONE_ITEM) as? CloudPayload.Outcome.Sealed)?.payload
            ?: return log("[cloud] blocked by the leak checks")
        runCatching { ai.cloudText(payload, maxTokens = 8).value }
            .onSuccess { log("[cloud] ${ai.lastCloudModel} in ${SystemClock.elapsedRealtime() - t1} ms: $it") }
            .onFailure { log("[cloud] FAILED after ${SystemClock.elapsedRealtime() - t1} ms: ${it.message?.take(200)}") }
    }
}
