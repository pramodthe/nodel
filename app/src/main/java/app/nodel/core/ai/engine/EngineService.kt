package app.nodel.core.ai.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Process
import android.util.Log
import kotlin.concurrent.thread

/**
 * Hosts one llama.cpp server in a process of its own: each [Engine] has a subclass declared in the manifest with its
 * own `android:process`.
 *
 * Inside that process the server runs through [ServerBridge], so it can load the NPU's vendor library. Stopping an
 * engine ends its process, which frees the model's memory and starts the next run fresh (llama-server keeps state in
 * its process, such as its count of interrupts, so it can't be stopped and started again within one). A crash in
 * llama.cpp ends only this process, never Nodel's screens. It is a foreground service because Android's low-memory
 * killer ended a background engine holding 1.4 GB of NPU memory.
 *
 * Commands: [ACTION_START] with [EXTRA_ARGS] (the server's command line, without host and port) starts the server
 * once; [ACTION_STOP] ends the process.
 */
abstract class EngineService : Service() {
    /** Which engine this process hosts. */
    abstract val engine: Engine
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Log.i(TAG, "${engine.name}: stopping (process ${Process.myPid()})")
                stopSelf()
                Process.killProcess(Process.myPid())
            }
            ACTION_START -> if (!running) {
                running = true
                foreground()
                val lib = applicationInfo.nativeLibraryDir
                // Where the DSP looks for its half of the NPU backend (libggml-htp-vNN.so): our folder, then the vendor's.
                android.system.Os.setenv("ADSP_LIBRARY_PATH", "$lib;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
                val args = listOf("--host", "127.0.0.1", "--port", "${engine.port}") + intent.getStringArrayListExtra(EXTRA_ARGS).orEmpty()
                Log.i(TAG, "${engine.name}: starting in process ${Process.myPid()} on port ${engine.port}")
                thread(name = "llama-server-${engine.name}") {
                    val code = ServerBridge.run(args.toTypedArray(), engine.logFile(this).path)
                    Log.i(TAG, "${engine.name}: server returned $code; ending the process")
                    Process.killProcess(Process.myPid())
                }
                thread(name = "engine-watchdog", isDaemon = true) { endWithApp() }
            }
        }
        return START_NOT_STICKY
    }

    // Only Nodel's main process knows the engine's key, so once it is gone (swiped away, or ended by Android) no one
    // can use the engine: end it rather than hold the model's memory and a notification.
    private fun endWithApp() {
        val am = getSystemService(android.app.ActivityManager::class.java)
        while (true) {
            Thread.sleep(5_000)
            if (am.runningAppProcesses.orEmpty().none { it.processName == packageName }) {
                Log.i(TAG, "${engine.name}: Nodel's main process is gone; ending the engine")
                Process.killProcess(Process.myPid())
            }
        }
    }

    private fun foreground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "On-device AI", NotificationManager.IMPORTANCE_MIN))
        val note = Notification.Builder(this, CHANNEL).setContentTitle("Nodel's AI is ready on this phone")
            .setSmallIcon(android.R.drawable.stat_notify_sync).setOngoing(true).build()
        startForeground(engine.port, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    }

    companion object {
        const val TAG = "NodelEngine"
        const val ACTION_START = "app.nodel.core.ai.engine.START"
        const val ACTION_STOP = "app.nodel.core.ai.engine.STOP"
        const val EXTRA_ARGS = "args"
        private const val CHANNEL = "engine"
    }
}

/** The language model's engine (LFM3), in process ":llm". */
class LlmEngineService : EngineService() { override val engine = Engine.LLM }

/** The decision model's engine (d1), in process ":d1". */
class D1EngineService : EngineService() { override val engine = Engine.D1 }

/** The embedding model's engine (LFM2.5-Embedding), in process ":embed". */
class EmbedEngineService : EngineService() { override val engine = Engine.EMBED }

/** LFM3-Omni's engine (photos, the text in them, and voice), in process ":omni"; stopped when idle (see LocalOmni). */
class OmniEngineService : EngineService() { override val engine = Engine.OMNI }

/** The meal-photo model's engine (LFM3-VL), in process ":vl"; stopped when idle (see LocalVlm). */
class VlEngineService : EngineService() { override val engine = Engine.VL }

/** The screen agent's engine (GUI-Owl 1.5 2B, a model that operates a phone from screenshots), in process ":gui". */
class GuiEngineService : EngineService() { override val engine = Engine.GUI }
