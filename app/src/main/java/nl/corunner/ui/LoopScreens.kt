package nl.corunner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.material3.Text
import app.haaik.core.Fmt
import app.haaik.core.Route
import nl.corunner.shared.Format
import nl.corunner.corunner
import nl.corunner.data.PlanCopy
import nl.corunner.map.MapCamera
import nl.corunner.map.MapLine
import nl.corunner.map.PINK
import nl.corunner.map.PINK_DONE
import nl.corunner.map.RunMap
import nl.corunner.shared.arrow
import nl.corunner.shared.part
import nl.corunner.workout.WorkoutState
import kotlin.math.abs
import kotlin.math.roundToInt

private val Fade = Brush.verticalGradient(listOf(Color(0xE6000000), Color.Transparent))
private val FadeUp = Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000)))

/** Kies een lus die van je gsm kwam. De kroon of een tik gaat naar de volgende. */
@Composable
fun LoopsScreen(onChosen: () -> Unit) {
    val context = LocalContext.current
    val routes by context.corunner.routes.routes.collectAsStateWithLifecycle()
    var first by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        context.corunner.routes.load()
        first = PlanCopy.routeFor(context, PlanCopy.today(context).session)?.id ?: ""
    }
    val now = first
    val all = routes
    if (now == null || all == null) return
    if (all.isEmpty()) return Column(Modifier.fillMaxSize().padding(horizontal = 30.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Nog geen lussen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("Kies er een op je gsm; ze komt vanzelf hierheen, met de kaart.", Modifier.padding(top = 6.dp), color = Quiet, textAlign = TextAlign.Center, fontSize = 14.sp)
    }
    // Wat al gekozen is eerst, en als laatste de keuze om zonder lus te lopen.
    val list: List<Route?> = remember(all, now) { all.sortedByDescending { it.id == now } + if (now.isNotEmpty()) listOf(null) else emptyList() }
    var at by remember { mutableIntStateOf(0) }
    var crown by remember { mutableFloatStateOf(0f) }
    fun go(d: Int) {
        at = (at + d).mod(list.size)
    }
    val r = list[at.coerceIn(list.indices)]
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black).requestFocusOnHierarchyActive().onRotaryScrollEvent {
            crown += it.verticalScrollPixels
            if (abs(crown) > 60) {
                go(if (crown > 0) 1 else -1)
                crown = 0f
            }
            true
        }.focusable(),
    ) {
        val px = constraints.maxWidth
        if (r != null) {
            val camera = remember(r.id) { MapCamera(r.line.lat[0], r.line.lon[0]).also { it.fit(r.line, (px * 0.56).toInt()) } }
            RunMap(camera, lines = remember(r.id) { listOf(MapLine(r.line, PINK, 6f, casing = true, arrows = true)) }, start = r.line.lat[0] to r.line.lon[0], crownZoom = false, online = true)
        }
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Volgende lus") { go(1) })
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Fade).padding(top = 26.dp, start = 46.dp, end = 46.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(r?.name ?: "Zonder lus", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 17.sp)
            Text(if (r == null) "gewoon lopen" else Fmt.dist(r.lengthM) + if (r.line.hasElevation) " · ${r.line.climb().first.roundToInt()} m stijgen" else "", color = Quiet, fontSize = 13.sp)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(FadeUp).padding(top = 14.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(width = 112.dp, height = 44.dp).clip(CircleShape).background(Pink).clickable(role = Role.Button) {
                PlanCopy.pick.value = r?.id.orEmpty()
                onChosen()
            }, Alignment.Center) { Text("Kies", color = OnPink, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
            Text("${at + 1} van ${list.size}", Modifier.padding(top = 3.dp), color = Quiet, fontSize = 12.sp)
        }
    }
}

/** De kaart tijdens het lopen, met je looprichting naar boven. */
@Composable
fun MapPage(state: WorkoutState, left: String?) {
    val route = state.route ?: return
    val camera = remember(route.id) { MapCamera(route.line.lat[0], route.line.lon[0], 16.2) }
    val at = state.position
    LaunchedEffect(at) { at?.let { camera.move(it.first, it.second) } }
    // Om de twintig meter bijwerken volstaat, en spaart batterij.
    val nav by remember(state.nav) { derivedStateOf { state.nav } }
    val step = ((nav?.progressM ?: 0.0) / 20).toInt()
    val lines = remember(route.id, step) {
        val done = (step * 20.0).coerceIn(0.0, route.lengthM)
        listOfNotNull(
            if (done > 20) MapLine(route.line.part(0.0, done), PINK_DONE, 6f, casing = true) else null,
            MapLine(route.line.part(done, route.lengthM), PINK, 7f, casing = true, arrows = true),
        )
    }
    Box(Modifier.fillMaxSize()) {
        RunMap(camera, lines = lines, position = at, start = route.line.lat[0] to route.line.lon[0], heading = state.heading)
        val n = nav
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(FadeUp).padding(top = 22.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val cue = n?.nextCue
            when {
                at == null -> Text("Gps zoeken…", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                n == null || !n.joined -> Text("${Fmt.dist(n?.offsetM ?: 0.0)} naar je lus", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                n.offRoute -> Text("${Fmt.dist(n.offsetM)} van je lus", color = SoftPink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                cue != null -> {
                    Text("${cue.arrow} ${Fmt.dist(n.toCueM)}", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text(cue.text, color = Quiet, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                else -> Text("Nog ${Fmt.dist(n.remainingM)}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            val pace = state.currentPaceSecPerKm?.let { "${Format.pace(it)} /km" }
            listOfNotNull(pace, left).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), color = SoftPink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1) }
        }
    }
}
