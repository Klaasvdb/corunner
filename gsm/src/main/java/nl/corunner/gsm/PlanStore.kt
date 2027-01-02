package nl.corunner.gsm

import android.content.Context
import android.util.Log
import app.haaik.data.Net
import app.haaik.data.attempt
import app.haaik.data.writeSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.corunner.plan.Air
import nl.corunner.plan.Alerts
import nl.corunner.plan.Plan
import nl.corunner.plan.Verdict
import nl.corunner.plan.Weather
import nl.corunner.shared.Feeling
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

data class StartPoint(val name: String, val lat: Double, val lon: Double)

/** De lus die je voor een training koos; [bikeM] is hoe ver je eerst fietst. */
data class LoopChoice(val route: String, val bikeM: Int)

data class PlanData(
    val plan: Plan? = null,
    val verdicts: Map<Long, Verdict> = emptyMap(),
    /** Voorstellen die je al beantwoordde. */
    val closed: Set<String> = emptySet(),
    val loops: Map<String, LoopChoice> = emptyMap(),
    val eveBefore: Boolean = true,
    /** Minuten na middernacht. */
    val eveAt: Int = 20 * 60,
    val sameDay: Boolean = true,
    val dayAt: Int = 8 * 60,
    /** Hoe ver je wil fietsen naar een mooiere lus; 0 is niet. */
    val bikeKm: Int = 5,
    val alerts: Alerts = Alerts(),
) {
    fun toJson(): JSONObject = JSONObject().put("schema", plan?.toJson() ?: JSONObject.NULL)
        .put("oordeel", JSONObject().also { o -> verdicts.forEach { (k, v) -> o.put("$k", JSONObject().put("gevoel", v.feeling?.name ?: JSONObject.NULL).put("pijn", v.pain)) } })
        .put("beantwoord", JSONArray(closed.toList())).put("lussen", JSONObject().also { o -> loops.forEach { (k, v) -> o.put(k, JSONObject().put("route", v.route).put("fiets", v.bikeM)) } })
        .put("avond", eveBefore).put("avondOm", eveAt).put("dag", sameDay).put("dagOm", dayAt).put("fietsKm", bikeKm).put("meldingen", alerts.toJson())

    companion object {
        fun fromJson(o: JSONObject): PlanData {
            val v = o.getJSONObject("oordeel")
            val c = o.getJSONArray("beantwoord")
            val l = o.getJSONObject("lussen")
            return PlanData(
                o.optJSONObject("schema")?.let(Plan::fromJson),
                v.keys().asSequence().associate { k -> k.toLong() to v.getJSONObject(k).let { x -> Verdict(Feeling.entries.firstOrNull { it.name == x.optString("gevoel") }, x.optBoolean("pijn")) } },
                List(c.length()) { c.getString(it) }.toSet(), l.keys().asSequence().associateWith { k -> l.getJSONObject(k).let { LoopChoice(it.getString("route"), it.getInt("fiets")) } },
                o.getBoolean("avond"), o.getInt("avondOm"), o.getBoolean("dag"), o.getInt("dagOm"), o.getInt("fietsKm"), Alerts.fromJson(o.optJSONObject("meldingen")),
            )
        }
    }
}

/** Je schema en alles wat erbij hoort, in een bestand op de gsm. Vertrekpunten staan apart: die gaan niet mee in de back-up van Google. */
class PlanStore(context: Context) {
    private val file = File(context.filesDir, "schema.json")
    private val spots = File(context.noBackupFilesDir, "vertrekpunten.json")
    private val lock = Mutex()
    private val state = MutableStateFlow<PlanData?>(null)
    private val places = MutableStateFlow<List<StartPoint>>(emptyList())

    /** Null zolang er nog niet gelezen is. */
    val data: StateFlow<PlanData?> = state
    val starts: StateFlow<List<StartPoint>> = places

    suspend fun load(): PlanData = lock.withLock { read() }

    private suspend fun read(): PlanData = state.value ?: withContext(Dispatchers.IO) {
        fun <T> open(f: File, none: T, parse: (String) -> T): T = if (!f.exists()) none else try {
            parse(f.readText())
        } catch (e: Exception) {
            // Onleesbaar: opzijzetten in plaats van overschrijven.
            Log.e("Corunner", "${f.name} is beschadigd", e)
            f.renameTo(File("${f.path}.stuk"))
            none
        }
        places.value = open(spots, emptyList()) { t -> JSONArray(t).let { a -> List(a.length()) { i -> a.getJSONObject(i).let { StartPoint(it.getString("naam"), it.getDouble("lat"), it.getDouble("lon")) } } } }
        open(file, PlanData()) { PlanData.fromJson(JSONObject(it)) }
    }.also { state.value = it }

    suspend fun update(change: (PlanData) -> PlanData) = lock.withLock {
        val new = change(read())
        withContext(Dispatchers.IO) { file.writeSafely(new.toJson().toString().toByteArray()) }
        state.value = new
    }

    suspend fun saveStarts(list: List<StartPoint>) = lock.withLock {
        read()
        withContext(Dispatchers.IO) {
            spots.writeSafely(JSONArray().also { a -> list.forEach { a.put(JSONObject().put("naam", it.name).put("lat", it.lat).put("lon", it.lon)) } }.toString().toByteArray())
        }
        places.value = list
    }
}

/** Weer en lucht voor een dag; null zonder internet of als de dag te ver weg is. Een uur lang dezelfde voorspelling. */
object Forecast {
    private class Source {
        private var url = ""
        private var at = 0L
        private var last: JSONObject? = null
        private val lock = Mutex()

        suspend fun get(want: String): JSONObject? = lock.withLock {
            if (want != url || last == null || System.currentTimeMillis() - at > 3_600_000) {
                last = withContext(Dispatchers.IO) { Net.get(null, want, 8000) }?.let { JSONObject(String(it)) } ?: return null
                url = want
                at = System.currentTimeMillis()
            }
            last
        }
    }

    private val weather = Source()
    private val air = Source()

    suspend fun on(date: LocalDate, lat: Double, lon: Double): Weather? = attempt { weather.get(Weather.url(lat, lon))?.let { Weather.read(it, date) } }.getOrNull()

    suspend fun air(date: LocalDate, lat: Double, lon: Double): Air? = attempt { air.get(Air.url(lat, lon))?.let { Air.read(it, date) } }.getOrNull()
}
