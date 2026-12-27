package nl.corunner.plan

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** Het weer op een dag tussen 7 en 21 uur, met wat voor lopers telt. */
data class Weather(val low: Int, val high: Int, val rain: Int, val warnings: List<String>) {
    companion object {
        /** Open-Meteo is gratis en vraagt geen sleutel. De plaats gaat afgerond op ongeveer tien kilometer de deur uit. */
        fun url(lat: Double, lon: Double) = String.format(
            Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f&hourly=temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,wind_gusts_10m&forecast_days=8&timezone=auto", lat, lon,
        )

        fun read(o: JSONObject, date: LocalDate): Weather? {
            val h = o.getJSONObject("hourly")
            val time = h.getJSONArray("time")
            val hours = (0 until time.length()).filter { time.getString(it).startsWith("${date}T") && time.getString(it).substring(11, 13).toInt() in 7..21 }
            if (hours.isEmpty()) return null
            fun hour(i: Int) = time.getString(i).substring(11, 13).toInt()
            fun value(key: String, i: Int): Double = (h.opt(key) as? JSONArray)?.optDouble(i)?.takeIf { !it.isNaN() } ?: 0.0
            fun span(l: List<Int>): String = if (l.size == hours.size) "de hele dag" else "tussen ${hour(l.first())} en ${hour(l.last()) + 1} uur"
            val codes = hours.associateWith { value("weather_code", it).toInt() }
            fun warn(text: String, test: (Int) -> Boolean) = hours.filter(test).takeIf { it.isNotEmpty() }?.let { "$text ${span(it)}" }
            return Weather(
                hours.minOf { value("temperature_2m", it) }.roundToInt(), hours.maxOf { value("temperature_2m", it) }.roundToInt(), hours.maxOf { value("precipitation_probability", it) }.roundToInt(),
                listOfNotNull(
                    warn("Kans op onweer") { codes.getValue(it) >= 95 }?.plus(". Loop dan niet buiten"),
                    warn("Kans op gladheid") { codes.getValue(it) in ICE || value("temperature_2m", it) <= 1 && value("precipitation", it) > 0 },
                    warn("Hitte") { value("apparent_temperature", it) >= 28 }?.plus(". Loop vroeg of laat, trager, en drink genoeg"),
                    warn("Strenge kou") { value("apparent_temperature", it) <= -10 },
                    warn("Harde windstoten") { value("wind_gusts_10m", it) >= 70 }?.plus(". Mijd het bos"),
                ),
            )
        }

        private val ICE = setOf(56, 57, 66, 67, 71, 73, 75, 77, 85, 86)
    }
}
