package nl.corunner.gsm.ui

import androidx.compose.foundation.layout.PaddingValues
import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.util.LruCache
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.haaik.core.Bounds
import app.haaik.core.Relief
import app.haaik.core.Slope
import app.haaik.core.Fmt
import app.haaik.core.Geo
import app.haaik.core.Highlight
import app.haaik.core.PathGraph
import app.haaik.core.Route
import app.haaik.core.ScenicRoute
import app.haaik.core.Taste
import app.haaik.data.Net
import app.haaik.data.RouteStore
import app.haaik.data.attempt
import kotlinx.coroutines.flow.filterNotNull
import nl.corunner.plan.ClimbGoal
import nl.corunner.gsm.LoopChoice
import nl.corunner.gsm.LoopTask
import nl.corunner.gsm.StartPoint
import nl.corunner.gsm.phone
import nl.corunner.plan.Familiar
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import nl.corunner.plan.Traffic

private typealias Spot = Pair<Double, Double>

/** Waar je lus begint. */
enum class From(val label: String) { HOME("Van thuis"), BIKE("Eerst fietsen"), ELSEWHERE("Andere plek") }

private const val SHORTEST = 2f
private const val LONGEST = 32f

/** "5" of "5,5" */
private fun half(km: Float) = if (km % 1f == 0f) "${km.toInt()}" else "%.1f".format(java.util.Locale.ROOT, km).replace('.', ',')

private const val HOME_NAME = "Thuis"

class DiscoverModel(app: Application) : AndroidViewModel(app) {
    private val phone = app.phone
    private val prefs = app.getSharedPreferences("ontdek", Context.MODE_PRIVATE)
    val eye = MapEye(prefs.getFloat("lat", 50.88f).toDouble(), prefs.getFloat("lon", 4.70f).toDouble(), prefs.getFloat("zoom", 14f).toDouble())

    var draw by mutableStateOf(false)
        private set
    var pins by mutableStateOf<List<Spot>>(emptyList())
        private set
    var me by mutableStateOf<Spot?>(null)
    var km by mutableFloatStateOf(prefs.getFloat("km", 5f))
    private var saved by mutableStateOf(
        Taste(prefs.getBoolean("bos", true), prefs.getBoolean("onverhard", true), prefs.getBoolean("water", false), prefs.getBoolean("highlights", true), run = true, paved = prefs.getBoolean("verhard", false)),
    )
    var taste: Taste
        get() = saved
        set(t) {
            saved = t
            // Wat je voor een training uit het schema aanpast, is geen nieuwe gewoonte.
            if (task == null) prefs.edit { putBoolean("bos", t.forest).putBoolean("onverhard", t.unpaved).putBoolean("water", t.water).putBoolean("highlights", t.highlights).putBoolean("verhard", t.paved) }
        }
    var busy by mutableStateOf<String?>(null)
        private set
    var part by mutableFloatStateOf(-1f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var found by mutableStateOf<List<ScenicRoute>>(emptyList())
        private set
    var chosen by mutableIntStateOf(0)
    var places by mutableStateOf<List<Highlight>>(emptyList())
        private set
    var place by mutableStateOf<Highlight?>(null)
    private var job: Job? = null

    /** De training uit het schema waarvoor je zoekt. */
    var task by mutableStateOf<LoopTask?>(null)
        private set

    /** Steile klimmen toch toelaten, enkel voor deze zoektocht. */
    var steep by mutableStateOf(false)
    private val goal get() = task?.goal?.let { if (steep && it.avoidSteep) it.copy(high = 99.0, avoidSteep = false) else it }

    /** Een eerlijke kanttekening bij wat er gevonden is. */
    var remark by mutableStateOf<String?>(null)
        private set

    /** Een duidelijk mooiere lus op fietsafstand, als vraag. */
    var ride by mutableStateOf<Ride?>(null)
        private set
    var riding by mutableStateOf(false)
        private set
    private var rides by mutableStateOf(emptyMap<ScenicRoute, Int>())
    private var bikeJob: Job? = null

    /** Je vertrekpunt met de naam Thuis; null zolang je dat niet aanduidde. */
    var home by mutableStateOf<Spot?>(null)
        private set
    var from by mutableStateOf(From.entries.firstOrNull { it.name == prefs.getString("vertrek", null) } ?: From.ELSEWHERE)
        private set
    /** Hoe ver je hoogstens fietst als je daarvoor kiest. */
    var bikeKm by mutableFloatStateOf(prefs.getFloat("fietsKm", 4f))

    /** Thuis moet nog aangeduid worden voor je verder kan. */
    val homeless get() = from != From.ELSEWHERE && home == null

    init {
        viewModelScope.launch {
            phone.plans.load()
            phone.plans.starts.collect { all ->
                home = all.firstOrNull { it.name.equals(HOME_NAME, true) }?.let { it.lat to it.lon }
                begin()
            }
        }
    }

    /** Wie van thuis vertrekt, hoeft dat punt niet telkens zelf te zetten. */
    private fun begin() {
        if (from == From.HOME && pins.isEmpty()) home?.let { pins = listOf(it) }
    }

    fun leave(f: From) {
        from = f
        prefs.edit { putString("vertrek", f.name) }
        clear()
        if (f != From.ELSEWHERE) home?.let { eye.go(it.first, it.second, if (f == From.HOME) 13.5 else 12.5) }
    }

    fun homeAt(at: Spot) {
        viewModelScope.launch { phone.plans.saveStarts(phone.plans.starts.value.filterNot { it.name.equals(HOME_NAME, true) } + StartPoint(HOME_NAME, at.first, at.second)) }
    }

    private fun rideTo(at: Spot) = home?.let { Geo.distance(it.first, it.second, at.first, at.second) * BIKE_DETOUR } ?: 0.0

    private var usual: Taste? = null

    fun take(t: LoopTask) {
        mode(false)
        task = t
        km = t.km
        steep = false
        if (usual == null) usual = taste
        // Voor snelle trainingen: harde ondergrond en geen omwegen langs bezienswaardigheden. Je eigen voorkeur blijft bewaard.
        saved = if (t.easy) usual!! else Taste(forest = false, unpaved = false, water = false, highlights = false, run = true, paved = true)
    }

    fun drop() {
        task = null
        usual?.let { saved = it }
        usual = null
        clear()
    }

    fun start(p: StartPoint) {
        tap(p.lat to p.lon)
        eye.go(p.lat, p.lon, 13.5)
    }

    /** Er kwam een punt bij terwijl er gerekend werd. */
    private var again = false

    fun remember() = prefs.edit { putFloat("lat", eye.lat.toFloat()).putFloat("lon", eye.lon.toFloat()).putFloat("zoom", eye.zoom.toFloat()).putFloat("km", km).putFloat("fietsKm", bikeKm) }

    fun mode(drawing: Boolean) {
        clear()
        draw = drawing
    }

    fun clear() {
        job?.cancel()
        job = null
        pins = emptyList()
        found = emptyList()
        remark = null
        error = null
        busy = null
        bikeJob?.cancel()
        ride = null
        riding = false
        rides = emptyMap()
        begin()
    }

    fun tap(spot: Spot) {
        place = null
        if (homeless) return homeAt(spot)
        // Bij het tekenen mag je doortikken terwijl er nog gerekend wordt.
        if (busy != null && !draw) return
        error = null
        if (!draw) {
            // Wie zelf een andere plek aantikt, vertrekt niet meer van thuis.
            if (from == From.HOME && spot != home) from = From.ELSEWHERE
            pins = listOf(spot)
            found = emptyList()
            bikeJob?.cancel()
            ride = null
            riding = false
        } else {
            pins = pins + spot
            if (busy == null) redraw()
        }
    }

    /** Dezelfde lus, andersom. */
    fun flip() {
        val old = found.getOrNull(chosen) ?: return
        val new = old.with(old.route.reversed())
        rides[old]?.let { rides = rides + (new to it) }
        found = found.mapIndexed { i, r -> if (i == chosen) new else r }
    }

    fun undo() {
        pins = pins.dropLast(1)
        found = emptyList()
        begin()
        if (pins.size > 1) redraw()
    }

    /** Tekent terug naar het eerste punt. */
    fun close() {
        pins = pins + pins.first()
        redraw()
    }

    private fun redraw() {
        if (pins.size < 2) return
        val (lat, lon) = pins.first()
        val reach = pins.maxOf { app.haaik.core.Geo.distance(lat, lon, it.first, it.second) }
        if (reach > 8000) {
            error = "Dat punt ligt te ver; blijf binnen 8 km van het begin"
            pins = pins.dropLast(1)
            return
        }
        work("Weg zoeken…") {
            val area = phone.areas.load(lat, lon, maxOf(4000.0, reach * 1.25)) { busy = it }
            places = area.highlights
            val now = pins
            val r = withContext(Dispatchers.Default) { area.graph.along(now, taste, area.highlights) }
            if (r == null) {
                error = "Geen pad gevonden naar dat punt"
                pins = now.dropLast(1)
            } else {
                if (pins != now) again = true
                show(listOf(r.with(Route("concept", if (r.route.isLoop) r.route.name else "Eigen route", r.route.line, r.route.waypoints))), fit = false)
            }
        }
    }

    /** Lussen op fietsafstand van thuis: een per mooie vertrekplek. */
    private fun searchByBike() {
        val (lat, lon) = home ?: return
        found = emptyList()
        rides = emptyMap()
        remark = null
        remember()
        work("Zoeken…") {
            val target = km * 1000.0
            val reach = bikeKm * 1000.0 / BIKE_DETOUR
            val area = phone.areas.load(lat, lon, minOf(reach + target * 0.25, 8000.0)) { busy = it }
            places = area.highlights
            val goal = goal
            val relief = relief(area.bounds, goal)
            busy = "Mooiste lussen uitzoeken…"
            val known = familiar()
            val all = withContext(Dispatchers.Default) {
                val spots = area.graph.startSpots(lat, lon, reach * 0.35, reach, 4)
                spots.flatMapIndexed { n, (la, lo) ->
                    part = n.toFloat() / spots.size
                    area.graph.loops(la, lo, target, taste, area.highlights, 3, { !isActive }, relief).sortedByDescending { worth(it, known, target) }.take(if (goal == null) 1 else 2)
                }.sortedByDescending { worth(it, known, target) }
            }
            val out = if (goal == null) all.take(3) else fitting(all, goal) { worth(it, known, target) }
            if (out.isEmpty()) error = "Geen goede lus van ${half(km)} km gevonden op fietsafstand. Fiets wat verder of kies een andere afstand." else {
                show(out, fit = true)
                if (goal != null) remark = remark(goal)
            }
        }
    }

    fun search() {
        if (homeless) return
        if (from == From.BIKE && pins.isEmpty()) return searchByBike()
        val (lat, lon) = pins.firstOrNull() ?: return
        found = emptyList()
        bikeJob?.cancel()
        ride = null
        remark = null
        remember()
        work("Zoeken…") {
            val target = km * 1000.0
            val area = phone.areas.load(lat, lon, PathGraph.radiusFor(target)) { busy = it }
            places = area.highlights
            val goal = goal
            val relief = relief(area.bounds, goal)
            busy = "Mooiste lussen uitzoeken…"
            val known = familiar()
            val all = withContext(Dispatchers.Default) {
                area.graph.loops(lat, lon, target, taste, area.highlights, if (goal == null) 6 else 10, { !isActive }, relief) { i, n -> part = i.toFloat() / n }.sortedByDescending { worth(it, known, target) }
            }
            val out = if (goal == null) all.take(3) else fitting(all, goal) { worth(it, known, target) }
            if (out.isEmpty()) error = "Geen goede lus van ${half(km)} km gevonden vanaf hier. Kies een andere afstand of een plek dichter bij paden." else {
                show(out, fit = true)
                if (goal != null) remark = remark(goal)
                if (task?.easy == true && from != From.BIKE) lookFurther(lat, lon, target, out.maxOf { green(it) }, goal)
            }
        }
    }

    private suspend fun familiar(): Familiar {
        val since = System.currentTimeMillis() - 60L * 86_400_000
        return phone.trainings.load().filter { it.startEpochMs > since }.map { it.route }.let { r -> withContext(Dispatchers.Default) { Familiar(r) } }
    }

    /** Liever een lus die je de laatste twee maanden niet liep, en binnen een kwart kilometer van de gevraagde afstand. */
    private fun worth(r: ScenicRoute, known: Familiar, target: Double): Double {
        val l = r.route.line
        return r.score - 0.5 * known.share((0 until l.size).map { doubleArrayOf(l.lat[it], l.lon[it]) }) - 6 * ((kotlin.math.abs(r.route.lengthM - target) - 250) / target).coerceAtLeast(0.0)
    }

    private suspend fun relief(b: Bounds, goal: ClimbGoal?, quiet: Boolean = false): Relief? {
        val want = when {
            goal == null -> return null
            goal.high <= 5 -> Slope.FLAT
            goal.avoidSteep -> Slope.GENTLE
            goal.low > 0 -> Slope.HILLY
            else -> return null
        }
        if (!quiet) busy = "Hoogte ophalen…"
        return attempt { phone.maps.heights(b, true)?.let { g -> withContext(Dispatchers.Default) { Relief(g.smooth(1), want) } } }.getOrNull()
    }

    /** De drie lussen die het best bij de gewenste hoogtemeters passen. Een steile klim vermijden gaat voor op al de rest. */
    private suspend fun fitting(all: List<ScenicRoute>, goal: ClimbGoal, quiet: Boolean = false, worth: (ScenicRoute) -> Double): List<ScenicRoute> {
        if (!quiet) {
            busy = "Hoogtemeters vergelijken…"
            part = -1f
        }
        val known = all.map { r ->
            val full = r.with(phone.elevation.fill(r.route))
            // Andersom kan dezelfde helling een zachte klim en een steile afdaling zijn.
            val back = full.with(full.route.reversed())
            if (goal.avoidSteep && back.route.line.steepM() < full.route.line.steepM()) back else full
        }
        val calm = known.filter { goal.avoidSteep && it.route.line.hasElevation && it.route.line.steepM() == 0.0 }
        return calm.ifEmpty { known }.sortedByDescending { r ->
            val up = perKm(r)
            worth(r) - (maxOf(up - goal.high, goal.low - up, 0.0) / 10) - if (goal.avoidSteep) 10 * r.route.line.steepM() / r.route.lengthM else 0.0
        }.take(3)
    }

    private fun perKm(r: ScenicRoute) = r.route.line.climb().first * 1000 / r.route.lengthM

    private fun remark(goal: ClimbGoal): String? = when {
        found.any { !it.route.line.hasElevation } -> "De hoogte is nu niet bekend. Kijk zelf even naar steile klimmen."
        goal.avoidSteep && found.all { it.route.line.steepM() > 0 } -> "Zonder steile klim vond ik hier niets. Dit zijn de zachtste lussen."
        goal.low > 0 && found.all { perKm(it) < goal.low } -> "Meer klimmen vond ik hier niet. Voor deze training zoek je minstens ${goal.low.roundToInt()} m stijgen per km."
        else -> null
    }

    private fun green(r: ScenicRoute) = r.mix.forest + 0.7 * r.mix.unpaved + 0.4 * r.mix.nature + 0.4 * r.mix.water - r.mix.noise

    /** Zoekt op de achtergrond of er op fietsafstand iets duidelijk mooiers is. Mislukt dat, dan merk je er niets van. */
    private fun lookFurther(lat: Double, lon: Double, target: Double, here: Double, goal: ClimbGoal?) {
        bikeJob = viewModelScope.launch {
            val reach = phone.plans.load().bikeKm * 1000.0
            if (reach <= 0 || here > ENOUGH) return@launch
            riding = true
            val best = attempt {
                val area = phone.areas.load(lat, lon, minOf(reach + target * 0.25, 8000.0)) { }
                val known = familiar()
                val relief = relief(area.bounds, goal, quiet = true)
                withContext(Dispatchers.Default) {
                    area.graph.startSpots(lat, lon, maxOf(1200.0, target * 0.15), reach).mapNotNull { (la, lo) ->
                        area.graph.loops(la, lo, target, taste, area.highlights, 2, { !isActive }, relief).maxByOrNull { worth(it, known, target) }?.let { Ride(it, Geo.distance(lat, lon, la, lo) * BIKE_DETOUR) }
                    }.maxByOrNull { green(it.loop) }
                }
            }.getOrNull()
            riding = false
            if (best != null && green(best.loop) > here + CLEARLY) {
                val loop = if (goal == null) best.loop.with(phone.elevation.fill(best.loop.route)) else fitting(listOf(best.loop), goal, quiet = true) { 0.0 }.first()
                // Fietsen naar een lus met een klim die je net wil vermijden, heeft geen zin.
                if (goal?.avoidSteep != true || loop.route.line.steepM() == 0.0) ride = best.copy(loop = loop)
            }
        }
    }

    fun answer(yes: Boolean) {
        val r = ride
        ride = null
        if (!yes || r == null) return
        found = listOf(r.loop) + found.take(2)
        rides = mapOf(r.loop to r.bikeM.roundToInt())
        chosen = 0
        r.loop.route.line.let { pins = listOf(it.lat[0] to it.lon[0]) }
        eye.fit(r.loop.route.line)
    }

    /** Hoe ver je naar de gekozen lus fietst; 0 als ze bij je vertrekpunt begint. */
    val bikeM get() = found.getOrNull(chosen)?.let { c -> rides[c] ?: if (from == From.BIKE) c.route.line.let { rideTo(it.lat[0] to it.lon[0]).roundToInt() } else 0 } ?: 0

    fun highlightsHere() = work("Plekken zoeken…") {
        val area = phone.areas.load(eye.lat, eye.lon, 4000.0) { busy = it }
        places = area.highlights
        if (places.isEmpty()) error = "Geen bijzondere plekken gevonden in deze buurt"
    }

    private suspend fun show(routes: List<ScenicRoute>, fit: Boolean) {
        busy = "Hoogte ophalen…"
        part = -1f
        found = withContext(Dispatchers.IO) { routes.map { r -> async { r.with(phone.elevation.fill(r.route)) } }.awaitAll() }
        chosen = 0
        if (fit) eye.fit(found[0].route.line)
    }

    private fun work(text: String, block: suspend () -> Unit) {
        job?.cancel()
        error = null
        busy = text
        part = -1f
        job = viewModelScope.launch {
            val r = attempt { block() }
            r.exceptionOrNull()?.let { error = explain(it) }
            busy = null
            part = -1f
            if (again) {
                again = false
                redraw()
            }
        }
    }

    private fun explain(e: Throwable) = when {
        !Net.online(phone) -> "Geen internet. Een gebied dat je eerder bekeek, werkt ook zonder."
        e is IOException -> "De gratis kaartdienst is druk of onbereikbaar. Probeer het over een minuutje opnieuw."
        else -> "Er ging iets mis: ${e.message}"
    }

    fun stop() {
        job?.cancel()
        busy = null
    }

    /** Bewaart de gekozen route onder een eigen id. */
    suspend fun keep(): Route? {
        val r = found.getOrNull(chosen)?.route ?: return null
        val saved = Route(RouteStore.newId(), "${r.name} · ${Fmt.dist(r.lengthM)}", r.line, r.waypoints)
        val bike = bikeM
        phone.routes.save(saved)
        phone.saveMap(saved)
        task?.let { t ->
            phone.change { it.copy(loops = it.loops + (t.session to LoopChoice(saved.id, bike))) }
            phone.scope.launch { phone.notice.value = if (phone.toWatch(saved)) "Lus onderweg naar je horloge" else "Je lus is bewaard, maar kon nog niet naar je horloge" }
        }
        return saved
    }
}

data class Ride(val loop: ScenicRoute, val bikeM: Double)

private const val BIKE_DETOUR = 1.3
private const val CLEARLY = 0.35
private const val ENOUGH = 1.4

/** De kaart loopt door achter de statusbalk en blijft licht, ook in het donkere thema; enkel op de luchtfoto lezen witte pictogrammen beter. */
@Composable
fun LightBars() {
    val base by LocalContext.current.phone.base.collectAsState()
    val dark = isSystemInDarkTheme()
    val window = LocalActivity.current?.window
    DisposableEffect(window, base, dark) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        bars?.isAppearanceLightStatusBars = base != BaseMap.PHOTO
        onDispose { bars?.isAppearanceLightStatusBars = !dark }
    }
}

@Composable
fun DiscoverScreen(openRoute: (String) -> Unit, openSession: (String) -> Unit, model: DiscoverModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    var panel by remember { mutableIntStateOf(0) }
    // Bij het tekenen blijft het paneel klein, zodat je de kaart ziet.
    var details by remember { mutableStateOf(false) }
    val trails = remember(model.found, model.chosen) {
        model.found.mapIndexed { i, r -> Trail(r.route.line, i == model.chosen) }.sortedBy { it.strong }
    }
    suspend fun locate() {
        val l = currentLocation(context)
        if (l == null) context.phone.notice.value = "Je plaats is niet gevonden; staat locatie aan?"
        else {
            model.me = l.latitude to l.longitude
            // Wie al dichterbij keek, blijft zo dicht.
            model.eye.go(l.latitude, l.longitude, maxOf(model.eye.zoom, 14.0))
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) scope.launch { locate() } }

    val base by context.phone.base.collectAsState()
    LightBars()
    LaunchedEffect(Unit) {
        context.phone.loop.filterNotNull().collect {
            context.phone.loop.value = null
            model.take(it)
        }
    }

    Box(Modifier.fillMaxSize()) {
        MapBox(
            model.eye, Modifier.fillMaxSize(), trails, model.places, model.pins, model.me, bottomDp = panel, underStatusBar = true,
            // Wie tekent wil een punt zetten, ook boven op een plek.
            onPlace = { if (model.draw) model.tap(it.lat to it.lon) else model.place = it }, onTap = { la, lo -> model.tap(la to lo) },
        )
        Column(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).padding(top = 44.dp), Arrangement.spacedBy(4.dp)) {
            SmallFloatingActionButton(onClick = LocalSettings.current) { Glyph(nl.corunner.gsm.R.drawable.ic_settings, "Instellingen") }
            SmallFloatingActionButton(onClick = {
                val ok = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (ok.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) scope.launch { locate() } else ask.launch(ok.toTypedArray())
            }) { Glyph(nl.corunner.gsm.R.drawable.ic_locate, "Naar mijn plaats") }
            Box {
                var open by remember { mutableStateOf(false) }
                SmallFloatingActionButton(onClick = { open = true }) { Glyph(nl.corunner.gsm.R.drawable.ic_layers, "Kies de kaart") }
                DropdownMenu(open, { open = false }) {
                    BaseMap.entries.forEach { m ->
                        DropdownMenuItem({
                            Column {
                                Text(m.label, fontWeight = if (m == base) FontWeight.Bold else null)
                                Text(m.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }, {
                            context.phone.choose(m)
                            open = false
                        }, trailingIcon = { if (m == base) Glyph(nl.corunner.gsm.R.drawable.ic_check, "Gekozen") })
                    }
                }
            }
            SmallFloatingActionButton(onClick = { model.highlightsHere() }) { Glyph(nl.corunner.gsm.R.drawable.ic_star, "Toon highlights op deze plek van de kaart") }
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { panel = (it.height / density).toInt() },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), tonalElevation = 2.dp, shadowElevation = 8.dp,
        ) {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)) {
                val place = model.place
                when {
                    model.busy != null && !(model.draw && model.pins.size > 1 && model.found.isNotEmpty()) -> Working(model)
                    place != null -> PlaceCard(place, onClose = { model.place = null }, onStart = {
                        if (model.draw) model.tap(place.lat to place.lon) else {
                            model.clear()
                            model.tap(place.lat to place.lon)
                        }
                    }, draw = model.draw)
                    else -> {
                        if (model.found.isEmpty() || model.draw) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(!model.draw, { model.mode(false) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Mooie lus") }
                            SegmentedButton(model.draw, { model.mode(true) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Zelf tekenen") }
                        }
                        model.error?.let { Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error) }
                        val more = !model.draw || details
                        if (model.found.isNotEmpty()) Results(model, more, { details = !details }) {
                            scope.launch {
                                val t = model.task
                                model.keep()?.let { r ->
                                    if (t != null) {
                                        model.drop()
                                        openSession(t.session)
                                    } else openRoute(r.id)
                                }
                            }
                        } else if (model.draw) DrawPanel(model) else LoopPanel(model)
                        if (model.found.isEmpty()) Soft("Zwart: veldweg, streepjes: pad, bruin: hoogtelijn. Rood: verboden of privé.", Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { model.remember() } }
}

@Composable
private fun Working(model: DiscoverModel) = Column {
    Text(model.busy.orEmpty(), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(12.dp))
    if (model.part >= 0) LinearProgressIndicator({ model.part }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Soft("Een nieuw gebied duurt even; daarna blijft het bewaard.", Modifier.weight(1f))
        TextButton({ model.stop() }) { Text("Stop") }
    }
}

/** Vertrek je thuis, fiets je eerst een stukje, of begin je ergens anders? */
@Composable
private fun FromChoice(model: DiscoverModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        From.entries.forEach { f -> FilterChip(model.from == f, { model.leave(f) }, { Text(f.label) }) }
    }
    if (model.homeless) {
        Text("Waar is thuis?", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Soft("Tik het aan op de kaart. Het blijft op je telefoon.", Modifier.weight(1f))
            TextButton({
                scope.launch { currentLocation(context)?.let { model.homeAt(it.latitude to it.longitude) } ?: run { context.phone.notice.value = "Je plaats is niet gevonden; tik thuis aan op de kaart" } }
            }) { Text("Ik ben thuis") }
        }
    }
}

@Composable
private fun LoopPanel(model: DiscoverModel) = Column {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val starts by context.phone.plans.starts.collectAsState()
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { context.phone.plans.load() }
    model.task?.let {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Voor ${it.title}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            TextButton({ model.drop() }) { Text("Los zoeken") }
        }
    }
    FromChoice(model)
    if (model.homeless) return@Column
    val bike = model.from == From.BIKE
    if (model.from == From.ELSEWHERE && starts.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        starts.forEach { p -> FilterChip(model.pins.firstOrNull() == p.lat to p.lon, { model.start(p) }, { Text(p.name) }) }
    }
    Text(if (model.pins.isEmpty() && !bike) "Tik op de kaart waar je wil vertrekken" else "Lus van ${half(model.km)} km", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    if (model.pins.isEmpty() && !bike) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Soft("Of begin in het midden van de kaart.", Modifier.weight(1f))
        TextButton({ model.tap(model.eye.lat to model.eye.lon) }) { Text("Midden") }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Een halve kilometer is te klein om vlot te slepen.
            FilledTonalIconButton({ model.km = (model.km - 0.5f).coerceAtLeast(SHORTEST) }, enabled = model.km > SHORTEST) { Text("−", Modifier.semantics { contentDescription = "Halve kilometer korter" }, style = MaterialTheme.typography.titleLarge) }
            Slider(model.km, { model.km = (it * 2).roundToInt() / 2f }, Modifier.weight(1f), valueRange = SHORTEST..LONGEST)
            FilledTonalIconButton({ model.km = (model.km + 0.5f).coerceAtMost(LONGEST) }, enabled = model.km < LONGEST) { Text("+", Modifier.semantics { contentDescription = "Halve kilometer langer" }, style = MaterialTheme.typography.titleLarge) }
        }
        if (bike) {
            if (model.pins.isEmpty()) {
                Text("Hoogstens ${model.bikeKm.roundToInt()} km fietsen", style = MaterialTheme.typography.bodyLarge)
                Slider(model.bikeKm, { model.bikeKm = it.roundToInt().toFloat() }, valueRange = 2f..8f, steps = 5)
                Soft("Corunner zoekt zelf een mooie plek, of tik er een aan op de kaart.", Modifier.padding(bottom = 4.dp))
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Soft("Vanaf de plek die je aantikte.", Modifier.weight(1f))
                TextButton({ model.clear() }) { Text("Laat Corunner kiezen") }
            }
        }
        TasteChips(model)
        GlowButton(if (model.task?.goal?.let { it.high <= 5 } == true) "Zoek vlakke lussen" else if (model.task?.goal?.let { it.low > 0 } == true) "Zoek lussen met klimwerk" else "Zoek mooie routes", Modifier.padding(top = 8.dp)) { model.search() }
        if (model.pins.isNotEmpty() && starts.none { it.lat to it.lon == model.pins.first() }) TextButton({ naming = true }) { Text("Bewaar als vertrekpunt") }
    }
    if (naming) {
        var text by remember { mutableStateOf(if (model.home == null) HOME_NAME else "") }
        AlertDialog({ naming = false }, {
            TextButton({
                val at = model.pins.firstOrNull()
                val name = text.trim().take(20)
                if (at != null && name.isNotEmpty()) scope.launch { context.phone.plans.saveStarts(starts.filter { it.name != name } + StartPoint(name, at.first, at.second)) }
                naming = false
            }) { Text("Bewaar") }
        }, title = { Text("Naam van het vertrekpunt") }, text = { OutlinedTextField(text, { text = it }, singleLine = true) })
    }
}

@Composable
private fun TasteChips(model: DiscoverModel) = Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
    val t = model.taste
    FilterChip(t.forest, { model.taste = t.copy(forest = !t.forest) }, { Text("Bos") })
    if (model.task?.goal?.avoidSteep == true) FilterChip(model.steep, { model.steep = !model.steep }, { Text("Steile klimmen mag") })
    // Een van beide, of geen: dan maakt de ondergrond niet uit.
    FilterChip(t.unpaved && !t.paved, { model.taste = if (t.unpaved && !t.paved) t.copy(unpaved = false) else t.copy(unpaved = true, paved = false) }, { Text("Onverhard") })
    FilterChip(t.paved, { model.taste = t.copy(paved = !t.paved, unpaved = false) }, { Text("Verhard") })
    FilterChip(t.water, { model.taste = t.copy(water = !t.water) }, { Text("Water") })
    FilterChip(t.highlights, { model.taste = t.copy(highlights = !t.highlights) }, { Text("Highlights") })
}

@Composable
private fun DrawPanel(model: DiscoverModel) = Column {
    FromChoice(model)
    if (model.homeless) return@Column
    Text(if (model.pins.isEmpty()) if (model.from == From.BIKE) "Tik aan waar je na het fietsen begint" else "Tik je vertrekpunt aan" else "Tik het volgende punt aan", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Soft(if (model.from == From.HOME) "Je begint thuis. Corunner verbindt de punten langs de paden." else "Corunner verbindt de punten langs de paden waarop je tikt.", Modifier.padding(vertical = 4.dp))
    TasteChips(model)
    if (model.pins.size > if (model.from == From.HOME) 1 else 0) TextButton({ model.undo() }) { Text("Punt weg") }
}

@Composable
private fun Results(model: DiscoverModel, more: Boolean, toggle: () -> Unit, keep: () -> Unit) = Column {
    val r = model.found.getOrNull(model.chosen) ?: return@Column
    model.ride?.let { ride ->
        val open = Fmt.dist(ride.bikeM)
        Card(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("Eerst een stukje fietsen?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Op ongeveer $open fietsen (${Fmt.hours((ride.bikeM / 15_000 * 3_600_000).toLong())}) ligt een mooiere lus van ${Fmt.dist(ride.loop.route.lengthM)}: ${(ride.loop.mix.forest * 100).roundToInt()}% bos en ${(ride.loop.mix.unpaved * 100).roundToInt()}% onverhard.")
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Button({ model.answer(true) }) { Text("Bekijk") }
                    TextButton({ model.answer(false) }) { Text("Nee, hier vertrekken") }
                }
            }
        }
    }
    if (model.riding) Soft("Kijken of er op fietsafstand iets mooiers is…", Modifier.padding(bottom = 6.dp))
    if (model.found.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        model.found.forEachIndexed { i, s ->
            FilterChip(i == model.chosen, {
                model.chosen = i
                model.eye.fit(s.route.line)
            }, { Text("${i + 1} · ${Fmt.dist(s.route.lengthM)}") })
        }
    }
    if (model.draw) Soft(if (model.busy != null) "Even rekenen…" else "Tik het volgende punt aan. De kaart blijft staan.", Modifier.padding(top = 8.dp))
    else Text(r.route.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 4.dp))
    val climb = r.route.line.climb().first
    val pace = rememberPace()
    val context = LocalContext.current
    Figures(Fmt.dist(r.route.lengthM) to "afstand", Fmt.hours(pace.timeMs(r.route.lengthM, climb)) to if (pace.learned) "jouw tempo" else "ongeveer", if (r.route.line.hasElevation) "${climb.roundToInt()} m" to "stijging" else "–" to "stijging")
    if (model.task?.goal != null && r.route.line.hasElevation) r.route.line.steepM().let { s ->
        Soft(if (s == 0.0) "Geen steile klimmen" else "${Fmt.dist(s)} steil bergop", Modifier.padding(top = 6.dp))
    }
    if (model.bikeM > 0) Soft("Eerst ongeveer ${Fmt.dist(model.bikeM.toDouble())} fietsen", Modifier.padding(top = 6.dp))
    Traffic.of(r.mix)?.let { Soft(it.label, Modifier.padding(top = 6.dp)) }
    model.remark?.let { Text(it, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error) }
    // Eerst de knoppen, dan pas de details: zo hoef je nooit te scrollen om te bewaren.
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        GlowButton(if (model.task != null) "Kies deze lus" else "Bewaar route", Modifier.weight(1f), keep)
        if (model.bikeM > 0) OutlinedButton({ bikeTo(context, r.route.line.lat[0], r.route.line.lon[0]) }, Modifier.weight(1f)) { Text("Fiets erheen") }
    }
    if (model.task != null) Soft("Gaat meteen naar je horloge, met de kaart.", Modifier.padding(top = 4.dp))
    // Vier knoppen naast elkaar: met de gewone marge breekt de tekst af.
    val tight = PaddingValues(horizontal = 4.dp)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (model.draw) {
            OutlinedButton({ model.undo() }, Modifier.weight(1f), contentPadding = tight) { Text("Punt weg", maxLines = 1, softWrap = false) }
            if (!r.route.isLoop) OutlinedButton({ model.close() }, Modifier.weight(1f), contentPadding = tight) { Text("Maak lus", maxLines = 1, softWrap = false) }
        }
        if (model.draw) TextButton(toggle, Modifier.weight(1f), contentPadding = tight) { Text(if (more) "Minder" else "Meer") }
        if (!model.draw) OutlinedButton({ model.flip() }, Modifier.weight(1f)) { Text("Andere richting") }
        TextButton({ model.clear() }, Modifier.weight(1f), contentPadding = tight) { Text("Opnieuw", maxLines = 1, softWrap = false) }
    }
    if (more) {
        Spacer(Modifier.height(10.dp))
        val m = r.mix
        Share("Bos", m.forest)
        Share("Onverhard", m.unpaved)
        Share("Langs water", m.water)
        if (m.noise > 0.03) Share("Bij verkeer", m.noise)
        if (m.busy > 0.005) Share("Drukke weg", m.busy)
        if (r.highlights.isNotEmpty()) {
            Title("Onderweg")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                r.highlights.take(12).forEach { h ->
                    Column(Modifier.width(120.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { model.place = h }) {
                        Photo(h.photo, h.name, Modifier.fillMaxWidth().height(70.dp))
                        Text(h.name, Modifier.padding(horizontal = 8.dp).padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(h.type, Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
        if (r.route.line.hasElevation) Heights(r.route.line, Modifier.padding(top = 10.dp))
    }
}

/** Geeft het vertrekpunt door aan je eigen navigatie-app. */
fun bikeTo(context: Context, lat: Double, lon: Double) {
    val at = "%.6f,%.6f".format(java.util.Locale.US, lat, lon)
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:$at?q=$at(Vertrekpunt)")))
    } catch (e: android.content.ActivityNotFoundException) {
        context.phone.notice.value = "Geen navigatie-app gevonden"
    }
}

/** Aandeel van de route als balk met het getal erbij. */
@Composable
private fun Share(label: String, part: Double) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium)
    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Box(Modifier.fillMaxWidth(part.toFloat().coerceIn(0f, 1f)).height(8.dp).background(MaterialTheme.colorScheme.primary))
    }
    Text("${(part * 100).roundToInt()} %", Modifier.width(52.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun PlaceCard(h: Highlight, onClose: () -> Unit, onStart: () -> Unit, draw: Boolean) = Column {
    val open = LocalUriHandler.current
    if (h.photo != null) Photo(h.photo, h.name, Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp)))
    Text(h.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    Soft(listOfNotNull(h.type.takeIf { it != h.name }, h.info).joinToString(" · "))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
        Button(onStart) { Text(if (draw) "Langs hier" else "Vertrek hier") }
        h.link?.let { OutlinedButton({ runCatching { open.openUri(it) } }) { Text("Wikipedia") } }
        // De maker en de licentie staan op de pagina van de foto.
        h.photo?.let { OutlinedButton({ runCatching { open.openUri("https://commons.wikimedia.org/wiki/File:" + enc(it)) } }) { Text("Over de foto") } }
        TextButton(onClose) { Text("Sluit") }
    }
}

private fun enc(s: String) = java.net.URLEncoder.encode(s.replace(' ', '_'), "UTF-8").replace("+", "%20")

private val photos = object : LruCache<String, Bitmap>(12_000_000) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

@Composable
private fun Photo(file: String?, description: String, modifier: Modifier) {
    var image by remember(file) { mutableStateOf(file?.let { photos.get(it) }) }
    LaunchedEffect(file) {
        if (file != null && image == null) image = withContext(Dispatchers.IO) {
            attempt { Net.get(null, "https://commons.wikimedia.org/wiki/Special:FilePath/${enc(file)}?width=500")?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()?.also { photos.put(file, it) }
        }
    }
    val b = image
    if (b != null) Image(b.asImageBitmap(), description, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), Alignment.Center) { Glyph(nl.corunner.gsm.R.drawable.ic_star, null, Modifier.size(24.dp)) }
}

@SuppressLint("MissingPermission")
private suspend fun currentLocation(context: Context): Location? {
    val lm = context.getSystemService(LocationManager::class.java)
    for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) if (runCatching { lm.isProviderEnabled(p) }.getOrDefault(false)) {
        val l = attempt {
            kotlinx.coroutines.withTimeoutOrNull(8000) {
                suspendCancellableCoroutine<Location?> { c ->
                    val cancel = android.os.CancellationSignal()
                    c.invokeOnCancellation { cancel.cancel() }
                    LocationManagerCompat.getCurrentLocation(lm, p, cancel, context.mainExecutor) { if (c.isActive) c.resume(it) }
                }
            } ?: lm.getLastKnownLocation(p)
        }.getOrNull()
        if (l != null) return l
    }
    return null
}
