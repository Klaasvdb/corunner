package nl.corunner.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.corunner.shared.Format
import nl.corunner.shared.PaceTrack
import nl.corunner.shared.RouteGeometry
import nl.corunner.shared.WorkoutSummary
import nl.corunner.shared.WorldPoint
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.floor
import kotlin.math.min

/** Van traag naar snel. Op een donkere kaart is licht het opvallendst, dus snel is licht. */
private val PACE_COLORS = listOf(Color(0xFF8A3A60), Color(0xFFC24C85), Color(0xFFFF5FA2), Color(0xFFFF9CC6), Color(0xFFFFD9E9))

/** Speelt de gelopen route af op een kaart van OpenStreetMap, gekleurd naar je tempo; zonder internet enkel de lijn. */
@Composable
fun RouteReplay(w: WorkoutSummary, modifier: Modifier = Modifier, durationMs: Int = 8000) {
    val geometry = remember(w) { RouteGeometry(w.route) }
    val pace = remember(geometry) { PaceTrack.of(w, geometry.points) }
    if (!geometry.isDrawable) {
        Box(modifier.background(Color(0xFF1A1A1A)), contentAlignment = Alignment.Center) { Text("Geen GPS-route", color = Color.Gray) }
        return
    }
    val context = LocalContext.current
    // Tot 1,2: na de aankomst blijft het beeld even staan.
    val animated by rememberInfiniteTransition(label = "replay").animateFloat(
        0f, 1.2f, infiniteRepeatable(tween(durationMs, easing = LinearEasing), RepeatMode.Restart), label = "progress",
    )
    BoxWithConstraints(modifier.background(Color(0xFF111111))) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val zoom = remember(geometry, width, height) { geometry.fitZoom(min(width, height).toDouble()) }
        val origin = remember(geometry, zoom, width, height) {
            geometry.center(zoom).let { WorldPoint(it.x - width / 2.0, it.y - height / 2.0) }
        }
        fun toScreen(latLon: DoubleArray) =
            RouteGeometry.project(latLon, zoom).let { Offset((it.x - origin.x).toFloat(), (it.y - origin.y).toFloat()) }

        val line = remember(geometry, origin) { geometry.points.map(::toScreen) }
        fun path(points: List<Offset>) = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        val whole = remember(line) { path(line) }
        // Een keer vooraf: elk beeld tekent enkel de stukken die al gelopen zijn.
        val parts = remember(line, pace) { pace?.parts?.map { (step, a, b) -> Triple(PACE_COLORS[step], a..b, path(line.subList(a, b + 1))) } }
        val tiles = remember(origin) { mutableStateMapOf<Pair<Int, Int>, ImageBitmap>() }
        LaunchedEffect(origin) {
            val size = RouteGeometry.TILE_SIZE
            for (x in floor(origin.x / size).toInt()..floor((origin.x + width) / size).toInt()) {
                for (y in floor(origin.y / size).toInt()..floor((origin.y + height) / size).toInt()) {
                    MapTiles.load(context, zoom, x, y)?.let { tiles[x to y] = it }
                }
            }
        }

        val fraction = animated.coerceAtMost(1f).toDouble()
        Canvas(Modifier.fillMaxSize()) {
            tiles.forEach { (tile, image) ->
                val left = tile.first * RouteGeometry.TILE_SIZE - origin.x
                val top = tile.second * RouteGeometry.TILE_SIZE - origin.y
                drawImage(image, Offset(left.toFloat(), top.toFloat()))
            }
            if (tiles.isNotEmpty()) drawRect(Color.Black.copy(alpha = 0.45f))

            val (latLon, index) = geometry.positionAt(fraction)
            val runner = toScreen(latLon)
            val stroke = 3.dp.toPx()
            fun style(w: Float) = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(whole, Color.White.copy(alpha = 0.35f), style = style(stroke))
            if (parts == null) drawPath(path(line.take(index + 1) + runner), Pink, style = style(stroke * 1.5f))
            else for ((color, at, p) in parts) {
                if (at.first > index) break
                drawPath(if (at.last <= index) p else path(line.subList(at.first, index + 1) + runner), color, style = style(stroke * 1.5f))
            }
            drawCircle(GoodColor, 4.dp.toPx(), line.first())
            drawCircle(BadColor, 4.dp.toPx(), line.last())
            drawCircle(Pink.copy(alpha = 0.3f), 12.dp.toPx(), runner)
            drawCircle(Pink, 7.dp.toPx(), runner)
            drawCircle(Color.White, 3.5.dp.toPx(), runner)
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${Format.km(geometry.totalM * fraction)} km", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (pace != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Format.pace(pace.slow) + " ", fontSize = 11.sp)
                PACE_COLORS.forEach { Box(Modifier.size(9.dp, 5.dp).background(it)) }
                Text(" " + Format.pace(pace.fast), fontSize = 11.sp)
            }
            if (tiles.isNotEmpty()) Text("© OpenStreetMap", color = Color.LightGray, fontSize = 8.sp)
        }
    }
}

/** Kaarttegels van OpenStreetMap, bewaard in de cache van de app. */
private object MapTiles {
    suspend fun load(context: Context, zoom: Int, x: Int, y: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val count = 1 shl zoom
        if (y !in 0 until count) return@withContext null
        val column = Math.floorMod(x, count)
        val file = File(context.cacheDir, "tiles/$zoom/$column/$y.png")
        if (!file.exists() && !download("https://tile.openstreetmap.org/$zoom/$column/$y.png", file)) return@withContext null
        BitmapFactory.decodeFile(file.path)?.asImageBitmap() ?: run {
            file.delete()
            null
        }
    }

    private fun download(url: String, file: File): Boolean {
        val connection = URL(url).openConnection() as HttpURLConnection
        val part = File(file.path + ".deel")
        return try {
            connection.setRequestProperty("User-Agent", "Corunner/0.2 (personal Wear OS running app)")
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            if (connection.responseCode != 200) return false
            file.parentFile?.mkdirs()
            connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
            part.renameTo(file)
        } catch (e: IOException) {
            part.delete()
            false
        } finally {
            connection.disconnect()
        }
    }
}
