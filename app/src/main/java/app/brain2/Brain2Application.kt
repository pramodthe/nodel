package app.brain2

import android.app.Application

class Brain2Application : Application() {

    override fun onCreate() {
        super.onCreate()
        // Starts the durable pipeline: job recovery, foreground drainer, embedding worker.
        AppGraph.get(this)
    }

    companion object {
        const val TAG = "Brain2"
    }
}
