package app.brain2

import android.app.Application

class Brain2Application : Application() {

    override fun onCreate() {
        super.onCreate()
        // Android runs this in every process of the app, including the model engines' (":llm", see core/ai/engine),
        // which only host llama.cpp: the app itself starts in the main process only.
        if (getProcessName() != packageName) return
        // Starts the durable pipeline: job recovery, foreground drainer, embedding worker.
        AppGraph.get(this)
    }

    companion object {
        const val TAG = "Brain2"
    }
}
