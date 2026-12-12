package app.nodel

import android.app.Activity
import android.content.Intent

/** Release builds have no test hooks: see the debug version of this object. */
object DebugHooks {
    /** Release builds have no model lab (benchmarks and model checks). */
    const val HAS_LAB = false

    /** Release builds have no demo mode: its stand-ins are debug features. */
    const val HAS_DEMO_MODE = false

    /** Always false: release builds have no demo mode. */
    @Suppress("UNUSED_PARAMETER")
    fun demoMode(context: android.content.Context): Boolean = false

    /** Does nothing: release builds have no demo mode. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun setDemoMode(context: android.content.Context, graph: AppGraph, on: Boolean): String = ""

    @Suppress("UNUSED_PARAMETER")
    fun handle(activity: Activity, intent: Intent, graph: AppGraph) = Unit

    /** Shows nothing: release builds have no model lab. */
    @Suppress("UNUSED_PARAMETER")
    @androidx.compose.runtime.Composable
    fun Lab(context: android.content.Context, lines: List<String>, log: (String) -> Unit, autoSpike: String?) = Unit
}
