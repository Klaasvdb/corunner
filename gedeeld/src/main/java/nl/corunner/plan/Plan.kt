package nl.corunner.plan

import nl.corunner.shared.Phase
import nl.corunner.shared.PhaseType
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

enum class Kind(val label: String, val hard: Boolean = false) {
    EASY("Rustige loop"),
    LONG("Lange duurloop"),
    TEMPO("Tempoloop", true),
    INTERVAL("Intervallen", true),
    RUNWALK("Lopen en wandelen"),
    RACE("Wedstrijd", true),
}

/** Een training uit het schema. Zonder [phases] loop je gewoon [distanceM] op hartslag; met phases volgt het horloge de stukken. */
data class Session(
    val id: String,
    val date: LocalDate,
    val kind: Kind,
    val distanceM: Int,
    val durationSec: Int,
    val phases: List<Phase> = emptyList(),
    val hrLow: Int? = null,
    val hrHigh: Int? = null,
    val paceSec: Int? = null,
    val note: String = "",
    /** Herhalingen bergop, op gevoel in plaats van op tempo. */
    val hills: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("datum", date.toString()).put("soort", kind.name).put("afstand", distanceM).put("duur", durationSec)
        .put("noot", note).put("bergop", hills).put("hrLaag", hrLow ?: JSONObject.NULL).put("hrHoog", hrHigh ?: JSONObject.NULL).put("tempo", paceSec ?: JSONObject.NULL)
        .put("stukken", JSONArray().also { a -> phases.forEach { a.put(JSONObject().put("soort", it.type.name).put("sec", it.durationSec).put("ronde", it.round).put("tempo", it.paceSec ?: JSONObject.NULL)) } })

    companion object {
        fun fromJson(o: JSONObject): Session {
            val a = o.getJSONArray("stukken")
            return Session(
                o.getString("id"), LocalDate.parse(o.getString("datum")), Kind.valueOf(o.getString("soort")), o.getInt("afstand"), o.getInt("duur"),
                List(a.length()) { i -> a.getJSONObject(i).let { Phase(PhaseType.valueOf(it.getString("soort")), it.getInt("sec"), it.getInt("ronde"), it.int("tempo")) } },
                o.int("hrLaag"), o.int("hrHoog"), o.int("tempo"), o.optString("noot"), o.optBoolean("bergop"),
            )
        }
    }
}

private fun JSONObject.int(key: String): Int? = if (isNull(key)) null else getInt(key)

enum class Aim(val label: String) { RACE("Naar een wedstrijd"), BUILD("Conditie opbouwen"), KEEP("Op peil blijven") }

data class Race(val name: String, val date: LocalDate, val distanceM: Int, val targetSec: Int? = null, val climbM: Int? = null) {
    /** Zonder opgave gaan we uit van een vlak parcours. */
    val climbPerKm get() = (climbM ?: 0) * 1000.0 / distanceM
    val course get() = Course.of(climbPerKm)

    /** De afstand die op vlakke grond even zwaar zou zijn. */
    val effortM get() = distanceM + Hills.extraM(distanceM, climbM ?: 0)

    fun toJson(): JSONObject = JSONObject().put("naam", name).put("datum", date.toString()).put("afstand", distanceM).put("doel", targetSec ?: JSONObject.NULL).put("stijgen", climbM ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = Race(o.getString("naam"), LocalDate.parse(o.getString("datum")), o.getInt("afstand"), o.int("doel"), o.int("stijgen"))
    }
}

/** Wat je zelf kiest. [race] is het hoofddoel, [tune] zijn tussenwedstrijden. */
data class Setup(
    val aim: Aim,
    val race: Race? = null,
    val tune: List<Race> = emptyList(),
    val days: Set<DayOfWeek> = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY),
    val longDay: DayOfWeek = DayOfWeek.SUNDAY,
    /** Langste training op een gewone dag, in minuten. */
    val maxMin: Int = 60,
    val maxHr: Int = 190,
    /** Steile klimmen mogen, ook als je wedstrijd weinig hoogtemeters heeft. */
    val steep: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("doel", aim.name).put("wedstrijd", race?.toJson() ?: JSONObject.NULL)
        .put("tussen", JSONArray().also { a -> tune.forEach { a.put(it.toJson()) } }).put("dagen", JSONArray(days.map { it.value }.sorted()))
        .put("lang", longDay.value).put("maxMin", maxMin).put("maxHr", maxHr).put("steil", steep)

    companion object {
        fun fromJson(o: JSONObject): Setup {
            val t = o.getJSONArray("tussen")
            val d = o.getJSONArray("dagen")
            return Setup(
                Aim.valueOf(o.getString("doel")), o.optJSONObject("wedstrijd")?.let(Race::fromJson), List(t.length()) { Race.fromJson(t.getJSONObject(it)) },
                List(d.length()) { DayOfWeek.of(d.getInt(it)) }.toSet(), DayOfWeek.of(o.getInt("lang")), o.getInt("maxMin"), o.getInt("maxHr"), o.optBoolean("steil"),
            )
        }
    }
}

data class Plan(val setup: Setup, val level: Level, val made: LocalDate, val sessions: List<Session>) {
    fun toJson(): JSONObject = JSONObject().put("keuzes", setup.toJson()).put("gemaakt", made.toString())
        .put("niveau", JSONObject().put("week", level.weekKm).put("langste", level.longestKm).put("vdot", level.vdot).put("trainingen", level.runs))
        .put("sessies", JSONArray().also { a -> sessions.forEach { a.put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Plan {
            val n = o.getJSONObject("niveau")
            val s = o.getJSONArray("sessies")
            return Plan(
                Setup.fromJson(o.getJSONObject("keuzes")), Level(n.getDouble("week"), n.getDouble("langste"), n.getDouble("vdot"), n.getInt("trainingen")),
                LocalDate.parse(o.getString("gemaakt")), List(s.length()) { Session.fromJson(s.getJSONObject(it)) },
            )
        }
    }
}

/** Wat het horloge van het schema weet: de trainingen van de komende dagen. */
data class WatchPlan(val maxHr: Int, val sessions: List<Session>) {
    fun write(): String = JSONObject().put("maxHr", maxHr).put("sessies", JSONArray().also { a -> sessions.forEach { a.put(it.toJson()) } }).toString()

    companion object {
        fun read(text: String): WatchPlan = JSONObject(text).let { o ->
            val a = o.getJSONArray("sessies")
            WatchPlan(o.getInt("maxHr"), List(a.length()) { Session.fromJson(a.getJSONObject(it)) })
        }
    }
}
