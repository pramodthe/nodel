package app.brain2.live

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Whether a Live conversation is on. While it is, background model work waits: memory learning from chat turns and
 * from notes. On the NPU next to Live it made LFM3-Omni's speech three to four times slower than it plays (4.0 s of
 * speech took 14.6 s to make on 7 Dec), so the voice stuttered. What waits is learned when Live ends; nothing is lost.
 */
object LiveActivity {
    /** True from the start of a Live session until it ends. */
    val on = MutableStateFlow(false)
}
