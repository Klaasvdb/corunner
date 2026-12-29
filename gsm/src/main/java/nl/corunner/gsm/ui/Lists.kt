package nl.corunner.gsm.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.haaik.core.Fmt
import app.haaik.core.Gpx
import app.haaik.core.Highlight
import app.haaik.core.Line
import app.haaik.core.Route
import app.haaik.data.Link
import app.haaik.data.attempt
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.corunner.gsm.BuildConfig
import nl.corunner.gsm.Pairing
import nl.corunner.gsm.Sync
import nl.corunner.gsm.R
import nl.corunner.gsm.importGpx
import nl.corunner.gsm.phone
import nl.corunner.shared.Format
import nl.corunner.shared.HeartRateZones
import nl.corunner.shared.RunPace
import nl.corunner.shared.RunStats
import nl.corunner.shared.WorkoutSummary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, back: (() -> Unit)? = null, actions: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) = Scaffold(
    topBar = {
        TopAppBar(
            { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { if (back != null) IconButton(back) { Glyph(R.drawable.ic_back, "Terug") } }, actions = { actions() },
            windowInsets = TopAppBarDefaults.windowInsets,
        )
    },
    contentWindowInsets = WindowInsets(0),
    content = content,
)

@Composable
private fun Entry(title: String, second: String, onClick: () -> Unit) = Card(onClick, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Soft(second)
    }
}

/** Jouw looptempo volgens je trainingen; tot er genoeg zijn een gewoon gemiddelde. */
@Composable
fun rememberPace(): RunPace {
    val store = LocalContext.current.phone.trainings
    val all by store.trainings.collectAsState()
    LaunchedEffect(Unit) { store.load() }
    return remember(all) { RunPace.learn(all.orEmpty()) }
}

// --- Routes ---------------------------------------------------------------------------------------------------------

@Composable
fun RoutesScreen(open: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val routes by context.phone.routes.routes.collectAsState()
    LaunchedEffect(Unit) { context.phone.routes.load() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { importGpx(context, uri)?.let(open) } }
    Page("Routes", actions = { TextButton({ pick.launch(arrayOf("*/*")) }) { Text("Gpx openen") } }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val list = routes
            if (list != null && list.isEmpty()) item { Soft("Nog geen routes. Zoek of teken er een op de kaart, of open een gpx-bestand.") }
            items(list.orEmpty(), { it.id }) { r -> Entry(r.name, Fmt.dist(r.lengthM) + if (r.isLoop) " · lus" else "") { open(r.id) } }
        }
    }
}

@Composable
fun RouteScreen(id: String, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val routes by context.phone.routes.routes.collectAsState()
    LaunchedEffect(Unit) { context.phone.routes.load() }
    val route = routes?.firstOrNull { it.id == id } ?: return Page("Route", back) { }
    var naming by remember { mutableStateOf(false) }
    var wiping by remember { mutableStateOf(false) }
    Page(route.name, back, actions = { IconButton({ share(context, route) }) { Glyph(R.drawable.ic_share, "Gpx delen") } }) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            TrackMap(route.line, route.waypoints.map { Highlight(it.lat, it.lon, it.name, "Punt", 3) })
            val climb = remember(route) { route.line.climb().first }
            val pace = rememberPace()
            Figures(
                Fmt.dist(route.lengthM) to "afstand", Fmt.hours(pace.timeMs(route.lengthM, climb)) to if (pace.learned) "jouw tempo" else "ongeveer",
                (if (route.line.hasElevation) "${climb.roundToInt()} m" else "–") to "stijging", modifier = Modifier.padding(vertical = 14.dp),
            )
            Heights(route.line)
            Soft("Pijlen tonen de looprichting, vanaf de groene stip.", Modifier.padding(top = 8.dp))
            if (route.waypoints.isNotEmpty()) {
                Title("Onderweg")
                route.waypoints.forEach { Text("•  ${it.name}", Modifier.padding(vertical = 2.dp)) }
            }
            var sending by remember { mutableStateOf(false) }
            FilledTonalButton({
                sending = true
                context.phone.scope.launch {
                    context.phone.notice.value = if (context.phone.toWatch(route)) "Route onderweg naar je horloge" else "Dat lukte niet. Staat bluetooth aan?"
                    sending = false
                }
            }, Modifier.fillMaxWidth().padding(top = 16.dp), !sending) { Text(if (sending) "Kaart inpakken…" else "Stuur naar je horloge") }
            TextButton({ bikeTo(context, route.line.lat[0], route.line.lon[0]) }, Modifier.fillMaxWidth()) { Text("Wijs me de weg naar het begin") }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ naming = true }, Modifier.weight(1f)) { Text("Naam") }
                OutlinedButton({ scope.launch { context.phone.routes.save(route.reversed()); context.phone.sync.soon() } }, Modifier.weight(1f)) { Text("Keer om") }
                OutlinedButton({ wiping = true }, Modifier.weight(1f)) { Text("Wis") }
            }
        }
    }
    if (naming) {
        var text by remember { mutableStateOf(route.name) }
        AlertDialog({ naming = false }, {
            TextButton({
                val name = text.trim().take(60)
                if (name.isNotEmpty()) scope.launch { context.phone.routes.save(Route(route.id, name, route.line, route.waypoints)); context.phone.sync.soon() }
                naming = false
            }) { Text("Bewaar") }
        }, title = { Text("Naam van de route") }, text = { OutlinedTextField(text, { text = it }, singleLine = true) })
    }
    if (wiping) Sure("Route wissen?", "Dit kan je niet ongedaan maken.", { wiping = false }) {
        back()
        context.phone.scope.launch { context.phone.routes.delete(id); context.phone.sync.soon() }
    }
}

@Composable
private fun Sure(title: String, text: String, close: () -> Unit, yes: () -> Unit) = AlertDialog(close, {
    TextButton({
        close()
        yes()
    }) { Text("Wis") }
}, dismissButton = { TextButton(close) { Text("Toch niet") } }, title = { Text(title) }, text = { Text(text) })

@Composable
private fun TrackMap(line: Line, places: List<Highlight> = emptyList()) {
    val eye = remember { MapEye(line.bounds.centerLat, line.bounds.centerLon, 12.0) }
    LaunchedEffect(line.length) { eye.fit(line) }
    Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(20.dp))) {
        MapBox(eye, Modifier.fillMaxSize(), listOf(Trail(line)), places, line.takeIf { it.size > 0 }?.let { listOf(it.lat[0] to it.lon[0]) }.orEmpty())
    }
}

// --- Trainingen -----------------------------------------------------------------------------------------------------

private val WorkoutSummary.title get() = if (intervals) "Intervaltraining" else "Vrije loop"

private fun perKm(secPerKm: Double?) = Format.pace(secPerKm).let { if (it.startsWith("-")) "–" else "$it /km" }

@Composable
fun TrainingsScreen(open: (Long) -> Unit) {
    val context = LocalContext.current
    val trainings by context.phone.trainings.trainings.collectAsState()
    LaunchedEffect(Unit) {
        context.phone.trainings.load()
        context.phone.askTrainings()
    }
    Page("Trainingen") { p ->
        val list = trainings ?: return@Page
        val s = remember(list) { RunStats(list) }
        LazyColumn(Modifier.fillMaxSize().padding(p), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) {
                item { Soft("Hier komen de trainingen van je horloge, vanzelf zodra het in de buurt is. Op het horloge heb je daarvoor minstens Corunner 0.3 nodig.") }
                return@LazyColumn
            }
            item {
                Figures(Fmt.dist(s.week.distanceM) to "deze week", Fmt.dist(s.month.distanceM) to "deze maand", Fmt.dist(s.total.distanceM) to "totaal")
                Title("Kilometers per week")
                WeekBars(remember(s) { s.weeks() })
                Figures(
                    "${s.total.count}" to "trainingen", Fmt.hours(s.total.activeMs) to "gelopen", (s.longest?.let { Fmt.dist(it.distanceM) } ?: "–") to "langste",
                    modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
                )
            }
            items(list, { it.startEpochMs }) { w ->
                Entry("${Fmt.dist(w.distanceM)} · ${Format.duration(w.activeMs)}", "${Fmt.date(w.startEpochMs)} · ${w.title.lowercase()} · ${perKm(w.avgPaceSecPerKm)}") { open(w.startEpochMs) }
            }
        }
    }
}

@Composable
fun TrainingScreen(id: Long, back: () -> Unit) {
    val context = LocalContext.current
    val trainings by context.phone.trainings.trainings.collectAsState()
    LaunchedEffect(Unit) { context.phone.trainings.load() }
    val w = trainings?.firstOrNull { it.startEpochMs == id } ?: return Page("Training", back) { }
    val bare = remember(w) { w.route.takeIf { it.size > 1 }?.let { r -> Route("training", "${w.title} ${Fmt.date(id)}", Line(DoubleArray(r.size) { r[it][0] }, DoubleArray(r.size) { r[it][1] }), emptyList()) } }
    // Het horloge bewaart geen hoogte per punt; die komt uit dezelfde hoogtegegevens als de kaart.
    val high by produceState(bare, bare) { value = bare?.let { context.phone.elevation.fill(it) } }
    var wiping by remember { mutableStateOf(false) }
    Page(w.title, back, actions = {
        bare?.let { r -> IconButton({ share(context, high ?: r) }) { Glyph(R.drawable.ic_share, "Gpx delen") } }
        IconButton({ wiping = true }) { Glyph(R.drawable.ic_delete, "Wissen") }
    }) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Soft("${Fmt.date(id)} · ${Fmt.time(id)}", Modifier.padding(bottom = 8.dp))
            if (System.currentTimeMillis() - id < 2 * 86_400_000L) Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).glow(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp)) {
                Text("Goed gedaan!", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Text("${((w.activeMs + 30_000) / 60_000)} min", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            }
            bare?.let { TrackMap(it.line) }
            Column(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                Figures(Fmt.dist(w.distanceM) to "afstand", Format.duration(w.activeMs) to "tijd", Format.pace(w.avgPaceSecPerKm) to "min per km")
                Figures((w.avgHr?.toString() ?: "–") to "gem. hartslag", (w.maxHr?.toString() ?: "–") to "max. hartslag", (w.avgCadence?.takeIf { it > 0 }?.toString() ?: "–") to "stappen/min")
                Figures(Fmt.count(w.steps) to "stappen", "${w.calories.roundToInt()}" to "kcal", "${w.elevationGainM.roundToInt()} m" to "stijging")
            }
            high?.line?.takeIf { it.hasElevation }?.let {
                Title("Hoogte")
                Heights(it)
            }
            if (w.zoneMs.size == 5 && w.zoneMs.sum() > 0) {
                Title("Hartslagzones")
                Zones(w.zoneMs)
            }
            if (w.splits.isNotEmpty()) {
                Title("Per kilometer")
                w.splits.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text("${s.km}", Modifier.weight(0.6f))
                        Text(Format.duration(s.durationMs), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(s.avgHr?.let { "$it bpm" } ?: "–", Modifier.weight(1f))
                    }
                    HorizontalDivider()
                }
            }
            Box(Modifier.height(24.dp))
        }
    }
    if (wiping) Sure("Training wissen?", "Ze verdwijnt van je gsm en je server en komt niet terug. Op je horloge blijft ze staan.", { wiping = false }) {
        back()
        context.phone.scope.launch { context.phone.trainings.delete(id); context.phone.refresh() }
    }
}

private val ZONE_COLORS = listOf(Color(0xFF7A8FA8), Color(0xFF2F7DD1), Color(0xFF2E8B57), Color(0xFFE08A00), Color(0xFFD32F2F))

/** Tijd in elke zone, met naam en getal: de kleur alleen hoeft niets te vertellen. */
@Composable
private fun Zones(ms: List<Long>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val top = ms.max().coerceAtLeast(1)
    ms.forEachIndexed { i, t ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1} ${HeartRateZones.names[i]}", Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium)
            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Box(Modifier.fillMaxWidth(t.toFloat() / top).height(10.dp).background(ZONE_COLORS[i]))
            }
            Text(Format.duration(t), Modifier.width(64.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// --- Horloge --------------------------------------------------------------------------------------------------------

/** De repo is privé: de app kan zelf niet kijken of er iets nieuws is, de browser waarin je aangemeld bent wel. */
private const val RELEASES = "https://github.com/Klaasvdb/corunner/releases"

private class Watch(val name: String?, val ready: Boolean)

@Composable
fun WatchScreen(alerts: () -> Unit, sync: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val open = LocalUriHandler.current
    var turn by remember { mutableIntStateOf(0) }
    val watch by produceState<Watch?>(null, turn) {
        // Blijft kijken zolang dit scherm open is: verbindingen komen en gaan.
        while (true) {
            val ours = context.phone.findWatch()
            value = Watch((ours ?: attempt { Link.connected(context) }.getOrNull()?.firstOrNull())?.displayName, ours != null)
            delay(8000)
        }
    }
    var used by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(turn) { used = context.phone.maps.usage().second }
    Page("Horloge") { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(16.dp)) {
            val w = watch
            Text(if (w == null) "Horloge zoeken…" else w.name ?: "Geen horloge verbonden", style = MaterialTheme.typography.titleLarge)
            if (w != null) Soft(
                when {
                    w.ready -> "Verbonden. Nieuwe trainingen komen vanzelf hierheen."
                    w.name != null -> "Verbonden, maar Corunner meldt zich niet. Staat versie 0.3 of nieuwer op je horloge?"
                    else -> "Zet bluetooth aan en koppel je horloge met de app van de maker."
                },
            )
            if (w?.name != null) FilledTonalButton({
                scope.launch { context.phone.notice.value = if (context.phone.askTrainings()) "Trainingen opgevraagd" else "Horloge antwoordt niet" }
            }, Modifier.padding(top = 10.dp)) { Text("Haal trainingen op") }
            Title("Meldingen")
            Soft("Wat je horloge tijdens het lopen zegt, en je herinneringen.")
            OutlinedButton(alerts, Modifier.padding(top = 6.dp)) { Text("Stel meldingen in") }
            Title("Synchroniseren")
            val state by context.phone.sync.state.collectAsState()
            LaunchedEffect(Unit) { context.phone.sync.load() }
            val s = state
            Soft(if (s?.key == null) "Bewaar je schema, trainingen en routes ook op je eigen server." else s.problem ?: if (s.okAt > 0) "Laatst gelukt: ${Fmt.date(s.okAt)}, ${Fmt.time(s.okAt)}" else "Gekoppeld")
            OutlinedButton(sync, Modifier.padding(top = 6.dp)) { Text(if (s?.key == null) "Koppel met je server" else "Bekijk") }
            Title("Corunner bijwerken")
            Soft("Deze app is versie ${BuildConfig.VERSION_NAME}. Of er een nieuwere is, zie je op GitHub. Meld je daar aan in je browser, anders vindt die de pagina niet.")
            OutlinedButton({
                runCatching { open.openUri(RELEASES) }.onFailure { context.phone.notice.value = "Geen browser gevonden om GitHub te openen" }
            }, Modifier.padding(top = 6.dp)) { Text("Bekijk versies op GitHub") }
            Soft("corunner-gsm-….apk is voor deze gsm: downloaden en openen.", Modifier.padding(top = 6.dp))
            Soft("corunner-horloge-….apk is voor je horloge: die zet je erop vanaf een computer, via draadloze foutopsporing.", Modifier.padding(top = 6.dp))
            Soft("Werk ze samen bij, ze horen bij elkaar. De versie op je horloge staat daar onderaan bij Instellingen.", Modifier.padding(top = 6.dp))
            Title("Opslag")
            Soft("Kaarten op deze telefoon: ${used?.let { Fmt.size(it) } ?: "…"}")
            TextButton({
                scope.launch {
                    context.phone.maps.clear()
                    turn++
                }
            }) { Text("Kaarten wissen") }
            Title("Bronnen")
            Soft("Kaart en paden: © OpenStreetMap-bijdragers (ODbL), tegels van OpenFreeMap en OpenMapTiles. Plekken: OpenStreetMap en Wikipedia (CC BY-SA). Foto's: Wikimedia Commons, maker en licentie via Over de foto. Hoogte: Terrain Tiles op AWS. Topokaarten: © NGI-IGN CartoWeb.be (CC BY-NC) en © OpenTopoMap (CC-BY-SA, gegevens OpenStreetMap en SRTM). Luchtfoto: © Digitaal Vlaanderen.")
            Soft("Je trainingen gaan van je horloge naar je gsm, en naar je eigen server als je die koppelt. Bekijk je de kaart of zoek je routes, dan zien deze diensten welk gebied je bekijkt.", Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
fun SyncScreen(back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sync = context.phone.sync
    val s = sync.state.collectAsState().value
    val open = LocalUriHandler.current
    LaunchedEffect(Unit) { sync.load() }
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    pairing?.let { p ->
        LaunchedEffect(p) {
            while (true) {
                delay(3000)
                val r = attempt { sync.paired(p) }
                // Even geen netwerk is geen reden om te stoppen; een verlopen code wel.
                if (r.exceptionOrNull()?.message == "verlopen") error = "De code is verlopen. Vraag een nieuwe." else if (r.getOrNull() != true) continue
                pairing = null
                break
            }
        }
    }
    Page("Synchroniseren", back) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(10.dp)) {
            if (s?.key != null) {
                Text("Gekoppeld met ${Sync.SERVER.removePrefix("https://")}", style = MaterialTheme.typography.titleLarge)
                Soft("Als ${s.who}. Wijzigingen gaan vanzelf.")
                Soft(s.problem ?: if (s.okAt > 0) "Laatst gelukt: ${Fmt.date(s.okAt)}, ${Fmt.time(s.okAt)}" else "Bezig met de eerste keer…")
                FilledTonalButton({
                    busy = true
                    scope.launch {
                        context.phone.notice.value = if (sync.run()) "Alles staat gelijk" else "Dat lukte niet"
                        busy = false
                    }
                }, Modifier.fillMaxWidth(), !busy) { Text(if (busy) "Bezig…" else "Nu synchroniseren") }
                OutlinedButton({ scope.launch { sync.leave() } }, Modifier.fillMaxWidth()) { Text("Ontkoppel deze gsm") }
                Soft("Ontkoppelen wist niets, hier niet en op de server niet.")
                return@Column
            }
            s?.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("Je schema, trainingen en routes komen dan ook op je eigen server te staan. Op een nieuwe gsm krijg je alles terug.")
            Soft("Je vertrekpunten blijven op deze gsm.")
            val code = pairing
            if (code == null) GlowButton(if (busy) "Even wachten…" else "Vraag een code") {
                if (!busy) scope.launch {
                    busy = true
                    error = null
                    val r = attempt { sync.pair() }
                    pairing = r.getOrNull()
                    if (r.isFailure) error = "De server is nu niet bereikbaar. Probeer het straks opnieuw."
                    busy = false
                }
            } else {
                Text("1. Open de website en meld je aan.")
                OutlinedButton({ runCatching { open.openUri(Sync.SERVER) } }, Modifier.fillMaxWidth()) { Text("Open ${Sync.SERVER.removePrefix("https://")}") }
                Text("2. Typ daar deze code. Ze blijft tien minuten geldig.")
                Text(code.code, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Soft("Wachten op je bevestiging…")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private fun share(context: Context, route: Route) {
    context.phone.scope.launch {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "delen").apply { deleteRecursively(); mkdirs() }
            val f = File(dir, route.name.replace(Regex("[^\\p{L}0-9 _-]+"), "").trim().ifEmpty { "route" }.take(50) + ".gpx")
            f.writeText(Gpx.writeRoute(route))
            FileProvider.getUriForFile(context, "nl.corunner.delen", f)
        }
        val send = Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        withContext(Dispatchers.Main) { context.startActivity(Intent.createChooser(send, null)) }
    }
}
