package nl.corunner.gsm

import android.app.Application
import android.content.Context
import app.haaik.core.Bounds
import app.haaik.core.Brand
import app.haaik.core.Route
import app.haaik.core.TilePlan
import app.haaik.data.AreaStore
import app.haaik.data.Elevation
import app.haaik.data.Link
import app.haaik.data.MapStore
import app.haaik.data.RouteStore
import app.haaik.data.attempt
import com.google.android.gms.wearable.Node
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.corunner.plan.ClimbGoal
import nl.corunner.gsm.ui.BaseMap
import nl.corunner.gsm.ui.OfflineMaps
import nl.corunner.link.RunLink
import nl.corunner.link.Updater
import nl.corunner.plan.Coach
import nl.corunner.plan.Routine
import nl.corunner.plan.WatchPlan
import org.maplibre.android.MapLibre
import java.time.LocalDate

/** [easy]: een groene lus mag, eventueel op fietsafstand; anders liever vlak en verhard. */
data class LoopTask(val session: String, val title: String, val km: Float, val easy: Boolean, val goal: ClimbGoal? = null)

class GsmApp : Application() {
    val routes by lazy { RouteStore(this) }
    val trainings by lazy { TrainingStore(this) }
    val plans by lazy { PlanStore(this) }
    val routine by lazy { RoutineStore(this) }
    val maps by lazy { MapStore(this) }
    val areas by lazy { AreaStore(this, maps) }
    val elevation by lazy { Elevation(maps) }
    val sync by lazy { Sync(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val prefs by lazy { getSharedPreferences("kaart", MODE_PRIVATE) }

    /** Gekozen achtergrondkaart, voor alle schermen dezelfde. */
    val base by lazy { MutableStateFlow(BaseMap.entries.firstOrNull { it.name == prefs.getString("kaart", null) } ?: BaseMap.WALK) }

    fun choose(m: BaseMap) {
        base.value = m
        prefs.edit().putString("kaart", m.name).apply()
    }

    /** De training waarvoor je op de kaart een lus zoekt. */
    val loop = MutableStateFlow<LoopTask?>(null)

    /** Bewaart een wijziging aan het schema en houdt horloge en herinneringen gelijk. */
    suspend fun change(edit: (PlanData) -> PlanData) {
        plans.update(edit)
        refresh()
    }

    /** Bewaart een wijziging aan je oefeningen en zet de herinneringen juist. */
    suspend fun changeRoutine(edit: (Routine) -> Routine) {
        routine.update(edit)
        Reminders.schedule(this, plans.load(), routine.load().list.isNotEmpty())
        sync.soon()
    }

    /** Zet de trainingen van deze en volgende week klaar voor het horloge, met je lussen en meldingen. Zonder schema gaat er een lege lijst. */
    suspend fun refresh() {
        val d = plans.load()
        Reminders.schedule(this, d, routine.load().list.isNotEmpty())
        val today = LocalDate.now()
        val coach = d.plan?.let { Coach(it, trainings.load(), d.verdicts, today) }
        val monday = today.minusDays(today.dayOfWeek.value - 1L)
        val near = d.plan?.sessions.orEmpty().filter { it.date in monday..monday.plusDays(13) }
        val ids = near.map { it.id }.toSet()
        val copy = WatchPlan(d.plan?.setup?.maxHr ?: 0, near, coach?.done?.keys.orEmpty().intersect(ids), d.loops.filterKeys { it in ids }.mapValues { it.value.route }, d.alerts)
        attempt { RunLink.sendSchema(this, copy.write()) }
        sync.soon()
    }

    /** Stuurt een route met de kaart eromheen; ze blijft klaarstaan tot het horloge in de buurt is. */
    suspend fun toWatch(route: Route): Boolean = attempt {
        val tiles = TilePlan.corridor(route.line, 500.0)
        // Zonder internet gaat mee wat er al is; de lus zelf werkt ook zonder kaart.
        attempt { maps.download(tiles) { _, _ -> } }
        Link.sendRoute(this, route, maps.pack(tiles))
    }.isSuccess

    /** Waar een training begint: de gekozen lus, anders je eerste vertrekpunt. */
    suspend fun placeFor(session: String): Pair<Double, Double>? {
        val line = plans.load().loops[session]?.let { routes.get(it.route) }?.line
        if (line != null && line.size > 0) return line.lat[0] to line.lon[0]
        return plans.starts.value.firstOrNull()?.let { it.lat to it.lon }
    }

    /** Korte melding onderaan het scherm. */
    val notice = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        Brand.name = "Corunner"
        Brand.userAgent = "Corunner/${BuildConfig.VERSION_NAME} (running app)"
        Updater.part = "gsm"
        MapLibre.getInstance(this)
        scope.launch { attempt { refresh() } }
    }

    suspend fun findWatch(): Node? = attempt { RunLink.watch(this) }.getOrNull()

    /** Vraagt aan elk verbonden horloge wat hier nog ontbreekt; zonder Corunner erop gebeurt er niets. */
    suspend fun askTrainings(): Boolean {
        val known = trainings.known()
        val near = findWatch()?.let(::listOf) ?: attempt { Link.connected(this) }.getOrNull().orEmpty()
        return near.count { n -> attempt { RunLink.ask(this, n, known) }.isSuccess } > 0
    }

    /** Zorgt dat de kaart rond de route ook zonder bereik werkt. Kleine gebieden, dus binnen wat OpenFreeMap toelaat. */
    fun saveMap(route: Route) {
        val b = route.line.bounds
        scope.launch { attempt { maps.heights(Bounds(b.south - 0.01, b.west - 0.015, b.north + 0.01, b.east + 0.015), true) } }
        if (route.lengthM <= 60_000) OfflineMaps.save(this, route.id, b)
    }
}

val Context.phone get() = applicationContext as GsmApp
