package nl.corunner.shared

import java.util.Locale
import kotlin.math.roundToInt

object Format {
    fun duration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    fun seconds(sec: Int): String = duration(sec * 1000L)

    /** Kilometers met een komma: 4,93 */
    fun km(meters: Double): String = String.format(Locale.GERMANY, "%.2f", meters / 1000)

    /** Met een komma: 2,1 */
    fun one(value: Double, digits: Int = 1): String = String.format(Locale.GERMANY, "%.${digits}f", value)

    fun pace(secPerKm: Double?): String {
        if (secPerKm == null || secPerKm.isNaN() || secPerKm <= 0 || secPerKm > 1800) return "--:--"
        val sec = secPerKm.roundToInt()
        return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)
    }

    fun spokenPace(secPerKm: Double): String {
        val sec = secPerKm.roundToInt()
        return "${sec / 60} minuten ${sec % 60}"
    }

    fun spokenDuration(ms: Long): String {
        val total = ms / 1000
        return listOfNotNull(
            (total / 60).takeIf { it > 0 }?.let { "$it minuten" },
            (total % 60).takeIf { it > 0 }?.let { "$it seconden" },
        ).joinToString(" ")
    }
}
