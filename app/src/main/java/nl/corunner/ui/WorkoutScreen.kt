package nl.corunner.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import nl.corunner.data.AppSettings
import nl.corunner.service.WorkoutService
import nl.corunner.shared.Format
import nl.corunner.shared.HeartRateZones
import nl.corunner.shared.PhaseType
import nl.corunner.workout.Alert
import nl.corunner.workout.AlertKind
import nl.corunner.workout.GpsStatus
import nl.corunner.workout.SessionStatus
import nl.corunner.workout.WorkoutSession
import nl.corunner.workout.WorkoutState

/** Sensoren zoeken voor de start. Terugvegen annuleert. */
@Composable
fun PrepareScreen(settings: AppSettings, onStart: () -> Unit) {
    val context = LocalContext.current
    val state by WorkoutSession.state.collectAsStateWithLifecycle()
    var started by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (!started) WorkoutService.cancel(context) } }

    ScreenScaffold {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val planned = state.planned
            Text(planned?.title ?: if (state.intervals) "Intervallen" else "Vrij lopen", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            val run = planned?.phases?.firstOrNull { it.type == PhaseType.RUN }
            val line = when {
                planned != null -> run?.paceSec?.let { "${state.rounds} × ${Format.seconds(run.durationSec)} aan ${Format.pace(it.toDouble())}" } ?: planned.hrHigh?.let { "hartslag tot $it" } ?: planned.detail
                state.intervals -> "${Format.seconds(settings.runSec)} / ${Format.seconds(settings.walkSec)} ×${settings.repeats}"
                else -> null
            }
            for (t in listOfNotNull(line, state.route?.name)) Text(t, color = Quiet, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            StatusRow(
                "Gps", state.gps.label,
                when (state.gps) {
                    GpsStatus.OK -> GoodColor
                    GpsStatus.SEARCHING, GpsStatus.UNKNOWN -> WarmupColor
                    else -> BadColor
                },
            )
            val hr = state.heartRate
            StatusRow(
                "Hartslag",
                if (hr != null) "$hr" else if (state.hrAvailable) "ok" else "zoeken…",
                if (hr != null || state.hrAvailable) GoodColor else WarmupColor,
            )
            if (state.metronomeOn) StatusRow("Metronoom", "${state.bpm}", Pink)
            state.error?.let { ErrorText(it) }
            BigButton("Start") {
                if (!started) {
                    started = true
                    WorkoutService.start(context)
                    onStart()
                }
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, color: Color) = Row(
    Modifier.padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    Spacer(Modifier.width(6.dp))
    Text("$label: $value", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ErrorText(text: String) = Text(
    text,
    color = MaterialTheme.colorScheme.error,
    textAlign = TextAlign.Center,
    style = MaterialTheme.typography.bodySmall,
)

private enum class Page { CONTROLS, MAIN, MAP, HEART, STATS, FORM, MUSIC }

/** De training: bediening ← hoofdscherm → kaart (als je een lus volgt) → hartslag → cijfers → loopstijl → muziek. */
@Composable
fun WorkoutScreen(settings: AppSettings, isAmbient: Boolean, onEnded: () -> Unit) {
    val state by WorkoutSession.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var seen by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isAmbient) {
        while (true) {
            now = System.currentTimeMillis()
            delay(if (isAmbient) 10_000 else 200)
        }
    }
    LaunchedEffect(state.status) { if (state.status == SessionStatus.ENDED) onEnded() }

    val pages = remember(state.route == null) { Page.entries.filter { it != Page.MAP || state.route != null } }
    val pager = rememberPagerState(initialPage = 1) { pages.size }
    if (isAmbient) {
        AmbientWorkout(state, now)
        return
    }
    val alert = state.alert?.takeIf { it.shows(now) && it.atMs != seen }
    ScreenScaffold {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                when (pages[page]) {
                    Page.CONTROLS -> ControlsPage(state)
                    Page.MAIN -> MainPage(state, now)
                    Page.MAP -> if (pager.currentPage == page) MapPage(state, state.left(now))
                    Page.HEART -> HeartRatePage(state, settings)
                    Page.STATS -> StatsPage(state, now)
                    Page.FORM -> FormPage(state)
                    Page.MUSIC -> MusicPage()
                }
            }
            HorizontalPageIndicator(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
            // Een bocht hoeft de kaart niet te bedekken: die toont ze zelf al.
            if (alert != null && !(alert.kind == AlertKind.TURN && pages[pager.currentPage] == Page.MAP)) AlertScreen(alert) { seen = alert.atMs }
        }
    }
}

/** Wat er nog rest van een loop op tijd of een wedstrijd; null bij vrij lopen en intervallen. */
private fun WorkoutState.left(now: Long): String? {
    val p = planned ?: return null
    if (p.phases.isNotEmpty()) return null
    if (!p.timed) return (p.distanceM - distanceM).let { if (it > 0) "nog ${Format.km(it)} km" else "afstand gehaald" }
    val sec = p.durationSec - activeMs(now) / 1000
    return if (sec > 60) "nog ${(sec + 59) / 60} min" else if (sec > 0) "nog $sec s" else if (sec > -60) "tijd zit erop" else "+${-sec / 60} min"
}

private fun WorkoutState.part(now: Long): Float? {
    interval?.let { return it.progress }
    val p = planned?.takeIf { it.phases.isEmpty() } ?: return null
    return (if (p.timed) activeMs(now) / 1000f / p.durationSec else (distanceM / p.distanceM).toFloat()).coerceIn(0f, 1f)
}

@Composable
private fun AlertScreen(a: Alert, close: () -> Unit) = Column(
    Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = "Sluit", onClick = close).padding(horizontal = 22.dp),
    Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    if (a.kind == AlertKind.HEART) Text("♥", color = SoftPink, fontSize = 40.sp)
    Text(a.title, fontWeight = FontWeight.Bold, fontSize = if (a.kind == AlertKind.TURN) 40.sp else 30.sp, textAlign = TextAlign.Center)
    Text(a.line, color = Quiet, fontSize = 17.sp, textAlign = TextAlign.Center)
    a.question?.let { Text(it, color = SoftPink, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

/** Een vaste roze ring. Zelf getekend: het kant-en-klare onderdeel herbegint zijn animatie bij elke tik en blijft dan leeg. */
@Composable
private fun Ring(part: Float) = Canvas(Modifier.fillMaxSize().padding(3.dp)) {
    val w = 6.dp.toPx()
    val box = Size(size.width - w, size.height - w)
    drawArc(Plum, 0f, 360f, false, Offset(w / 2, w / 2), box, style = Stroke(w))
    if (part > 0) drawArc(Pink, -90f, 360 * part, false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
}

@Composable
private fun MainPage(state: WorkoutState, now: Long) {
    val pos = state.interval
    val paused = state.status == SessionStatus.PAUSED
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        state.part(now)?.let { part ->
            Ring(part)
        }
        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val phase = pos?.phase
            val name = when {
                paused -> "Gepauzeerd"
                phase == null -> if (state.intervalsFinished) "Klaar ✓" else state.left(now)
                phase.type != PhaseType.RUN -> phase.type.label
                else -> "${if (state.planned?.hills == true) "Bergop" else if (state.planned?.kind?.hard == true) "Snel" else "Lopen"} · ${phase.round} van ${state.rounds}"
            }
            if (name != null) Text(name, color = SoftPink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(if (pos != null) Format.seconds(pos.remainingSec) else Format.duration(state.activeMs(now)), fontSize = if (pos == null && state.activeMs(now) >= 3_600_000) 42.sp else 52.sp, fontWeight = FontWeight.Bold, lineHeight = 54.sp)
            phase?.paceSec?.let { Text("doel ${Format.pace(it.toDouble())} per km", color = Quiet, fontSize = 15.sp) }
            state.error?.let { ErrorText(it) }
            val hr = state.heartRate
            val warn = state.planned?.hrWarn
            val heart = if (hr == null || warn == null) "bpm" else if (hr <= warn) "bpm · goed" else "bpm · te hoog"
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (pos != null) {
                    Metric(Format.pace(state.currentPaceSecPerKm), "per km", size = 25.sp)
                    Metric(hr.orDash(), "bpm", size = 25.sp)
                } else {
                    Metric(hr.orDash(), heart, size = 25.sp)
                    Metric(Format.km(state.distanceM), "km", size = 25.sp)
                }
            }
            if (pos == null) Text("${Format.pace(state.currentPaceSecPerKm)} per km", Modifier.padding(top = 6.dp), color = Quiet, fontSize = 16.sp)
            else Text("${Format.duration(state.activeMs(now))} · ${Format.km(state.distanceM)} km", Modifier.padding(top = 6.dp), color = Quiet, fontSize = 14.sp)
        }
    }
}

@Composable
private fun HeartRatePage(state: WorkoutState, settings: AppSettings) {
    val hr = state.heartRate
    val zone = hr?.let { HeartRateZones.zoneFor(it, settings.maxHr) } ?: 0
    Column(
        Modifier.fillMaxSize().padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("♥", color = zoneColor(zone), fontSize = 20.sp)
        Text(hr.orDash(), color = zoneColor(zone), fontSize = 48.sp, fontWeight = FontWeight.Bold)
        Text(
            if (zone > 0) "Zone $zone · ${HeartRateZones.names[zone - 1]}" else "Onder zone 1",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            for (z in 1..5) {
                Box(
                    Modifier
                        .width(22.dp)
                        .height(if (z == zone) 14.dp else 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(zoneColor(z).copy(alpha = if (z == zone) 1f else 0.4f)),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Metric(state.avgHr.orDash(), "gem.", size = 18.sp)
            Metric(state.maxHrSeen.orDash(), "max", size = 18.sp)
        }
    }
}

@Composable
private fun StatsPage(state: WorkoutState, now: Long) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 26.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Metric(Format.pace(state.avgPaceSecPerKm(now)), "gem. /km", size = 18.sp)
            Metric(state.avgCadence.orDash(), "gem. spm", size = 18.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Metric("${state.calories.toInt()}", "kcal", size = 18.sp)
            Metric("${state.steps}", "stappen", size = 18.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Metric("+${state.elevationGainM.toInt()}", "m stijging", size = 18.sp)
            state.descentM?.let { Metric("−${it.toInt()}", "m daling", size = 18.sp) } ?: Metric(state.altitudeM?.toInt().orDash(), "m hoogte", size = 18.sp)
        }
        state.laps.lastOrNull()?.let {
            Text(
                "Ronde ${it.number}: ${Format.duration(it.durationMs)} · ${Format.km(it.distanceM)} km",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Hoe je loopt. Wat dit horloge niet meet, staat er niet; het verschil tussen je passen komt er na enkele minuten bij. */
@Composable
private fun FormPage(state: WorkoutState) = Column(
    Modifier.fillMaxSize().padding(horizontal = 26.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text("Loopstijl", color = SoftPink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    Metric(state.cadence.orDash(), "stappen per minuut", size = 38.sp)
    val rest = listOfNotNull(
        state.stepLengthM?.let { Format.one(it * 100, 0) to "cm per stap" },
        state.imbalance?.let { "${Format.one(it)}%" to "verschil l/r" },
        state.armDeg?.let { "${Format.one(it, 0)}°" to "armzwaai" },
        state.landingG?.let { "${Format.one(it, 2)} g" to "landing" },
        // Meer past er niet op een rond scherm; na de loop staat alles in de lijst.
        state.contactMs?.let { "$it" to "ms contact" },
        state.bounceCm?.let { Format.one(it) to "cm op en neer" },
    ).take(4)
    if (rest.isEmpty()) Text("De rest komt zodra je even loopt", color = Quiet, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
    rest.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { row.forEach { (v, l) -> Metric(v, l, size = 18.sp) } }
    }
}

@Composable
private fun ControlsPage(state: WorkoutState) {
    val context = LocalContext.current
    val paused = state.status == SessionStatus.PAUSED
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { if (paused) WorkoutService.resume(context) else WorkoutService.pause(context) },
                modifier = Modifier.weight(1f),
                enabled = state.isRunning,
            ) { CenteredLabel(if (paused) "Verder" else "Pauze") }
            FilledTonalButton({ WorkoutService.lap(context) }, Modifier.weight(1f), enabled = state.isRunning) { CenteredLabel("Ronde") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ WorkoutService.setBpm(context, state.bpm - 1) }, Modifier.size(44.dp)) { Text("−", fontSize = 20.sp) }
            Button(
                onClick = { WorkoutService.toggleMetronome(context) },
                modifier = Modifier.weight(1f),
                secondaryLabel = { Text(if (state.metronomeOn) "BPM aan" else "BPM uit") },
                colors = if (state.metronomeOn) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                label = { Text("${state.bpm}", fontWeight = FontWeight.Bold) },
            )
            FilledTonalIconButton({ WorkoutService.setBpm(context, state.bpm + 1) }, Modifier.size(44.dp)) { Text("+", fontSize = 20.sp) }
        }
        SlideToStop(state.status == SessionStatus.ENDING) { WorkoutService.end(context) }
    }
}

/**
 * Stoppen vraagt een echte veeg van links naar rechts, vanaf de knop. Een regendruppel of een natte mouw stopt je loop dan niet.
 * Loslaten voor het einde: de knop springt terug.
 */
@Composable
private fun SlideToStop(ending: Boolean, stop: () -> Unit) {
    val scope = rememberCoroutineScope()
    val buzz = LocalHapticFeedback.current
    val at = remember { Animatable(0f) }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(SLIDE).clip(CircleShape).background(StopColor).semantics(mergeDescendants = true) {
            // Voor wie met een schermlezer werkt: die kan niet schuiven.
            if (!ending) onClick("Stop de training") { stop(); true }
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        val end = with(LocalDensity.current) { (maxWidth - SLIDE).toPx() }.coerceAtLeast(1f)
        val far = at.value >= end * 0.92f
        LaunchedEffect(far) { if (far) buzz.performHapticFeedback(HapticFeedbackType.LongPress) }
        Text(
            if (ending) "Stoppen…" else if (far) "Laat los" else "Schuif om\nte stoppen",
            Modifier.fillMaxWidth().padding(start = if (far || ending) 0.dp else SLIDE, end = if (far) SLIDE else 10.dp), color = Color.White, textAlign = TextAlign.Center,
            maxLines = 2, style = MaterialTheme.typography.labelMedium,
        )
        if (!ending) Box(
            Modifier.offset { IntOffset(at.value.roundToInt(), 0) }.size(SLIDE).padding(4.dp).clip(CircleShape).background(Color.White).draggable(
                rememberDraggableState { d -> scope.launch { at.snapTo((at.value + d).coerceIn(0f, end)) } },
                Orientation.Horizontal,
                onDragStopped = { if (at.value >= end * 0.92f) stop() else at.animateTo(0f) },
            ),
            contentAlignment = Alignment.Center,
        ) { Text("■", color = StopColor, fontSize = 16.sp) }
    }
}

private val SLIDE = 48.dp

/** Zuinig scherm als het horloge in ruststand gaat: zwart, zonder seconden. */
@Composable
private fun AmbientWorkout(state: WorkoutState, now: Long) {
    Column(
        Modifier.fillMaxSize().background(Color.Black),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val alert = state.alert?.takeIf { now - it.atMs < 20_000 }
        if (alert != null) {
            Text(alert.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(alert.line, color = Color.LightGray)
        } else state.interval?.let {
            Text("${it.phase.type.label} · nog ${Format.seconds(it.remainingSec)}", color = Color.LightGray)
        } ?: state.left(now)?.let { Text(it, color = Color.LightGray) }
        val minutes = state.activeMs(now) / 60_000
        Text("${minutes / 60}:${"${minutes % 60}".padStart(2, '0')}", color = Color.White, fontSize = 36.sp)
        Text("${Format.km(state.distanceM)} km", color = Color.White, fontSize = 22.sp)
        Text("${state.heartRate.orDash()} bpm", color = Color.LightGray, fontSize = 18.sp)
    }
}

private fun Int?.orDash() = this?.toString() ?: "--"

@Composable
private fun Metric(value: String, label: String, color: Color = Color.White, size: TextUnit = 22.sp) =
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontSize = size, fontWeight = FontWeight.SemiBold)
        Text(label, color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
    }
