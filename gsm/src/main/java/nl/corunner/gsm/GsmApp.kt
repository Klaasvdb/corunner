package nl.corunner.gsm

import android.app.Application
import android.content.Context
import app.haaik.core.Bounds
import app.haaik.core.Brand
import app.haaik.core.Route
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
import nl.corunner.gsm.ui.BaseMap
import nl.corunner.gsm.ui.OfflineMaps
import nl.corunner.link.RunLink
import org.maplibre.android.MapLibre

class GsmApp : Application() {
    val routes by lazy { RouteStore(this) }
    val trainings by lazy { TrainingStore(this) }
    val maps by lazy { MapStore(this) }
    val areas by lazy { AreaStore(this, maps) }
    val elevation by lazy { Elevation(maps) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val prefs by lazy { getSharedPreferences("kaart", MODE_PRIVATE) }

    /** Gekozen achtergrondkaart, voor alle schermen dezelfde. */
    val base by lazy { MutableStateFlow(BaseMap.entries.firstOrNull { it.name == prefs.getString("kaart", null) } ?: BaseMap.WALK) }

    fun choose(m: BaseMap) {
        base.value = m
        prefs.edit().putString("kaart", m.name).apply()
    }

    /** Korte melding onderaan het scherm. */
    val notice = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        Brand.name = "Corunner"
        Brand.userAgent = "Corunner/${BuildConfig.VERSION_NAME} (running app)"
        MapLibre.getInstance(this)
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
