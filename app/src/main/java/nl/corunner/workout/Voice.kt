package nl.corunner.workout

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import java.util.Locale

/** De gesproken coach (Nederlands) en de aftelpiepjes. */
class Voice(context: Context) {
    var enabled = true
    private var ready = false
    private val tones = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull()
    private val tts = TextToSpeech(context.applicationContext, ::onInit)

    private fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val dutch = Locale.forLanguageTag("nl-NL")
        if (tts.isLanguageAvailable(dutch) >= TextToSpeech.LANG_AVAILABLE) tts.language = dutch
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        ready = true
    }

    fun say(text: String) {
        if (enabled && ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
    }

    fun beep(long: Boolean = false) {
        tones?.startTone(ToneGenerator.TONE_PROP_BEEP, if (long) 400 else 120)
    }

    fun release() {
        tts.shutdown()
        tones?.release()
    }
}
