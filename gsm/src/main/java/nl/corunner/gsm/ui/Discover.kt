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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.haaik.core.Fmt
import app.haaik.core.Highlight
import app.haaik.core.PathGraph
import app.haaik.core.Route
import app.haaik.core.ScenicRoute
import app.haaik.core.Taste
import app.haaik.data.Net
import app.haaik.data.RouteStore
import app.haaik.data.attempt
import nl.corunner.gsm.phone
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

private typealias Spot = Pair<Double, Double>

class DiscoverModel(app: Application) : AndroidViewModel(app) {
    private val phone = app.phone
    private val prefs = app.getSharedPreferences("ontdek", Context.MODE_PRIVATE)
    val eye = MapEye(prefs.getFloat("lat", 50.8565f).toDouble(), prefs.getFloat("lon", 4.6957f).toDouble(), prefs.getFloat("zoom", 14f).toDouble())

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
            prefs.edit { putBoolean("bos", t.forest).putBoolean("onverhard", t.unpaved).putBoolean("water", t.water).putBoolean("highlights", t.highlights).putBoolean("verhard", t.paved) }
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

    /** Er kwam een punt bij terwijl er gerekend werd. */
    private var again = false

    fun remember() = prefs.edit { putFloat("lat", eye.lat.toFloat()).putFloat("lon", eye.lon.toFloat()).putFloat("zoom", eye.zoom.toFloat()).putFloat("km", km) }

    fun mode(drawing: Boolean) {
        clear()
        draw = drawing
    }

    fun clear() {
        job?.cancel()
        job = null
        pins = emptyList()
        found = emptyList()
        error = null
        busy = null
    }

    fun tap(spot: Spot) {
        place = null
        // Bij het tekenen mag je doortikken terwijl er nog gerekend wordt.
        if (busy != null && !draw) return
        error = null
        if (!draw) {
            pins = listOf(spot)
            found = emptyList()
        } else {
            pins = pins + spot
            if (busy == null) redraw()
        }
    }

    /** Dezelfde lus, andersom. */
    fun flip() {
        found = found.mapIndexed { i, r -> if (i == chosen) r.with(r.route.reversed()) else r }
    }

    fun undo() {
        pins = pins.dropLast(1)
        found = emptyList()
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

    fun search() {
        val (lat, lon) = pins.firstOrNull() ?: return
        found = emptyList()
        remember()
        work("Zoeken…") {
            val target = km * 1000.0
            val area = phone.areas.load(lat, lon, PathGraph.radiusFor(target)) { busy = it }
            places = area.highlights
            busy = "Mooiste lussen uitzoeken…"
            val out = withContext(Dispatchers.Default) {
                area.graph.loops(lat, lon, target, taste, area.highlights, cancelled = { !isActive }) { i, n -> part = i.toFloat() / n }
            }
            if (out.isEmpty()) error = "Geen goede lus van ${km.roundToInt()} km gevonden vanaf hier. Kies een andere afstand of een plek dichter bij paden." else show(out, fit = true)
        }
    }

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
        phone.routes.save(saved)
        phone.saveMap(saved)
        return saved
    }
}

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
fun DiscoverScreen(openRoute: (String) -> Unit, model: DiscoverModel = viewModel()) {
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

    Box(Modifier.fillMaxSize()) {
        MapBox(
            model.eye, Modifier.fillMaxSize(), trails, model.places, model.pins, model.me, bottomDp = panel, underStatusBar = true,
            // Wie tekent wil een punt zetten, ook boven op een plek.
            onPlace = { if (model.draw) model.tap(it.lat to it.lon) else model.place = it }, onTap = { la, lo -> model.tap(la to lo) },
        )
        Column(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).padding(top = 44.dp), Arrangement.spacedBy(4.dp)) {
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
                        if (model.found.isNotEmpty()) Results(model, more, { details = !details }) { scope.launch { model.keep()?.let { openRoute(it.id) } } } else if (model.draw) DrawPanel(model) else LoopPanel(model)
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

@Composable
private fun LoopPanel(model: DiscoverModel) = Column {
    Text(if (model.pins.isEmpty()) "Tik op de kaart waar je wil vertrekken" else "Lus van ${model.km.roundToInt()} km", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    if (model.pins.isEmpty()) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Soft("Of begin in het midden van de kaart.", Modifier.weight(1f))
        TextButton({ model.tap(model.eye.lat to model.eye.lon) }) { Text("Midden") }
    } else {
        Slider(model.km, { model.km = it.roundToInt().toFloat() }, valueRange = 2f..21f, steps = 18)
        TasteChips(model)
        Button({ model.search() }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Zoek mooie routes") }
    }
}

@Composable
private fun TasteChips(model: DiscoverModel) = Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
    val t = model.taste
    FilterChip(t.forest, { model.taste = t.copy(forest = !t.forest) }, { Text("Bos") })
    // Een van beide, of geen: dan maakt de ondergrond niet uit.
    FilterChip(t.unpaved && !t.paved, { model.taste = if (t.unpaved && !t.paved) t.copy(unpaved = false) else t.copy(unpaved = true, paved = false) }, { Text("Onverhard") })
    FilterChip(t.paved, { model.taste = t.copy(paved = !t.paved, unpaved = false) }, { Text("Verhard") })
    FilterChip(t.water, { model.taste = t.copy(water = !t.water) }, { Text("Water") })
    FilterChip(t.highlights, { model.taste = t.copy(highlights = !t.highlights) }, { Text("Highlights") })
}

@Composable
private fun DrawPanel(model: DiscoverModel) = Column {
    Text(if (model.pins.isEmpty()) "Tik je vertrekpunt aan" else "Tik het volgende punt aan", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Soft("Corunner verbindt de punten langs de paden waarop je tikt.", Modifier.padding(vertical = 4.dp))
    TasteChips(model)
    if (model.pins.isNotEmpty()) TextButton({ model.undo() }) { Text("Punt weg") }
}

@Composable
private fun Results(model: DiscoverModel, more: Boolean, toggle: () -> Unit, keep: () -> Unit) = Column {
    val r = model.found.getOrNull(model.chosen) ?: return@Column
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
    Figures(Fmt.dist(r.route.lengthM) to "afstand", Fmt.hours(pace.timeMs(r.route.lengthM, climb)) to if (pace.learned) "jouw tempo" else "ongeveer", if (r.route.line.hasElevation) "${climb.roundToInt()} m" to "stijging" else "–" to "stijging")
    // Eerst de knoppen, dan pas de details: zo hoef je nooit te scrollen om te bewaren.
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        Button(keep, Modifier.weight(1f)) { Text("Bewaar route") }
    }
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
