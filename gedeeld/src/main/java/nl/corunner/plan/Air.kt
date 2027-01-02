package nl.corunner.plan

import app.haaik.core.Mix
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/** De lucht op een dag tussen 7 en 21 uur: een woord voor het slechtste uur, en een waarschuwing als je je loop beter verzet. */
data class Air(val label: String, val warnings: List<String>) {
    companion object {
        /** Zelfde dienst als het weer, met dezelfde afronding van je plaats. De lucht is ongeveer vier dagen vooruit bekend. */
        fun url(lat: Double, lon: Double) = String.format(
            Locale.US, "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.1f&longitude=%.1f&hourly=ozone,pm2_5,european_aqi&forecast_days=6&timezone=auto", lat, lon,
        )

        /** Null als niet de hele dag bekend is: een halve dag zou een piek in de namiddag kunnen missen. */
        fun read(o: JSONObject, date: LocalDate): Air? {
            val h = o.getJSONObject("hourly")
            val time = h.getJSONArray("time")
            val hours = (0 until time.length()).filter { time.getString(it).startsWith("${date}T") }.associateBy { time.getString(it).substring(11, 13).toInt() }.filterKeys { it in 7..21 }
            fun values(key: String): Map<Int, Double>? = (h.opt(key) as? JSONArray)?.let { a -> hours.mapValues { a.optDouble(it.value) } }?.takeIf { v -> v.size == 15 && v.values.none { it.isNaN() } }
            val ozone = values("ozone") ?: return null
            val dust = values("pm2_5") ?: return null
            val index = values("european_aqi") ?: return null
            fun span(l: Collection<Int>) = if (l.size == hours.size) "de hele dag" else "tussen ${l.min()} en ${l.max() + 1} uur"
            val high = ozone.filterValues { it >= OZONE }.keys
            val dusty = dust.filterValues { it >= DUST }.keys
            return Air(
                LABELS.last { index.values.max() >= it.first }.second,
                listOfNotNull(
                    high.takeIf { it.isNotEmpty() }?.let { l ->
                        (if (ozone.values.max() >= OZONE_ALERT) "Zeer veel ozon" else "Veel ozon") + " ${span(l)}" + if (l.min() > 9) ". Loop liever 's ochtends" else ". Loop rustig en kort"
                    },
                    dusty.takeIf { it.isNotEmpty() }?.let { l -> "Veel fijn stof ${span(l)}. " + if (l.size == hours.size) "Loop rustig en kort, of verzet je loop" else "Loop liever op een ander uur" },
                ),
            )
        }

        /** Microgram per kubieke meter. 180 is de officiële informatiedrempel voor ozon. */
        private const val OZONE = 150.0
        private const val OZONE_ALERT = 180.0
        private const val DUST = 35.0

        /** Grenzen van de Europese luchtindex. */
        private val LABELS = listOf(Double.NEGATIVE_INFINITY to "goed", 20.0 to "vrij goed", 40.0 to "matig", 60.0 to "slecht", 80.0 to "zeer slecht")
    }
}

/**
 * Hoeveel van een lus bij een grote weg of snelweg loopt. Dat is verkeer uit de kaart, geen gemeten lucht.
 * De grenzen komen van 150 lussen rond Leuven: daar was de middelste 17%, en een op de vijf zat boven 30%.
 */
enum class Traffic(val label: String) {
    LITTLE("Weinig druk verkeer in de buurt"), SOME("Af en toe druk verkeer in de buurt"), MUCH("Veel druk verkeer in de buurt");

    companion object {
        fun share(m: Mix) = maxOf(m.noise, m.busy)

        /** Null als de kaart van de omgeving ontbreekt: dan lijkt elke lus rustig. */
        fun of(m: Mix): Traffic? {
            val s = share(m)
            return if (s >= 0.30) MUCH else if (s >= 0.15) SOME else if (m.forest + m.nature + m.water + m.built + m.noise > 0) LITTLE else null
        }
    }
}
