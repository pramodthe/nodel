package app.brain2.spike

import android.os.SystemClock
import app.brain2.core.ai.AiClient
import app.brain2.core.ai.ModelInstaller
import app.brain2.core.privacy.CloudPayload
import app.brain2.core.privacy.ConsentLevel

/**
 * Model lab checks for the phone's model (Qwen3.5-4B on the NPU) and the optional cloud model (Fireworks): status,
 * download, warm-up, and a one-word hello on each.
 *
 * @param ai The app's models.
 * @param log Where each result line goes (the lab screen and logcat).
 */
class SpikeRunner(private val ai: AiClient, private val log: (String) -> Unit) {

    /** Logs whether the phone's model is downloaded, where it is loaded, and whether a cloud key is saved. */
    fun status() {
        log("Qwen: ${ai.modelStatus()} · ${ai.onDeviceModelName()} · ${ai.local.modelFile.length() / 1_000_000} MB on disk")
        log("Cloud: " + if (ai.cloudConfigured) "Fireworks key saved · ${ai.cloudModel}" else "no Fireworks key (phone only)")
    }

    /** Downloads the phone's model (2.6 GB, resumable), logging progress every 10%. */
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
