package nl.corunner.shared

import org.json.JSONArray
import org.json.JSONObject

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
    val route: List<DoubleArray>,
    /** Nep-training om de schermen te bekijken: telt nergens mee en gaat niet naar de gsm. */
    val demo: Boolean = false,
    /** De training uit het schema die je hiermee liep. */
    val sessionId: String? = null,
    val feeling: Feeling? = null,
    val pain: Boolean = false,
) {
    val avgPaceSecPerKm: Double? get() = if (distanceM > 50) activeMs / distanceM else null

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
        .put("route", JSONArray().also { a -> route.forEach { a.put(JSONArray().put(it[0]).put(it[1])) } })
        .also {
            if (demo) it.put("demo", true)
            if (sessionId != null) it.put("sessie", sessionId)
            if (feeling != null) it.put("gevoel", feeling.name)
            if (pain) it.put("pijn", true)
        }

    companion object {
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
                route = List(route.length()) { i -> route.getJSONArray(i).let { doubleArrayOf(it.getDouble(0), it.getDouble(1)) } },
                demo = o.optBoolean("demo"),
                sessionId = o.optString("sessie").ifEmpty { null },
                feeling = Feeling.entries.firstOrNull { it.name == o.optString("gevoel") },
                pain = o.optBoolean("pijn"),
            )
        }

        private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else optInt(key)
    }
}
