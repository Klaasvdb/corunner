package nl.corunner.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withClip
import app.haaik.core.Bounds
import app.haaik.core.Contour
import app.haaik.core.Contours
import app.haaik.core.HeightGrid
import app.haaik.core.Kind
import app.haaik.core.MapFeature
import app.haaik.core.Mercator
import app.haaik.core.TilePlan
import app.haaik.core.Way
import app.haaik.data.MapStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow

/** Uit Haaik 1.4.0, met rustiger paden zodat je roze lus eruit springt. Kleuren van de kaart. De donkere stijl houdt het gros van het oled-scherm zwart, en dus uit. */
class MapStyle(
    val background: Int, val grass: Int, val sand: Int, val residential: Int, val wood: Int, val wetland: Int, val water: Int, val building: Int,
    val rail: Int, val motorway: Int, val major: Int, val minor: Int, val track: Int, val path: Int, val steps: Int, val text: Int, val halo: Int, val contour: Int,
) {
    companion object {
        val DARK = MapStyle(
            background = 0xFF000000.toInt(), grass = 0xFF0A1508.toInt(), sand = 0xFF1C1808.toInt(), residential = 0xFF0E0E10.toInt(), wood = 0xFF0C2614.toInt(),
            wetland = 0xFF0A1E1C.toInt(), water = 0xFF123A5C.toInt(), building = 0xFF242428.toInt(), rail = 0xFF5A4A5A.toInt(), motorway = 0xFF7A5A35.toInt(),
            major = 0xFF77777C.toInt(), minor = 0xFF4C4C52.toInt(), track = 0xFF8C7652.toInt(), path = 0xFF9A8866.toInt(), steps = 0xFF9A6A60.toInt(),
            text = 0xFFE8E8E8.toInt(), halo = 0xFF000000.toInt(), contour = 0xFF503A28.toInt(),
        )
        val LIGHT = MapStyle(
            background = 0xFFF6F3EA.toInt(), grass = 0xFFDDEBC8.toInt(), sand = 0xFFF2E6BF.toInt(), residential = 0xFFE9E5DF.toInt(), wood = 0xFFB4D8A4.toInt(),
            wetland = 0xFFCBE3DC.toInt(), water = 0xFF8FC3E8.toInt(), building = 0xFFCDC4BA.toInt(), rail = 0xFF8A8A8A.toInt(), motorway = 0xFFE09A4A.toInt(),
            major = 0xFFD9B05C.toInt(), minor = 0xFFFFFFFF.toInt(), track = 0xFF2B2B2B.toInt(), path = 0xFF2B2B2B.toInt(), steps = 0xFFC02828.toInt(),
            text = 0xFF1A1A1A.toInt(), halo = 0xFFFFFFFF.toInt(), contour = 0xFFC79A6B.toInt(),
        )
    }
}

/** Tekst of teken, met de plaats in het beeld. Staat los van het beeld zodat ze rechtop blijft als de kaart draait. */
class MapLabel(val x: Float, val y: Float, val text: String, val kind: Kind, val size: Float)

/** Een getekend stuk kaart rond een middelpunt, groter dan het scherm zodat schuiven meestal niets kost. */
class MapFrame(val bitmap: Bitmap, val lat: Double, val lon: Double, val zoom: Double, val labels: List<MapLabel>, val missing: Int, val light: Boolean)

class TileRenderer(private val store: MapStore) {
    suspend fun render(lat: Double, lon: Double, zoom: Double, size: Int, light: Boolean, online: Boolean): MapFrame = withContext(Dispatchers.Default) {
        val z = when {
            zoom >= 14.0 -> 14
            zoom >= 11.8 -> 12
            else -> 10
        }
        val style = if (light) MapStyle.LIGHT else MapStyle.DARK
        val tilePx = 256 * 2.0.pow(zoom - z)
        val left = Mercator.x(lon, zoom) - size / 2.0
        val top = Mercator.y(lat, zoom) - size / 2.0
        val count = 1 shl z
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(style.background)
        val labels = ArrayList<MapLabel>()
        var missing = 0
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Per laag over alle tegels heen, zodat een weg nooit onder het bos van de buurtegel verdwijnt.
        class Placed(val x: Float, val y: Float, val scale: Float, val byKind: Map<Kind, List<MapFeature>>)
        val placed = ArrayList<Placed>()
        for (tx in floor(left / tilePx).toInt()..floor((left + size) / tilePx).toInt()) {
            for (ty in floor(top / tilePx).toInt()..floor((top + size) / tilePx).toInt()) {
                if (ty !in 0 until count) continue
                coroutineContext.ensureActive()
                val t = store.tile(TilePlan.key(z, Math.floorMod(tx, count), ty), online)
                if (t == null) {
                    missing++
                    continue
                }
                placed.add(Placed((tx * tilePx - left).toFloat(), (ty * tilePx - top).toFloat(), (tilePx / t.extent).toFloat(), t.features.groupBy { it.kind }))
            }
        }
        // De kaart zelf kent paden pas van dichtbij. Uitgezoomd halen we ze uit de fijne tegels die al op het horloge staan.
        val fine = ArrayList<Placed>()
        if (z < 14 && zoom >= 12.2) {
            val px = 256 * 2.0.pow(zoom - 14)
            for (tx in floor(left / px).toInt()..floor((left + size) / px).toInt()) for (ty in floor(top / px).toInt()..floor((top + size) / px).toInt()) {
                if (ty !in 0 until (1 shl 14)) continue
                coroutineContext.ensureActive()
                val t = store.ways(TilePlan.key(14, Math.floorMod(tx, 1 shl 14), ty), false) ?: continue
                fine.add(Placed((tx * px - left).toFloat(), (ty * px - top).toFloat(), (px / t.extent).toFloat(), t.features.filter { it.detail != Way.SIDE || zoom >= 13.3 }.groupBy { it.kind }))
            }
        }
        val lines = if (zoom >= 12.5) contours(left, top, size, zoom, online) else emptyList()
        for (kind in Kind.entries) {
            // Hoogtelijnen liggen op bos en water, maar onder gebouwen en wegen.
            if (kind == Kind.BUILDING) draw(canvas, lines, left, top, size, zoom, style, labels)
            if (!setup(paint, kind, style, zoom)) continue
            coroutineContext.ensureActive()
            for (p in if (kind == Kind.TRACK || kind == Kind.PATH || kind == Kind.STEPS) placed + fine else placed) {
                val features = p.byKind[kind] ?: continue
                canvas.save()
                // Tegels hebben een rand die overlapt; afsnijden voorkomt dubbele randen van vlakken.
                if (paint.style == Paint.Style.FILL) canvas.clipRect(p.x, p.y, p.x + tilePx.toFloat(), p.y + tilePx.toFloat())
                val path = Path()
                path.fillType = Path.FillType.EVEN_ODD
                for (f in features) {
                    if (paint.style == Paint.Style.FILL) path.rewind()
                    for (part in f.parts) {
                        path.moveTo(p.x + part[0] * p.scale, p.y + part[1] * p.scale)
                        var i = 2
                        while (i < part.size) {
                            path.lineTo(p.x + part[i] * p.scale, p.y + part[i + 1] * p.scale)
                            i += 2
                        }
                    }
                    if (paint.style == Paint.Style.FILL) canvas.drawPath(path, paint)
                }
                if (paint.style == Paint.Style.STROKE) canvas.drawPath(path, paint)
                canvas.restore()
            }
        }
        if (zoom >= 13.5) for (p in placed) canvas.withClip(p.x, p.y, p.x + tilePx.toFloat(), p.y + tilePx.toFloat()) { forbidden(this, paint, p.byKind[Kind.FORBIDDEN].orEmpty(), p.x, p.y, p.scale, zoom) }
        for (p in placed) labels(p.byKind, p.x, p.y, p.scale, zoom, size, labels)
        MapFrame(bitmap, lat, lon, zoom, place(labels), missing, light)
    }

    private suspend fun contours(left: Double, top: Double, size: Int, zoom: Double, online: Boolean): List<Contour> {
        val b = Bounds(Mercator.lat(top + size, zoom), Mercator.lon(left, zoom), Mercator.lat(top, zoom), Mercator.lon(left + size, zoom))
        return Contours.trace(store.heights(b, online) ?: return emptyList(), zoom)
    }

    private fun draw(canvas: Canvas, lines: List<Contour>, left: Double, top: Double, size: Int, zoom: Double, style: MapStyle, labels: MutableList<MapLabel>) {
        val scale = 2.0.pow(zoom - HeightGrid.Z)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            color = style.contour
        }
        for (main in listOf(false, true)) {
            val path = Path()
            for (c in lines) if (c.main == main) {
                val p = c.points
                for (i in p.indices step 2) {
                    val x = (p[i] * scale - left).toFloat()
                    val y = (p[i + 1] * scale - top).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                // Het getal staat op een punt van de lijn dat in beeld ligt, bij lange lijnen meermaals.
                if (main && zoom >= 14) for (i in p.size / 4 / 2 * 2 until p.size step 120) {
                    val x = (p[i] * scale - left).toFloat()
                    val y = (p[i + 1] * scale - top).toFloat()
                    if (x in 0f..size.toFloat() && y in 0f..size.toFloat()) labels.add(MapLabel(x, y, "${c.level}", Kind.HEIGHT, 15f))
                }
            }
            paint.strokeWidth = if (main) 2.4f else 1.2f
            canvas.drawPath(path, paint)
        }
    }

    /** Rode lijn met verbodsborden over wegen waar je te voet niet mag komen. */
    private fun forbidden(c: Canvas, p: Paint, ways: List<MapFeature>, x: Float, y: Float, scale: Float, zoom: Double) {
        p.pathEffect = null
        val r = if (zoom >= 15) 8f else 6f
        val signs = ArrayList<Float>()
        for (f in ways) for (part in f.parts) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.5f
            p.color = FORBIDDEN_RED
            var ax = x + part[0] * scale
            var ay = y + part[1] * scale
            var left = SIGN_EVERY / 2
            var length = 0f
            var i = 2
            while (i < part.size) {
                val bx = x + part[i] * scale
                val by = y + part[i + 1] * scale
                c.drawLine(ax, ay, bx, by, p)
                val d = hypot(bx - ax, by - ay)
                length += d
                var at = left
                while (at <= d) {
                    signs.add(ax + (bx - ax) * at / d)
                    signs.add(ay + (by - ay) * at / d)
                    at += SIGN_EVERY
                }
                left = at - d
                ax = bx
                ay = by
                i += 2
            }
            // Ook een kort stukje krijgt één bord.
            if (length in 14f..SIGN_EVERY / 2) {
                val m = part.size / 4 * 2
                signs.add(x + part[m] * scale)
                signs.add(y + part[m + 1] * scale)
            }
        }
        // Ver uitgezoomd volstaat de rode lijn: borden bij elke oprit maken de kaart onleesbaar.
        if (zoom < 14.5) return
        p.style = Paint.Style.FILL
        for (i in signs.indices step 2) {
            p.color = 0xFFFFFFFF.toInt()
            c.drawCircle(signs[i], signs[i + 1], r + 1.5f, p)
            p.color = FORBIDDEN_RED
            c.drawCircle(signs[i], signs[i + 1], r, p)
            p.color = 0xFFFFFFFF.toInt()
            c.drawRect(signs[i] - r * 0.6f, signs[i + 1] - r * 0.2f, signs[i] + r * 0.6f, signs[i + 1] + r * 0.2f, p)
        }
    }

    private companion object {
        const val SIGN_EVERY = 90f
        const val FORBIDDEN_RED = 0xFFE02B2B.toInt()
    }

    /** False als deze laag op dit zoomniveau niet getekend wordt. */
    private fun setup(p: Paint, kind: Kind, s: MapStyle, zoom: Double): Boolean {
        p.pathEffect = null
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        fun fill(color: Int): Boolean {
            p.style = Paint.Style.FILL
            p.color = color
            return true
        }
        // Breedtes groeien mee met de zoom, maar blijven op een klein scherm altijd zichtbaar.
        val grow = 1.45.pow(zoom - 16).coerceIn(0.35, 3.0).toFloat()
        fun line(color: Int, width: Float, min: Float = 1f, dash: FloatArray? = null): Boolean {
            p.style = Paint.Style.STROKE
            p.color = color
            p.strokeWidth = (width * grow).coerceAtLeast(min)
            if (dash != null) {
                p.pathEffect = DashPathEffect(FloatArray(dash.size) { dash[it] * p.strokeWidth }, 0f)
                p.strokeCap = Paint.Cap.BUTT
            }
            return true
        }
        return when (kind) {
            Kind.GRASS -> fill(s.grass)
            Kind.SAND -> fill(s.sand)
            Kind.RESIDENTIAL -> fill(s.residential)
            Kind.WOOD -> fill(s.wood)
            Kind.WETLAND -> fill(s.wetland)
            Kind.WATER -> fill(s.water)
            Kind.BUILDING -> zoom >= 15 && fill(s.building)
            Kind.STREAM -> line(s.water, 2.5f, 1.2f)
            Kind.RIVER -> line(s.water, 6f, 2f)
            Kind.RAIL -> line(s.rail, 2.5f, 1f, floatArrayOf(4f, 2f))
            Kind.MOTORWAY -> line(s.motorway, 9f, 2.5f)
            Kind.MAJOR -> line(s.major, 7f, 2f)
            Kind.MINOR -> line(s.minor, 5f, 1.2f)
            Kind.TRACK -> line(s.track, 3.2f, 1.5f, floatArrayOf(4f, 1.4f))
            Kind.PATH -> line(s.path, 3f, 1.5f, floatArrayOf(2.2f, 1.2f))
            Kind.STEPS -> line(s.steps, 5f, 2f, floatArrayOf(0.5f, 0.5f))
            else -> false
        }
    }

    private fun labels(kinds: Map<Kind, List<MapFeature>>, x: Float, y: Float, scale: Float, zoom: Double, size: Int, out: MutableList<MapLabel>) {
        fun add(f: MapFeature, px: Int, py: Int, text: String, textSize: Float) {
            val lx = x + px * scale
            val ly = y + py * scale
            if (lx in 0f..size.toFloat() && ly in 0f..size.toFloat()) out.add(MapLabel(lx, ly, text, f.kind, textSize))
        }
        for (f in kinds[Kind.PLACE].orEmpty()) {
            val (min, textSize) = when (f.detail) {
                "city" -> 8.0 to 30f
                "town" -> 10.0 to 27f
                "village" -> 11.5 to 24f
                "suburb", "quarter" -> 13.0 to 21f
                else -> 14.0 to 19f
            }
            if (zoom >= min) add(f, f.parts[0][0], f.parts[0][1], f.label!!, textSize)
        }
        if (zoom >= 11) for (f in kinds[Kind.PEAK].orEmpty()) add(f, f.parts[0][0], f.parts[0][1], "▲ ${f.label}", 19f)
        // Parkeerplaatsen en haltes zijn er veel: enkel van dichtbij.
        if (zoom >= 15.5) for (f in kinds[Kind.POI].orEmpty()) if ((zoom >= 17 || f.detail !in setOf("P", "b"))) add(f, f.parts[0][0], f.parts[0][1], f.detail!!, 18f)
        if (zoom >= 16) for (f in kinds[Kind.ROAD_NAME].orEmpty()) {
            val line = f.parts.maxBy { it.size }
            val mid = line.size / 4 * 2
            add(f, line[mid], line[mid + 1], f.label!!, 17f)
        }
    }

    /** Laat labels weg die over een belangrijker label zouden vallen. */
    private fun place(all: List<MapLabel>): List<MapLabel> {
        val out = ArrayList<MapLabel>()
        val order = listOf(Kind.PLACE, Kind.PEAK, Kind.POI, Kind.ROAD_NAME, Kind.HEIGHT)
        for (l in all.sortedWith(compareBy({ order.indexOf(it.kind) }, { -it.size }))) {
            if (out.size >= 45) break
            val r = if (l.kind == Kind.POI) 18f else l.text.length * l.size * 0.28f
            // Cirkels in plaats van rechthoeken: dat blijft kloppen als de kaart draait.
            val free = out.none { o ->
                val or = if (o.kind == Kind.POI) 18f else o.text.length * o.size * 0.28f
                hypot(o.x - l.x, o.y - l.y) < maxOf(24f, (r + or) * 0.75f) || (o.text == l.text && l.kind == Kind.ROAD_NAME && hypot(o.x - l.x, o.y - l.y) < 350)
            }
            if (free) out.add(l)
        }
        return out
    }
}
