package nl.corunner.plan

import nl.corunner.shared.WorkoutSummary
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/** Wat je over je trainingen heen kunt volgen. [up]: is hoger beter, lager (false), of hangt het ervan af (null). */
enum class Trend(val label: String, val unit: String, val up: Boolean?, val about: String) {
    VO2("VO₂max", "ml/kg/min", true, "Hoeveel zuurstof je lichaam aankan, geschat uit je tempo en hartslag. Klopt je maximale hartslag niet, dan klopt het getal niet; de richting wel."),
    BEAT("Meter per hartslag", "m", true, "Hoe ver je komt met een hartslag. Stijgt dit, dan loop je zuiniger of ben je fitter. Heuvels en warmte drukken het."),
    PACE("Tempo", "per km", null, "Je gemiddelde tempo. Een rustige loop hoort trager te zijn, dus trager is hier niet slechter."),
    FLAT("Tempo op vlak", "per km", null, "Je tempo alsof er geen hoogteverschil was, uit de luchtdruksensor en je snelheid. Zo kun je een heuvelachtige loop met een vlakke vergelijken."),
    RECOVERY("Hartslagherstel", "slagen", true, "Hoeveel slagen je hartslag zakt in de minuut nadat je stopt. Een fitter hart zakt sneller. Druk op stop terwijl je nog loopt; wandel je eerst uit, dan is het verschil kleiner."),
    DRIFT("Hartslagdrift", "%", false, "Hoeveel harder je hart in de tweede helft moet werken voor hetzelfde tempo. Onder 5% hield je de loop goed vol. Hitte en te weinig drinken verhogen het."),
    LOAD("Belasting", "punten", null, "Elke minuut telt zo zwaar als haar hartslagzone: een minuut in zone 3 is drie punten. Een lange rustige loop kan dus evenveel wegen als een korte snelle."),
    HEART("Hartslag", "bpm", null, "Je gemiddelde hartslag."),
    CADENCE("Cadans", "stappen/min", null, "Stappen per minuut. Een hogere cadans met kortere passen belast je knieën meestal minder. Wat bij je past, hangt af van je lengte en tempo."),
    STEP("Paslengte", "cm", null, "Hoe ver een stap je brengt. Hangt vooral van je tempo af."),
    BALANCE("Verschil links-rechts", "%", false, "Hoe ongelijk je twee passen in tijd zijn, gemeten aan je pols. Welke kant het is, weet je horloge niet. Let op of het bij jou stijgt; het is geen medische meting."),
    RHYTHM("Schommeling", "%", false, "Hoeveel de tijd tussen je stappen schommelt. Lager is regelmatiger; bij vermoeidheid of op ongelijke grond loopt het op."),
    LANDING("Landing", "g", null, "Hoe hard je landing tot in je pols trilt. Zachter landen, andere schoenen of een zachte ondergrond maken dit lager. Draag je horloge altijd even strak om te vergelijken."),
    ARM("Armzwaai", "graden", null, "Hoe ver je pols heen en weer draait bij elke zwaai, aan de kant waar je je horloge draagt."),
    CONTACT("Grondcontact", "ms", null, "Hoe lang je voet de grond raakt per stap. Sneller lopen maakt dit korter."),
    BOUNCE("Op en neer", "cm", null, "Hoeveel je op en neer beweegt per stap. Minder is meestal zuiniger."),
    ;

    /** Verschillen hieronder zeggen niets, in de eenheid van de meting zelf. */
    val noise get() = when (this) {
        BALANCE -> 1.0
        VO2 -> 1.0
        PACE, FLAT, CONTACT, LOAD -> 5.0
        HEART, CADENCE, STEP, RECOVERY -> 2.0
        DRIFT -> 1.5
        ARM -> 4.0
        RHYTHM -> 0.3
        LANDING -> 0.08
        else -> 0.0
    }

    fun of(w: WorkoutSummary, maxHr: Int): Double? {
        if (w.demo || w.activeMs < MIN_MS || w.distanceM < 1000 || w.activeMs / w.distanceM !in 150.0..900.0) return null
        return when (this) {
            BALANCE -> w.imbalance
            RHYTHM -> w.rhythm
            LANDING -> w.landingG
            ARM -> w.armDeg
            RECOVERY -> w.recovery?.toDouble()
            LOAD -> Effort.load(w)?.toDouble()
            CONTACT -> w.contactMs
            BOUNCE -> w.bounceCm
            // Bij intervallen lopen en wandelen door elkaar; dat gemiddelde zegt niets.
            else -> if (w.intervals) null else when (this) {
                VO2 -> Vo2.of(w, maxHr)
                BEAT -> w.avgHr?.takeIf { it > 0 }?.let { w.distanceM / (it * w.activeMs / 60_000.0) }
                PACE -> w.avgPaceSecPerKm
                FLAT -> Effort.flatPace(w)
                DRIFT -> Effort.drift(w)
                HEART -> w.avgHr?.toDouble()
                CADENCE -> w.cadence?.toDouble()
                else -> w.stepLengthM?.let { it * 100 }
            }
        }
    }

    /** Oudste eerst. */
    fun points(all: List<WorkoutSummary>, maxHr: Int): List<TrendPoint> =
        all.mapNotNull { w -> of(w, maxHr)?.let { TrendPoint(w.startEpochMs, it) } }.sortedBy { it.at }

    private companion object {
        const val MIN_MS = 10 * 60_000L
    }
}

data class TrendPoint(val at: Long, val value: Double)

/** De laatste vier weken naast de vier weken ervoor; null als een van beide te weinig trainingen heeft. */
data class TrendChange(val now: Double, val before: Double) {
    val diff get() = now - before

    /** Kleiner dan dit is toeval; [noise] is hoe juist de meting zelf is. */
    fun steady(noise: Double) = abs(diff) < maxOf(abs(before) * 0.015, noise)

    companion object {
        private const val MIN_RUNS = 2

        fun of(points: List<TrendPoint>, now: Instant): TrendChange? {
            val four = Duration.ofDays(28)
            val recent = points.filter { it.at > (now - four).toEpochMilli() }
            val old = points.filter { it.at <= (now - four).toEpochMilli() && it.at > (now - four - four).toEpochMilli() }
            if (recent.size < MIN_RUNS || old.size < MIN_RUNS) return null
            return TrendChange(recent.map { it.value }.average(), old.map { it.value }.average())
        }
    }
}

/** Schuivend gemiddelde over [n] trainingen, zodat een losse uitschieter de lijn niet bepaalt. */
fun List<TrendPoint>.smooth(n: Int = 5): List<TrendPoint> = mapIndexed { i, p -> TrendPoint(p.at, subList((i - n + 1).coerceAtLeast(0), i + 1).map { it.value }.average()) }

/** VO₂max uit een training: wat dit tempo aan zuurstof kost, gedeeld door hoe hard je hart ervoor werkte. */
object Vo2 {
    fun of(w: WorkoutSummary, maxHr: Int): Double? {
        val min = w.activeMs / 60_000.0
        if (w.intervals || min < 10 || w.distanceM < 1000 || maxHr <= 0) return null
        val part = ((w.avgHr ?: return null) * 100.0 / maxHr - 37) / 64
        if (part !in 0.4..1.05) return null
        return Vdot.cost(w.distanceM / min) / part.coerceAtMost(1.0)
    }
}
