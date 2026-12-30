package nl.corunner.shared

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class Split(val km: Int, val durationMs: Long, val avgHr: Int?)

enum class Feeling(val label: String) { LIGHT("Licht"), GOOD("Goed"), HEAVY("Zwaar") }

/** Een afgeronde training. Het JSON-formaat is gelijk aan dat van versie 0.1: oude geschiedenis blijft leesbaar. */
data class WorkoutSummary(
    val startEpochMs: Long,
    val intervals: Boolean,
    val activeMs: Long,
    val distanceM: Double,
    val calories: Double,
    val avgHr: Int?,
    val maxHr: Int?,
    val avgCadence: Int?,
    val steps: Long,
    val elevationGainM: Double,
    val splits: List<Split>,
    val zoneMs: List<Long>,
    /** Breedte, lengte en (sinds 0.6) seconden sinds de start. */
    val route: List<DoubleArray>,
    /** Nep-training om de schermen te bekijken: telt nergens mee en gaat niet naar de gsm. */
    val demo: Boolean = false,
    /** De training uit het schema die je hiermee liep. */
    val sessionId: String? = null,
    val feeling: Feeling? = null,
    val pain: Boolean = false,
    /** Hoe lang je voet de grond raakt per stap (ms) en hoeveel je op en neer gaat (cm); enkel als het horloge dat meet. */
    val contactMs: Double? = null,
    val bounceCm: Double? = null,
    /** Verschil in tijd tussen je twee passen, in procent; zie [StepBalance]. */
    val imbalance: Double? = null,
    /** Uit de ruwe sensoren: armzwaai (graden), landing (g), schommeling van je pas (procent) en gedaalde meters. */
    val armDeg: Double? = null,
    val landingG: Double? = null,
    val rhythm: Double? = null,
    val descentM: Double? = null,
    /** Hoeveel slagen je hartslag zakte in de minuut na de loop. */
    val recovery: Int? = null,
    /** VO₂max volgens het horloge zelf. */
    val vo2: Double? = null,
    val track: Track? = null,
    /** Aan elkaar geplakt uit trainingen met deze starttijden; leeg bij een gewone training. */
    val parts: List<Long> = emptyList(),
) {
    val avgPaceSecPerKm: Double? get() = if (distanceM > 50) activeMs / distanceM else null

    /** Uit de getelde stappen: wat Health Services als gemiddelde gaf, klopte op de OnePlus Watch 3 niet (39 in plaats van 149). */
    val cadence: Int? get() = perMinute(steps, activeMs) ?: avgCadence?.takeIf { it >= MIN_CADENCE }

    /** Meter per stap. */
    val stepLengthM: Double? get() = if (cadence != null && steps > 0 && distanceM > 50) (distanceM / steps).takeIf { it in 0.3..2.5 } else null

    fun toJson(): JSONObject = JSONObject()
        .put("start", startEpochMs)
        .put("intervals", intervals)
        .put("activeMs", activeMs)
        .put("distanceM", distanceM)
        .put("calories", calories)
        .put("avgHr", avgHr ?: JSONObject.NULL)
        .put("maxHr", maxHr ?: JSONObject.NULL)
        .put("avgCadence", avgCadence ?: JSONObject.NULL)
        .put("steps", steps)
        .put("elevationGainM", elevationGainM)
        .put("splits", JSONArray().also { a ->
            splits.forEach { a.put(JSONObject().put("km", it.km).put("ms", it.durationMs).put("hr", it.avgHr ?: JSONObject.NULL)) }
        })
        .put("zoneMs", JSONArray(zoneMs))
        .put("route", JSONArray().also { a -> route.forEach { p -> a.put(JSONArray().also { j -> p.forEach { j.put(it) } }) } })
        .also {
            if (demo) it.put("demo", true)
            if (sessionId != null) it.put("sessie", sessionId)
            if (feeling != null) it.put("gevoel", feeling.name)
            if (pain) it.put("pijn", true)
            if (contactMs != null) it.put("contact", contactMs)
            if (bounceCm != null) it.put("opneer", bounceCm)
            if (imbalance != null) it.put("verschil", imbalance)
            if (armDeg != null) it.put("arm", armDeg)
            if (landingG != null) it.put("landing", landingG)
            if (rhythm != null) it.put("ritme", rhythm)
            if (descentM != null) it.put("daling", descentM)
            if (recovery != null) it.put("herstel", recovery)
            if (vo2 != null) it.put("vo2", vo2)
            if (track != null) it.put("verloop", track.toJson())
            if (parts.isNotEmpty()) it.put("delen", JSONArray(parts))
        }

    companion object {
        private const val MIN_CADENCE = 60

        fun perMinute(steps: Long, activeMs: Long): Int? = if (activeMs < 30_000) null else (steps * 60_000.0 / activeMs).roundToInt().takeIf { it in MIN_CADENCE..260 }

        fun fromJson(o: JSONObject): WorkoutSummary {
            val splits = o.optJSONArray("splits") ?: JSONArray()
            val zones = o.optJSONArray("zoneMs") ?: JSONArray()
            val route = o.optJSONArray("route") ?: JSONArray()
            return WorkoutSummary(
                startEpochMs = o.getLong("start"),
                intervals = o.optBoolean("intervals"),
                activeMs = o.getLong("activeMs"),
                distanceM = o.optDouble("distanceM", 0.0),
                calories = o.optDouble("calories", 0.0),
                avgHr = o.intOrNull("avgHr"),
                maxHr = o.intOrNull("maxHr"),
                avgCadence = o.intOrNull("avgCadence"),
                steps = o.optLong("steps"),
                elevationGainM = o.optDouble("elevationGainM", 0.0),
                splits = List(splits.length()) { i ->
                    splits.getJSONObject(i).let { Split(it.getInt("km"), it.getLong("ms"), it.intOrNull("hr")) }
                },
                zoneMs = List(zones.length()) { zones.getLong(it) },
                route = List(route.length()) { i -> route.getJSONArray(i).let { DoubleArray(it.length(), it::getDouble) } },
                demo = o.optBoolean("demo"),
                sessionId = o.optString("sessie").ifEmpty { null },
                feeling = Feeling.entries.firstOrNull { it.name == o.optString("gevoel") },
                pain = o.optBoolean("pijn"),
                contactMs = o.numberOrNull("contact"),
                bounceCm = o.numberOrNull("opneer"),
                imbalance = o.numberOrNull("verschil"),
                armDeg = o.numberOrNull("arm"),
                landingG = o.numberOrNull("landing"),
                rhythm = o.numberOrNull("ritme"),
                descentM = o.numberOrNull("daling"),
                recovery = o.intOrNull("herstel"),
                vo2 = o.numberOrNull("vo2"),
                track = o.optJSONObject("verloop")?.let(Track::fromJson),
                parts = o.optJSONArray("delen")?.let { a -> List(a.length()) { a.getLong(it) } }.orEmpty(),
            )
        }

        private fun JSONObject.numberOrNull(key: String): Double? = if (isNull(key)) null else optDouble(key).takeIf { it.isFinite() }

        private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else optInt(key)
    }
}
