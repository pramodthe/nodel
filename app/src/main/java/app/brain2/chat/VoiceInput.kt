package app.brain2.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Live voice input for the assistant: the platform's on-device recogniser (nothing leaves the phone), partial words
 * shown as you speak, the final text sent as a message.
 */
class VoiceInput(private val context: Context, private val onPartial: (String) -> Unit, private val onFinal: (String) -> Unit,
                 private val onError: (String) -> Unit) {
    var listening by mutableStateOf(false)
        private set
    private var rec: SpeechRecognizer? = null

    fun start() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) { onError("On-device speech recognition isn't available on this phone."); return }
        stop()
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(type: Int, p: Bundle?) {}
            override fun onError(error: Int) {
                listening = false; release()
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT && error != SpeechRecognizer.ERROR_CLIENT)
                    onError(when (error) {
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> "I couldn't hear that: speech on this phone isn't ready. Try again in a moment."
                        SpeechRecognizer.ERROR_AUDIO -> "I couldn't use the microphone just now."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Brain2 needs the microphone to listen."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Still finishing the last one. Try again in a moment."
                        else -> "I couldn't hear that. Try again."
                    })
            }
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial) }
            override fun onResults(b: Bundle?) {
                listening = false
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onFinal)
                release()
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        listening = true
    }

    fun stop() { rec?.stopListening() }
    fun release() { rec?.destroy(); rec = null; listening = false }
}
