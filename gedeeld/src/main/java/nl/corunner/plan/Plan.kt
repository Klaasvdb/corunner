package nl.corunner.plan

import nl.corunner.shared.Phase
import nl.corunner.shared.PhaseType
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

enum class Kind(val label: String, val hard: Boolean = false) {
    EASY("Rustige loop"),
    LONG("Lange duurloop"),
    TEMPO("Tempoloop", true),
    INTERVAL("Intervallen", true),
    RUNWALK("Lopen en wandelen"),
    RACE("Wedstrijd", true),
}

/**
 * Een training uit het schema. Zonder [phases] loop je [durationSec] op hartslag en is [distanceM] een schatting, om een lus
 * bij te zoeken; met phases volgt het horloge de stukken. Enkel bij een wedstrijd telt de afstand.
 */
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
    /** Boven deze hartslag zegt het horloge dat je rustiger mag. [hrHigh] is waar je naar mikt. */
    val hrWarn: Int? = null,
) {
    /** Een loop op tijd, zonder stukken. */
    val timed get() = phases.isEmpty() && kind != Kind.RACE

    /** Genoeg gelopen om te tellen; een valse start streept de training niet weg. */
    fun counts(activeMs: Long, distanceM: Double) = if (timed) activeMs >= durationSec * 350L else distanceM >= this.distanceM * 0.35

    val minutes get() = (durationSec / 60.0).roundToInt()

    /** "40 min rustig", "Intervallen" */
    val title get() = if (timed) "$minutes min ${if (kind == Kind.LONG) "lang" else "rustig"}" else kind.label

    /** "± 6 km", "42 min · 6 × 2 min snel" of "10 km" */
    val detail: String
        get() {
            val run = phases.firstOrNull { it.type == PhaseType.RUN }
            val km = if (distanceM % 1000 == 0) "${distanceM / 1000} km" else "${distanceM / 1000},${distanceM % 1000 / 100} km"
            if (run == null) return if (timed) "± $km" else km
            val sec = run.durationSec
            val part = if (sec % 60 == 0) "${sec / 60} min" else if (sec < 60) "$sec s" else "${sec / 60}:${"${sec % 60}".padStart(2, '0')}"
            return "$minutes min · ${phases.count { it.type == PhaseType.RUN }} × $part ${if (hills) "bergop" else if (kind == Kind.RUNWALK) "lopen" else "snel"}"
        }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("datum", date.toString()).put("soort", kind.name).put("afstand", distanceM).put("duur", durationSec)
        .put("noot", note).put("bergop", hills).put("hrLaag", hrLow ?: JSONObject.NULL).put("hrHoog", hrHigh ?: JSONObject.NULL).put("tempo", paceSec ?: JSONObject.NULL).put("hrGrens", hrWarn ?: JSONObject.NULL)
        .put("stukken", JSONArray().also { a -> phases.forEach { a.put(JSONObject().put("soort", it.type.name).put("sec", it.durationSec).put("ronde", it.round).put("tempo", it.paceSec ?: JSONObject.NULL)) } })

    companion object {
        fun fromJson(o: JSONObject): Session {
            val a = o.getJSONArray("stukken")
            return Session(
                o.getString("id"), LocalDate.parse(o.getString("datum")), Kind.valueOf(o.getString("soort")), o.getInt("afstand"), o.getInt("duur"),
                List(a.length()) { i -> a.getJSONObject(i).let { Phase(PhaseType.valueOf(it.getString("soort")), it.getInt("sec"), it.getInt("ronde"), it.int("tempo")) } },
                o.int("hrLaag"), o.int("hrHoog"), o.int("tempo"), o.optString("noot"), o.optBoolean("bergop"), o.int("hrGrens"),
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
        .put("niveau", JSONObject().put("week", level.weekKm).put("langste", level.longestKm).put("vdot", level.vdot).put("trainingen", level.runs).put("langsteSec", level.longestSec))
        .put("versie", 2)
        .put("sessies", JSONArray().also { a -> sessions.forEach { a.put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Plan {
            val n = o.getJSONObject("niveau")
            val s = o.getJSONArray("sessies")
            val setup = Setup.fromJson(o.getJSONObject("keuzes"))
            val level = Level(n.getDouble("week"), n.getDouble("langste"), n.getDouble("vdot"), n.getInt("trainingen"), n.optInt("langsteSec"))
            val sessions = List(s.length()) { Session.fromJson(s.getJSONObject(it)) }
            // Schema's van voor 0.5 stonden in kilometers.
            return Plan(setup, level, LocalDate.parse(o.getString("gemaakt")), if (o.optInt("versie") < 2) sessions.map { Planner(setup, level).onTime(it) } else sessions)
        }
    }
}

/** Wat je horloge tijdens het lopen meldt. Je stelt het in op de gsm. */
data class Alerts(
    val heartRate: Boolean = true,
    val phases: Boolean = true,
    val pace: Boolean = true,
    val turns: Boolean = true,
    val perKm: Boolean = false,
    val voice: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().put("hartslag", heartRate).put("stukken", phases).put("tempo", pace).put("afslagen", turns).put("km", perKm).put("stem", voice)

    companion object {
        fun fromJson(o: JSONObject?): Alerts = Alerts().let { d ->
            if (o == null) d else Alerts(
                o.optBoolean("hartslag", d.heartRate), o.optBoolean("stukken", d.phases), o.optBoolean("tempo", d.pace),
                o.optBoolean("afslagen", d.turns), o.optBoolean("km", d.perKm), o.optBoolean("stem", d.voice),
            )
        }
    }
}

/**
 * Wat het horloge van het schema weet: de trainingen van deze week en de komende dagen, welke je al liep ([done]) en welke lus
 * bij welke training hoort ([loops]).
 */
data class WatchPlan(val maxHr: Int, val sessions: List<Session>, val done: Set<String> = emptySet(), val loops: Map<String, String> = emptyMap(), val alerts: Alerts = Alerts()) {
    fun write(): String = JSONObject().put("maxHr", maxHr).put("sessies", JSONArray().also { a -> sessions.forEach { a.put(it.toJson()) } })
        .put("gelopen", JSONArray(done.sorted())).put("lussen", JSONObject(loops.toSortedMap() as Map<*, *>)).put("meldingen", alerts.toJson()).toString()

    fun on(date: LocalDate) = sessions.firstOrNull { it.date == date }

    /** De eerstvolgende training vanaf [from] die nog moet. */
    fun next(from: LocalDate, ran: Set<String> = done) = sessions.filter { it.date >= from && it.id !in ran }.minByOrNull { it.date }

    fun week(day: LocalDate): List<Session> = day.minusDays(day.dayOfWeek.value - 1L).let { m -> sessions.filter { it.date in m..m.plusDays(6) } }

    companion object {
        fun read(text: String): WatchPlan = JSONObject(text).let { o ->
            val a = o.getJSONArray("sessies")
            val d = o.optJSONArray("gelopen") ?: JSONArray()
            val l = o.optJSONObject("lussen") ?: JSONObject()
            WatchPlan(
                o.getInt("maxHr"), List(a.length()) { Session.fromJson(a.getJSONObject(it)) }, List(d.length()) { d.getString(it) }.toSet(),
                l.keys().asSequence().associateWith { l.getString(it) }, Alerts.fromJson(o.optJSONObject("meldingen")),
            )
        }
    }
}
