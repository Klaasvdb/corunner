package nl.corunner.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import nl.corunner.data.AppSettings
import nl.corunner.service.WorkoutService
import nl.corunner.shared.Format
import nl.corunner.shared.HeartRateZones
import nl.corunner.shared.PhaseType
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
            Text(planned?.kind?.label ?: if (state.intervals) "Intervallen" else "Vrij lopen", style = MaterialTheme.typography.titleMedium)
            if (planned != null) {
                val run = planned.phases.firstOrNull { it.type == PhaseType.RUN }
                Text(
                    if (run != null) "${state.rounds} × ${Format.seconds(run.durationSec)}" + run.paceSec?.let { " aan ${Format.pace(it.toDouble())} /km" }.orEmpty()
                    else "${Format.km(planned.distanceM.toDouble())} km" + planned.hrHigh?.let { ", onder $it bpm" }.orEmpty(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (state.intervals) {
                Text(
                    "${Format.seconds(settings.runSec)} lopen / ${Format.seconds(settings.walkSec)} wandelen ×${settings.repeats}",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(4.dp))
            StatusRow(
                "GPS", state.gps.label,
                when (state.gps) {
                    GpsStatus.OK -> GoodColor
                    GpsStatus.SEARCHING, GpsStatus.UNKNOWN -> WarmupColor
                    else -> BadColor
                },
            )
            val hr = state.heartRate
            StatusRow(
                "Hartslag",
                if (hr != null) "$hr bpm" else if (state.hrAvailable) "ok" else "zoeken…",
                if (hr != null || state.hrAvailable) GoodColor else WarmupColor,
            )
            if (state.metronomeOn) StatusRow("Metronoom", "${state.bpm} BPM", RunColor)
            state.error?.let { ErrorText(it) }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    if (!started) {
                        started = true
                        WorkoutService.start(context)
                        onStart()
                    }
                },
                modifier = Modifier.fillMaxWidth(0.8f),
                colors = ButtonDefaults.buttonColors(containerColor = RunColor),
            ) { CenteredLabel("Start") }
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

/** De training: bediening ← hoofdscherm → hartslag → cijfers → muziek. */
@Composable
fun WorkoutScreen(settings: AppSettings, isAmbient: Boolean, onEnded: () -> Unit) {
    val state by WorkoutSession.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isAmbient) {
        while (true) {
            now = System.currentTimeMillis()
            delay(if (isAmbient) 10_000 else 200)
        }
    }
    LaunchedEffect(state.status) { if (state.status == SessionStatus.ENDED) onEnded() }

    val pager = rememberPagerState(initialPage = 1) { 5 }
    if (isAmbient) {
        AmbientWorkout(state, now)
        return
    }
    ScreenScaffold {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                when (page) {
                    0 -> ControlsPage(state)
                    1 -> MainPage(state, now, settings)
                    2 -> HeartRatePage(state, settings)
                    3 -> StatsPage(state, now)
                    else -> MusicPage()
                }
            }
            HorizontalPageIndicator(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun MainPage(state: WorkoutState, now: Long, settings: AppSettings) {
    val pos = state.interval
    val paused = state.status == SessionStatus.PAUSED
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (pos != null) {
            CircularProgressIndicator(
                progress = { pos.progress },
                modifier = Modifier.fillMaxSize().padding(2.dp),
                colors = ProgressIndicatorDefaults.colors(indicatorColor = pos.phase.type.color),
                strokeWidth = 6.dp,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (pos != null) {
                val color = pos.phase.type.color
                Text(if (paused) "GEPAUZEERD" else pos.phase.type.label.uppercase(), color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(Format.seconds(pos.remainingSec), color = color, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                if (pos.phase.round > 0) {
                    Text("Ronde ${pos.phase.round}/${state.rounds}" + pos.phase.paceSec?.let { " · doel ${Format.pace(it.toDouble())}" }.orEmpty(), style = MaterialTheme.typography.bodySmall)
                }
            } else if (state.intervalsFinished) {
                Text("Schema klaar ✓", color = GoodColor)
            }
            state.planned?.takeIf { it.phases.isEmpty() }?.let {
                Text("${it.kind.label} · ${Format.km(it.distanceM.toDouble())} km", color = if (state.distanceM >= it.distanceM) GoodColor else Color.LightGray, style = MaterialTheme.typography.bodySmall)
            }
            if (paused && pos == null) Text("GEPAUZEERD", color = WarmupColor, fontWeight = FontWeight.Bold)
            state.error?.let { ErrorText(it) }
            Text(Format.duration(state.activeMs(now)), fontSize = if (pos != null) 20.sp else 36.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Metric(Format.km(state.distanceM), "km")
                Metric(Format.pace(state.currentPaceSecPerKm), "/km")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val hr = state.heartRate
                Metric(hr.orDash(), "bpm", if (hr != null) zoneColor(HeartRateZones.zoneFor(hr, settings.maxHr)) else Color.White)
                Metric(state.cadence.orDash(), "spm")
            }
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
            Metric(state.altitudeM?.toInt().orDash(), "m hoogte", size = 18.sp)
        }
        state.laps.lastOrNull()?.let {
            Text(
                "Ronde ${it.number}: ${Format.duration(it.durationMs)} · ${Format.km(it.distanceM)} km",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ControlsPage(state: WorkoutState) {
    val context = LocalContext.current
    var confirmStop by remember { mutableStateOf(false) }
    val paused = state.status == SessionStatus.PAUSED
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (confirmStop) {
            Text("Training beëindigen?", textAlign = TextAlign.Center)
            Button(
                onClick = { WorkoutService.end(context) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.status != SessionStatus.ENDING,
                colors = ButtonDefaults.buttonColors(containerColor = BadColor),
            ) { CenteredLabel("Ja, stoppen") }
            FilledTonalButton({ confirmStop = false }, Modifier.fillMaxWidth()) { CenteredLabel("Nee, doorgaan") }
            return@Column
        }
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
                colors = if (state.metronomeOn) ButtonDefaults.buttonColors(containerColor = RunColor) else ButtonDefaults.filledTonalButtonColors(),
                label = { Text("${state.bpm}", fontWeight = FontWeight.Bold) },
            )
            FilledTonalIconButton({ WorkoutService.setBpm(context, state.bpm + 1) }, Modifier.size(44.dp)) { Text("+", fontSize = 20.sp) }
        }
        Button(
            onClick = { confirmStop = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = StopColor, contentColor = Color.White),
        ) { CenteredLabel("■ Stop") }
    }
}

/** Zuinig scherm als het horloge in ruststand gaat: zwart, zonder seconden. */
@Composable
private fun AmbientWorkout(state: WorkoutState, now: Long) {
    Column(
        Modifier.fillMaxSize().background(Color.Black),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        state.interval?.let {
            Text("${it.phase.type.label} · nog ${Format.seconds(it.remainingSec)}", color = Color.LightGray)
        }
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
