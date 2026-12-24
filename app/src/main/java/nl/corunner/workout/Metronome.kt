package nl.corunner.workout

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.corunner.data.MetronomeOutput
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class Metronome(context: Context, private val haptics: Haptics) {
    @Volatile var bpm = 170
    @Volatile var output = MetronomeOutput.SOUND

    private val soundPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val clickId = soundPool.load(writeClickWav(context).absolutePath, 1)
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    fun start(scope: CoroutineScope) {
        if (isRunning) return
        job = scope.launch(Dispatchers.Default) {
            // Telkens vanaf het geplande moment verder tellen, zodat kleine vertragingen niet optellen.
            var next = SystemClock.elapsedRealtime()
            while (isActive) {
                tick()
                next += 60_000 / bpm.coerceIn(MIN_BPM, MAX_BPM)
                val wait = next - SystemClock.elapsedRealtime()
                if (wait > 0) delay(wait) else next = SystemClock.elapsedRealtime()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun release() {
        stop()
        soundPool.release()
    }

    private fun tick() {
        if (output != MetronomeOutput.VIBRATE) soundPool.play(clickId, 1f, 1f, 1, 0, 1f)
        if (output != MetronomeOutput.SOUND) haptics.tick()
    }

    companion object {
        const val MIN_BPM = 100
        const val MAX_BPM = 220
        private const val RATE = 44_100

        /** Maakt het tikgeluid zelf: 30 ms van een uitdovende toon van 2 kHz. */
        private fun writeClickWav(context: Context): File {
            val file = File(context.cacheDir, "click.wav")
            if (file.exists()) return file
            val samples = (RATE * 0.03).toInt()
            val size = samples * 2
            val wav = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
            wav.put("RIFF".toByteArray()).putInt(36 + size).put("WAVE".toByteArray())
            wav.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            wav.putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
            wav.put("data".toByteArray()).putInt(size)
            repeat(samples) {
                val t = it.toDouble() / RATE
                wav.putShort((Short.MAX_VALUE * sin(2 * PI * 2000 * t) * exp(-180 * t) * 0.9).toInt().toShort())
            }
            file.writeBytes(wav.array())
            return file
        }
    }
}
