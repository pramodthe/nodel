package app.brain2.core.ai

import android.content.Context
import app.brain2.core.ai.engine.Engine

/**
 * LFM3-VL-2B (Liquid AI, 8-bit) on the phone: looks at meal photos (see [MediaModel]; its engine is [Engine.VL]).
 * Optional: without it a meal is estimated from what the user says.
 *
 * Measured on a realme GT 7 Pro (7 Dec 2026): 7 of 7 stock meal photos named, with plausible calories, about 13 s a
 * photo; a blank wall was still taken for food. LFM3-Omni named them too, but its calories were far off, so meals stay
 * with this model and Omni reads documents and voice.
 */
class LocalVlm(context: Context) : MediaModel(context, Engine.VL, MODEL_FILE, MMPROJ_FILE, 1_500_000_000L, 150_000_000L, 4096, TAG) {
    companion object {
        const val TAG = "Brain2Vision"
        const val MODEL_FILE = "LFM3-VL-2B-Q8_0.gguf"
        const val MMPROJ_FILE = "mmproj-LFM3-VL-2B-Q8_0.gguf"
        /** Hugging Face source of [MODEL_FILE] and [MMPROJ_FILE]. */
        const val MODEL_REPO = "LiquidAI/LFM3-VL-2B-GGUF"
    }
}
