package app.brain2

import android.app.Application

class Brain2Application : Application() {

    /** True when the user has saved a Fireworks API key — the optional cloud tier can then be offered. */
    val cloudConfigured: Boolean get() = AppGraph.get(this).ai.isCloudConfigured

    override fun onCreate() {
        super.onCreate()
        // Starts the durable pipeline: job recovery, foreground drainer, embedding worker.
        AppGraph.get(this)
    }

    companion object {
        const val TAG = "Brain2"
    }
}
