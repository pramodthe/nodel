package app.brain2.agent.device

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper

/**
 * Rings the phone so it can be found: the alarm sound, through the alarm channel (which plays even on silent), for a
 * set time or until stopped. One ring at a time. While it rings the alarm volume is at its loudest; afterwards it goes
 * back to what it was, or as close as Android allows (apps can't set the alarm volume below a minimum).
 */
object PhoneRinger {
    /**
     * A ring that has started.
     *
     * @property volumeAfter The alarm volume once the ring stops, as a percentage, e.g. 37.
     * @property exact False if Android won't let Brain2 put the alarm volume back as low as it was.
     */
    data class Started(val volumeAfter: Int, val exact: Boolean)

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var playing: Ringtone? = null
    @Volatile private var audio: AudioManager? = null
    @Volatile private var restoreTo: Int? = null

    /**
     * Starts ringing.
     *
     * @param seconds How long, e.g. 30; it stops by itself after that.
     * @return The ring, or null if the phone has no sound to play.
     */
    fun start(context: Context, seconds: Int): Started? {
        stop()
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return null
        val tone = RingtoneManager.getRingtone(context, uri) ?: return null
        tone.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        tone.isLooping = true
        val am = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_ALARM
        val before = am.getStreamVolume(stream)
        val back = maxOf(before, am.getStreamMinVolume(stream))
        audio = am
        restoreTo = back
        am.setStreamVolume(stream, am.getStreamMaxVolume(stream), 0)
        tone.play()
        playing = tone
        main.postDelayed({ if (playing === tone) stop() }, seconds * 1000L)
        return Started(back * 100 / am.getStreamMaxVolume(stream).coerceAtLeast(1), exact = back == before)
    }

    /** Stops the ring, if one is playing, and puts the alarm volume back. */
    fun stop() {
        playing?.stop()
        playing = null
        restoreTo?.let { v -> audio?.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) }
        restoreTo = null
    }
}
