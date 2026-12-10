package app.nodel.spike

import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.nodel.AppGraph
import app.nodel.core.ai.AiException
import app.nodel.core.ai.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Debug builds only: what happens when a background job needs LFM3 and its engine isn't running, as when a check-in
 * or learning wakes Nodel with the phone locked. Started with `--ei model_bg_check <seconds>`: LFM3 is closed while
 * Nodel is open, and this job runs after that many seconds; send Nodel to the background meanwhile (Home, screen off).
 * It asks LFM3 one word and logs (tag Nodel, "[bg-model]") whether Nodel was in the foreground, whether the phone was
 * locked, whether LFM3's engine was already running, and what came back: an answer, or the exception and its failure
 * class. Nothing is saved; LFM3 is closed again after.
 */
class BackgroundModelCheck(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val g = AppGraph.get(ctx)
        val state = withContext(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.currentState }
        val locked = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val running = Engine.LLM.isRunning(ctx)
        val t0 = SystemClock.elapsedRealtime()
        val outcome = try {
            g.ai.local.generate("Answer with one word.", "Say yes.", maxTokens = 4); "answered"
        } catch (e: AiException) {
            "AiException ${e.failure} (${e.cause?.javaClass?.simpleName})"
        } catch (e: Exception) {
            "${e.javaClass.name}, not an AiException: ${e.message?.take(120)}"
        }
        Log.i(TAG, "[bg-model] Nodel $state, locked $locked, LFM3 running before $running: $outcome " +
            "in ${SystemClock.elapsedRealtime() - t0} ms")
        val closed = runCatching { g.ai.local.close() }.exceptionOrNull()?.let { "close failed: ${it.javaClass.simpleName}" } ?: "closed"
        Log.i(TAG, "[bg-model] $closed · done")
        return Result.success()
    }

    companion object {
        private const val TAG = "Nodel"

        /** Closes LFM3 now (Nodel is open, so the phone allows it) and runs the check after [seconds]. */
        suspend fun schedule(context: Context, seconds: Int) {
            AppGraph.get(context).ai.local.close()
            WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<BackgroundModelCheck>()
                .setInitialDelay(seconds.toLong(), TimeUnit.SECONDS).build())
            Log.i(TAG, "[bg-model] LFM3 closed; the check runs in $seconds s")
        }
    }
}
