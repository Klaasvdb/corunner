package nl.corunner.gsm.ui

import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.geojson.MultiLineString
import kotlin.math.abs
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import app.haaik.core.Way
import app.haaik.core.TilePlan
import app.haaik.core.MapTile
import app.haaik.core.Kind
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.haaik.core.Access
import app.haaik.core.Bounds
import app.haaik.core.Contours
import app.haaik.core.HeightGrid
import app.haaik.core.Highlight
import app.haaik.core.Line
import app.haaik.core.Mercator
import nl.corunner.gsm.phone
import nl.corunner.shared.PaceTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.any
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.exponential
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.gte
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.hillshadeExaggeration
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconKeepUpright
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.symbolPlacement
import org.maplibre.android.style.layers.PropertyFactory.symbolSpacing
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textOptional
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterDemSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Waar de kaart naar kijkt; verander [target] om ze te verplaatsen. */
class MapEye(lat: Double, lon: Double, zoom: Double) {
    var lat = lat
        internal set
    var lon = lon
        internal set
    var zoom = zoom
        internal set
    internal var target by mutableStateOf<Any?>(null)

    fun fit(line: Line) {
        target = line
    }

    fun go(lat: Double, lon: Double, zoom: Double = 14.0) {
        target = Triple(lat, lon, zoom)
    }
}

/** [strong]: de gekozen route, met pijlen in de looprichting. [walked]: wat je al gestapt hebt. [pace] kleurt de lijn naar tempo. */
class Trail(val line: Line, val strong: Boolean = true, val walked: Boolean = false, val pace: PaceTrack? = null)

internal const val STYLE = "https://tiles.openfreemap.org/styles/liberty"

/**
 * Achtergrondkaarten. De topokaarten worden enkel bekeken, nooit in bulk opgehaald: zo vragen NGI (gratis voor
 * niet-commercieel gebruik) en OpenTopoMap het.
 */
enum class BaseMap(val label: String, val about: String, internal val tiles: String?, internal val maxZoom: Int, internal val credit: String) {
    WALK("Wandelkaart", "Paden, reliëf en hoogtelijnen, overal", null, 0, ""),
    NGI("Topokaart NGI", "Officiële topografische kaart van België", "https://cartoweb.wmts.ngi.be/1.0.0/topo/default/3857/{z}/{y}/{x}.png", 17, "© NGI-IGN CartoWeb.be (CC BY-NC)"),
    OPENTOPO("OpenTopoMap", "Hoogtelijnen en wandelsymbolen, wereldwijd", "https://a.tile.opentopomap.org/{z}/{x}/{y}.png", 17, "Kaartgegevens: © OpenStreetMap-bijdragers, SRTM | Weergave: © OpenTopoMap (CC-BY-SA)"),
    PHOTO("Luchtfoto Vlaanderen", "Recentste winterfoto", "https://geo.api.vlaanderen.be/OMWRGBMRVL/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=omwrgbmrvl&STYLE=&FORMAT=image/png&TILEMATRIXSET=GoogleMapsVL&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}", 19, "© Digitaal Vlaanderen"),
    ;

    internal fun style(): Style.Builder {
        val url = tiles ?: return Style.Builder().fromUri(STYLE)
        val source = org.json.JSONObject().put("type", "raster").put("tiles", org.json.JSONArray(listOf(url))).put("tileSize", 256).put("maxzoom", maxZoom).put("attribution", credit)
        return Style.Builder().fromJson(
            org.json.JSONObject().put("version", 8).put("glyphs", "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf")
                .put("sources", org.json.JSONObject().put("basis", source))
                .put("layers", org.json.JSONArray(listOf(org.json.JSONObject().put("id", "basis").put("type", "raster").put("source", "basis")))).toString(),
        )
    }
}

/** De gekozen achtergrondkaart met onze lijnen en plekken erop. */
// De kaart handelt tikken zelf af; de luisteraar houdt enkel de scrollende pagina tegen.
@SuppressLint("ClickableViewAccessibility")
@Composable
fun MapBox(
    eye: MapEye,
    modifier: Modifier = Modifier,
    trails: List<Trail> = emptyList(),
    places: List<Highlight> = emptyList(),
    /** Genummerde punten; het eerste is het vertrek. */
    pins: List<Pair<Double, Double>> = emptyList(),
    me: Pair<Double, Double>? = null,
    /** Hoeveel van de onderkant door een paneel bedekt is. */
    bottomDp: Int = 0,
    gestures: Boolean = true,
    underStatusBar: Boolean = false,
    /** De gebruiker verschuift de kaart zelf. */
    onDrag: () -> Unit = {},
    onPlace: (Highlight) -> Unit = {},
    onTap: (Double, Double) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tap by rememberUpdatedState(onTap)
    val pick by rememberUpdatedState(onPlace)
    val drag by rememberUpdatedState(onDrag)
    val shown by rememberUpdatedState(places)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var stop by remember { mutableIntStateOf(0) }
    val base by context.phone.base.collectAsState()
    val margin = (12 * density).toInt()
    val top = if (underStatusBar) WindowInsets.statusBars.getTop(LocalDensity.current) else 0
    val view = remember {
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true).logoEnabled(false)
            .attributionGravity(Gravity.TOP or Gravity.START).attributionMargins(intArrayOf(margin, top + margin, 0, 0)).compassMargins(intArrayOf(0, top + margin, margin, 0))
            .compassGravity(Gravity.TOP or Gravity.END)
            .camera(CameraPosition.Builder().target(LatLng(eye.lat, eye.lon)).zoom(eye.zoom).build())
            .scrollGesturesEnabled(gestures).zoomGesturesEnabled(gestures).rotateGesturesEnabled(gestures).tiltGesturesEnabled(false)
        MapView(context, options).apply {
            onCreate(null)
            // In een scrollende pagina zou die pagina elke veeg afpakken en was de kaart niet te verschuiven.
            if (gestures) setOnTouchListener { v, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var started = false
        var resumed = false
        val watch = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { view.onStop(); started = false }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(watch)
        view.getMapAsync { m ->
            map = m
            m.addOnCameraIdleListener {
                m.cameraPosition.let { p ->
                    p.target?.let {
                        eye.lat = it.latitude
                        eye.lon = it.longitude
                    }
                    eye.zoom = p.zoom
                }
                stop++
            }
            m.addOnCameraMoveStartedListener {
                if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    // Anders springt de kaart terug zodra het paneel van grootte verandert.
                    eye.target = null
                    drag()
                }
            }
            m.addOnMapClickListener { at ->
                val p = m.projection.toScreenLocation(at)
                val r = 22 * density
                val hit = m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), "plekken").firstOrNull()
                val place = hit?.getNumberProperty("i")?.toInt()?.let { shown.getOrNull(it) }
                if (place != null) pick(place) else tap(at.latitude, at.longitude)
                true
            }
        }
        onDispose {
            owner.lifecycle.removeObserver(watch)
            if (resumed) view.onPause()
            if (started) view.onStop()
            style = null
            map = null
            view.onDestroy()
        }
    }
    AndroidView({ view }, modifier)

    var broken by remember { mutableStateOf(false) }
    LaunchedEffect(map, base) {
        val m = map ?: return@LaunchedEffect
        style = null
        // Zonder internet mislukt het laden. MapLibre herprobeert dan wel, maar roept ons niet meer: de route bleef weg.
        val failed = MapView.OnDidFailLoadingMapListener { broken = true }
        view.addOnDidFailLoadingMapListener(failed)
        try {
            while (style == null) {
                broken = false
                m.setStyle(base.style()) { s ->
                    dress(s, base, density)
                    style = s
                }
                while (style == null && !broken) delay(500)
                if (style == null) delay(4000)
            }
        } finally {
            view.removeOnDidFailLoadingMapListener(failed)
        }
    }
    // Hoogtelijnen voor wat er in beeld is, telkens de kaart stilstaat.
    LaunchedEffect(style, stop) {
        val m = map ?: return@LaunchedEffect
        val target = style?.getSourceAs<GeoJsonSource>("hoogtelijnen") ?: return@LaunchedEffect
        val zoom = m.cameraPosition.zoom
        if (zoom < 11.2) return@LaunchedEffect target.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        val b = m.projection.visibleRegion.latLngBounds
        val marginLat = (b.latitudeNorth - b.latitudeSouth) * 0.25
        val marginLon = (b.longitudeEast - b.longitudeWest) * 0.25
        suspend fun lines() = withContext(Dispatchers.Default) {
            val grid = context.phone.maps.heights(Bounds(b.latitudeSouth - marginLat, b.longitudeWest - marginLon, b.latitudeNorth + marginLat, b.longitudeEast + marginLon), true) ?: return@withContext null
            // MapLibre telt in tegels van 512 punten, dus een zoomniveau lager dan het raster.
            val z = HeightGrid.Z.toDouble()
            FeatureCollection.fromFeatures(Contours.trace(grid, zoom + 1).map { c ->
                Feature.fromGeometry(LineString.fromLngLats((c.points.indices step 2).map { Point.fromLngLat(Mercator.lon(c.points[it], z), Mercator.lat(c.points[it + 1], z)) })).apply {
                    addBooleanProperty("dik", c.main)
                    addStringProperty("hoogte", "${c.level}")
                }
            })
        }
        // Lukte ophalen niet, dan straks opnieuw; anders kwamen ze pas terug als je de kaart verschoof.
        repeat(3) {
            lines()?.let { return@LaunchedEffect target.setGeoJson(it) }
            delay(20_000)
        }
    }

    // Paden zitten pas vanaf zoomniveau 14 in de kaart. Uitgezoomd tekenen we ze zelf, uit de fijne tegels van wat in beeld is.
    LaunchedEffect(style, stop) {
        val m = map ?: return@LaunchedEffect
        val target = style?.getSourceAs<GeoJsonSource>("paden") ?: return@LaunchedEffect
        val zoom = m.cameraPosition.zoom
        // Iets verder ingezoomd halen we ze al op, zodat er bij het uitzoomen geen gat valt.
        if (zoom < 11.3 || zoom > 15.2) return@LaunchedEffect
        val b = m.projection.visibleRegion.latLngBounds
        val x = Mercator.tileX(b.longitudeWest, 14)..Mercator.tileX(b.longitudeEast, 14)
        val y = Mercator.tileY(b.latitudeNorth, 14)..Mercator.tileY(b.latitudeSouth, 14)
        val cx = (x.first + x.last) / 2.0
        val cy = (y.first + y.last) / 2.0
        val keys = x.flatMap { i -> y.map { i to it } }.sortedBy { (i, j) -> abs(i - cx) + abs(j - cy) }.take(160)
        val features = ArrayList<Feature>()
        // Van het midden naar buiten, en telkens tonen wat er al is.
        for (some in keys.chunked(16)) {
            val got = withContext(Dispatchers.Default) {
                some.map { (i, j) -> async { context.phone.maps.ways(TilePlan.key(14, i, j), true)?.let { wayFeatures(it, i, j) }.orEmpty() } }.awaitAll().flatten()
            }
            if (got.isEmpty()) continue
            features.addAll(got)
            target.setGeoJson(FeatureCollection.fromFeatures(features.toList()))
        }
    }

    fun source(id: String) = style?.getSourceAs<GeoJsonSource>(id)
    LaunchedEffect(style, trails) {
        source("sporen")?.setGeoJson(FeatureCollection.fromFeatures(trails.filter { it.line.size > 1 }.flatMap { t ->
            fun part(kind: String, range: IntRange) = Feature.fromGeometry(LineString.fromLngLats(range.map { Point.fromLngLat(t.line.lon[it], t.line.lat[it]) })).apply { addStringProperty("soort", kind) }
            listOf(part(if (t.walked) "gestapt" else if (t.strong) "route" else "ander", 0 until t.line.size)) + t.pace?.parts.orEmpty().map { (step, a, b) -> part("tempo$step", a..b) }
        }))
    }
    LaunchedEffect(style, places) {
        source("plekken")?.setGeoJson(FeatureCollection.fromFeatures(places.mapIndexed { i, h ->
            Feature.fromGeometry(Point.fromLngLat(h.lon, h.lat)).apply {
                addNumberProperty("i", i)
                addNumberProperty("rang", h.rank)
                addStringProperty("naam", h.name)
            }
        }))
    }
    LaunchedEffect(style, pins) {
        source("punten")?.setGeoJson(FeatureCollection.fromFeatures(pins.mapIndexed { i, (la, lo) ->
            Feature.fromGeometry(Point.fromLngLat(lo, la)).apply { addStringProperty("tekst", if (pins.size == 1) "" else "${i + 1}") }
        }))
    }
    LaunchedEffect(style, me) {
        source("ik")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(me?.let { Feature.fromGeometry(Point.fromLngLat(it.second, it.first)) })))
    }
    val panel by rememberUpdatedState(bottomDp)
    LaunchedEffect(map, eye.target) {
        val m = map ?: return@LaunchedEffect
        if (eye.target == null) return@LaunchedEffect
        // Even wachten tot het paneel zijn grootte heeft. Daarna is het doel op: een paneel dat later groeit of krimpt mag je
        // zoom en plaats niet meer veranderen.
        if (eye.target is Line) delay(200)
        val edge = (40 * density).toInt()
        when (val t = eye.target) {
            is Line -> t.bounds.let {
                val b = LatLngBounds.from(it.north, it.east, it.south, it.west)
                m.easeCamera(CameraUpdateFactory.newLatLngBounds(b, edge, edge + edge / 2, edge, edge + (panel * density).toInt()), 400)
            }
            is Triple<*, *, *> -> m.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(t.first as Double, t.second as Double), t.third as Double), 400)
        }
        eye.target = null
    }
}

private fun wayFeatures(t: MapTile, x: Int, y: Int): List<Feature> = t.features.map { f ->
    Feature.fromGeometry(MultiLineString.fromLngLats(f.parts.map { p ->
        (p.indices step 2).map { Point.fromLngLat(Mercator.lon((x + p[it].toDouble() / t.extent) * 256, 14.0), Mercator.lat((y + p[it + 1].toDouble() / t.extent) * 256, 14.0)) }
    })).apply { addStringProperty("soort", if (f.kind == Kind.TRACK) "track" else if (f.detail == Way.SIDE) "side" else "path") }
}

/** Pijlpunt naar rechts: langs een lijn is dat vooruit. */
private fun arrow(density: Float): Bitmap {
    val size = (18 * density).toInt().coerceAtLeast(18)
    val b = createBitmap(size, size)
    val s = size.toFloat()
    val path = Path().apply {
        moveTo(s * 0.24f, s * 0.14f)
        lineTo(s * 0.88f, s * 0.5f)
        lineTo(s * 0.24f, s * 0.86f)
        lineTo(s * 0.4f, s * 0.5f)
        close()
    }
    val c = Canvas(b)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = s * 0.17f
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    c.drawPath(path, paint)
    paint.style = Paint.Style.FILL
    paint.color = Color.parseColor("#0B3F91")
    c.drawPath(path, paint)
    return b
}

/** Verbodsbord: rood met een witte balk. */
private fun sign(density: Float): Bitmap {
    val size = (13 * density).toInt().coerceAtLeast(13)
    val b = createBitmap(size, size)
    val c = Canvas(b)
    val m = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    c.drawCircle(m, m, m, paint)
    paint.color = Color.parseColor("#D32F2F")
    c.drawCircle(m, m, m * 0.86f, paint)
    paint.color = Color.WHITE
    c.drawRect(m * 0.45f, m * 0.82f, m * 1.55f, m * 1.18f, paint)
    return b
}

/** Wegen waar je te voet niet mag komen, op elke achtergrondkaart. */
private fun forbidden(s: Style, density: Float) {
    // De topokaarten en de luchtfoto zijn plaatjes; enkel de wandelkaart brengt deze gegevens zelf mee.
    if (s.getSource("openmaptiles") == null) s.addSource(VectorSource("openmaptiles", "https://tiles.openfreemap.org/planet"))
    fun oneOf(key: String, values: List<String>) = any(*values.map { eq(get(key), literal(it)) }.toTypedArray())
    val closed = all(oneOf("class", Access.WAYS), any(oneOf("foot", Access.CLOSED), all(oneOf("access", Access.CLOSED), not(oneOf("foot", Access.OPEN)))))
    s.addLayer(LineLayer("verboden", "openmaptiles").apply {
        sourceLayer = "transportation"
        minZoom = 13.5f
        setFilter(closed)
        setProperties(lineColor(Color.parseColor("#D32F2F")), lineWidth(1.6f), lineOpacity(0.85f))
    })
    s.addImage("verbodsbord", sign(density))
    s.addLayer(SymbolLayer("verboden-bord", "openmaptiles").apply {
        sourceLayer = "transportation"
        minZoom = 14.8f
        setFilter(closed)
        setProperties(symbolPlacement(Property.SYMBOL_PLACEMENT_LINE), symbolSpacing(110f), iconImage("verbodsbord"), iconIgnorePlacement(true), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT))
    })
}

/** Onze eigen lagen: routes, plekken en punten. */
private fun dress(s: Style, base: BaseMap, density: Float) {
    if (base == BaseMap.WALK) walkingMap(s)
    forbidden(s, density)
    for (id in listOf("sporen", "plekken", "punten", "ik")) s.addSource(GeoJsonSource(id))
    fun trail(id: String, kind: String, color: String, width: Float) = s.addLayer(LineLayer(id, "sporen").apply {
        setFilter(eq(get("soort"), literal(kind)))
        setProperties(lineColor(Color.parseColor(color)), lineWidth(width), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    })
    trail("spoor-licht", "ander", "#7A8FA8", 3.5f)
    trail("spoor-rand", "route", "#FFFFFF", 8f)
    trail("spoor", "route", "#C2186B", 5f)
    // Over de gewone lijn heen: die blijft zichtbaar als rand.
    PACE_COLORS.forEachIndexed { i, c -> trail("tempo$i", "tempo$i", c, 5.5f) }
    trail("gestapt-rand", "gestapt", "#FFFFFF", 7f)
    trail("gestapt", "gestapt", "#E8730C", 4.5f)
    s.addImage("pijl", arrow(density))
    s.addLayer(SymbolLayer("richting", "sporen").apply {
        setFilter(eq(get("soort"), literal("route")))
        setProperties(
            symbolPlacement(Property.SYMBOL_PLACEMENT_LINE), symbolSpacing(80f), iconImage("pijl"), iconKeepUpright(false),
            iconAllowOverlap(true), iconIgnorePlacement(true), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
        )
    })
    s.addLayer(CircleLayer("plekken", "plekken").withProperties(
        circleColor(Color.parseColor("#E8730C")), circleStrokeColor(Color.WHITE), circleStrokeWidth(1.5f),
        circleRadius(interpolate(exponential(1f), get("rang"), stop(1, 3.5f), stop(3, 6f), stop(5, 9f))),
    ))
    s.addLayer(SymbolLayer("plekken-naam", "plekken").apply {
        minZoom = 13f
        setFilter(gte(get("rang"), literal(3)))
        setProperties(
            textField(get("naam")), textFont(arrayOf("Noto Sans Bold")), textSize(12f), textColor(Color.parseColor("#7A3300")), textHaloColor(Color.WHITE), textHaloWidth(1.5f),
            textAnchor(Property.TEXT_ANCHOR_TOP), textOffset(arrayOf(0f, 0.8f)), textOptional(true),
        )
    })
    s.addLayer(CircleLayer("punten", "punten").withProperties(circleColor(Color.parseColor("#1E6B3C")), circleRadius(10f), circleStrokeColor(Color.WHITE), circleStrokeWidth(3f)))
    s.addLayer(SymbolLayer("punten-tekst", "punten").withProperties(textField(get("tekst")), textFont(arrayOf("Noto Sans Bold")), textSize(12f), textColor(Color.WHITE)))
    s.addLayer(CircleLayer("ik", "ik").withProperties(circleColor(Color.parseColor("#2979FF")), circleRadius(7f), circleStrokeColor(Color.WHITE), circleStrokeWidth(3f)))
}

private const val PATH_COLOR = "#2B2B2B"

/** Maakt van de gewone kaart een wandelkaart: reliëf, hoogtelijnen en duidelijke paden. */
private fun walkingMap(s: Style) {
    val firstLine = s.layers.firstOrNull { it is LineLayer }?.id
    val firstText = s.layers.firstOrNull { it is SymbolLayer }?.id
    s.addSource(RasterDemSource("hoogte", TileSet("2.1.0", "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png").apply {
        encoding = "terrarium"
        maxZoom = 13f
        attribution = "Hoogte: Terrain Tiles (Mapzen, AWS)"
    }, 256))
    HillshadeLayer("relief", "hoogte").withProperties(hillshadeExaggeration(0.35f)).let { if (firstLine != null) s.addLayerBelow(it, firstLine) else s.addLayer(it) }
    // Donker met een witte rand, zoals op een stafkaart: veldwegen een volle lijn, paden streepjes. Zo lijken ze niet op de
    // bruine hoogtelijnen. Tot zoom 14 komen ze uit onze eigen bron, daarna uit de kaart.
    s.addSource(GeoJsonSource("paden"))
    fun path(id: String, kind: String, far: Boolean, edge: Boolean) = LineLayer(id, if (far) "paden" else "openmaptiles").apply {
        if (far) {
            minZoom = if (kind == "side") 13f else 11.3f
            maxZoom = 14f
        } else {
            sourceLayer = "transportation"
            minZoom = 14f
        }
        val aside = any(*Way.TOWN_PATHS.map { eq(get("subclass"), literal(it)) }.toTypedArray())
        setFilter(if (far) eq(get("soort"), literal(kind)) else if (kind == "track") eq(get("class"), literal(kind)) else all(eq(get("class"), literal("path")), if (kind == "side") aside else not(aside)))
        // Voetpaden naast straten mogen de bospaden niet overstemmen.
        val scale = (if (kind == "track") 1.25f else if (kind == "side") 0.7f else 1f) * if (edge) 2.2f else 1f
        setProperties(
            lineColor(Color.parseColor(if (edge) "#FFFFFF" else if (kind == "side") "#7A7A7A" else PATH_COLOR)), lineJoin(Property.LINE_JOIN_ROUND), lineOpacity(if (edge) 0.8f else 1f),
            lineWidth(interpolate(exponential(1.4f), zoom(), stop(11.3, 0.7f * scale), stop(13, 1.1f * scale), stop(15, 1.7f * scale), stop(18, 3.6f * scale))),
        )
        if (kind != "track" && !edge) setProperties(lineDasharray(arrayOf(3f, 1.4f)))
    }
    val layers = listOf(true, false).flatMap { edge ->
        listOf("track", "path", "side").map { path("$it-ver$edge", it, true, edge) } + listOf("track", "path", "side").map { path("$it-dicht$edge", it, false, edge) }
    }
    for (l in layers) if (firstText != null) s.addLayerBelow(l, firstText) else s.addLayer(l)

    s.addSource(GeoJsonSource("hoogtelijnen"))
    fun contour(id: String, main: Boolean, width: Float) = LineLayer(id, "hoogtelijnen").apply {
        setFilter(eq(get("dik"), literal(main)))
        setProperties(lineColor(Color.parseColor("#C58F5C")), lineWidth(width), lineOpacity(if (main) 0.85f else 0.6f), lineJoin(Property.LINE_JOIN_ROUND))
    }
    for (l in listOf(contour("hoogtelijn", false, 0.6f), contour("hoogtelijn-dik", true, 1.1f))) if (firstLine != null) s.addLayerBelow(l, firstLine) else s.addLayer(l)
    s.addLayer(SymbolLayer("hoogtelijn-tekst", "hoogtelijnen").apply {
        minZoom = 13f
        setFilter(eq(get("dik"), literal(true)))
        setProperties(
            textField(get("hoogte")), textFont(arrayOf("Noto Sans Regular")), textSize(10f), textColor(Color.parseColor("#8A5526")), textHaloColor(Color.WHITE), textHaloWidth(1.2f),
            symbolPlacement(Property.SYMBOL_PLACEMENT_LINE), symbolSpacing(300f),
        )
    })
}
