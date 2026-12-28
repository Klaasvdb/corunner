package nl.corunner.workout

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class Haptics(context: Context) {
    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
        else context.getSystemService(Vibrator::class.java)

    private fun pattern(vararg timings: Long) = vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))

    fun runStart() = pattern(0, 400, 150, 400, 150, 400)
    fun walkStart() = pattern(0, 250, 200, 250)
    fun lap() = pattern(0, 150, 100, 150)
    fun alert() = pattern(0, 600, 200, 600)
    fun left() = pattern(0, 150, 120, 150)
    fun right() = pattern(0, 150, 120, 150, 120, 150)
    fun lost() = pattern(0, 500, 200, 500, 200, 500)
    fun done() = pattern(0, 800)
    fun countdown() = vibrator.vibrate(VibrationEffect.createOneShot(80, 200))
    fun tick() = vibrator.vibrate(VibrationEffect.createOneShot(25, 255))
}
