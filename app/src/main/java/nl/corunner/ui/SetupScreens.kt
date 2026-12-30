package nl.corunner.ui

import android.os.SystemClock
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.launch
import nl.corunner.Updater
import nl.corunner.data.AppSettings
import nl.corunner.data.MetronomeOutput
import nl.corunner.data.SettingsRepository
import nl.corunner.shared.Format
import nl.corunner.shared.HeartRateZones
import nl.corunner.shared.TapTempo
import nl.corunner.workout.Haptics
import nl.corunner.workout.Metronome
import kotlin.math.abs
import kotlin.math.roundToInt

private val secondsOrNone = { sec: Int -> if (sec == 0) "Geen" else Format.seconds(sec) }

/** Getallen die je met de kroon instelt. */
enum class EditKey(
    val title: String,
    val min: Int,
    val max: Int,
    val step: Int,
    val format: (Int) -> String,
    val get: (AppSettings) -> Int,
    val set: (AppSettings, Int) -> AppSettings,
) {
    WARMUP("Warming-up", 0, 1800, 30, secondsOrNone, { it.warmupSec }, { s, v -> s.copy(warmupSec = v) }),
    RUN("Lopen", 15, 1800, 15, Format::seconds, { it.runSec }, { s, v -> s.copy(runSec = v) }),
    WALK("Wandelen", 0, 900, 15, secondsOrNone, { it.walkSec }, { s, v -> s.copy(walkSec = v) }),
    REPEATS("Herhalingen", 1, 30, 1, { "$it×" }, { it.repeats }, { s, v -> s.copy(repeats = v) }),
    COOLDOWN("Cooling-down", 0, 1800, 30, secondsOrNone, { it.cooldownSec }, { s, v -> s.copy(cooldownSec = v) }),
    BPM("Metronoom", Metronome.MIN_BPM, Metronome.MAX_BPM, 1, { "$it BPM" }, { it.bpm }, { s, v -> s.copy(bpm = v) }),
    MAX_HR("Max. hartslag", 120, 220, 1, { "$it bpm" }, { it.maxHr }, { s, v -> s.copy(maxHr = v) }),
    HR_ALERT("Alarm boven", 100, 220, 1, { "$it bpm" }, { it.hrAlertBpm }, { s, v -> s.copy(hrAlertBpm = v) }),
}

@Composable
fun IntervalSetupScreen(settings: AppSettings, onStart: () -> Unit, onEdit: (EditKey) -> Unit) {
    val plan = settings.intervalPlan
    ListScreen {
        header("Eigen intervallen")
        item { Text("Totaal ${Format.seconds(plan.totalSec)} · ${plan.phases.size} blokken", style = MaterialTheme.typography.bodySmall) }
        item { WideButton("Start", colors = ButtonDefaults.buttonColors(), onClick = onStart) }
        listOf(EditKey.WARMUP, EditKey.RUN, EditKey.WALK, EditKey.REPEATS, EditKey.COOLDOWN).forEach { key ->
            item { WideButton(key.title, key.format(key.get(settings))) { onEdit(key) } }
        }
    }
}

@Composable
fun MetronomeSetupScreen(settings: AppSettings, repo: SettingsRepository, onEdit: (EditKey) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val metronome = remember { Metronome(context, Haptics(context)) }
    var testing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { metronome.release() } }
    SideEffect {
        metronome.bpm = settings.bpm
        metronome.output = settings.metronomeOutput
    }
    fun change(block: (AppSettings) -> AppSettings) {
        scope.launch { repo.update(block) }
    }

    ListScreen {
        header("Metronoom")
        item { Toggle("Aan bij start", settings.metronomeEnabled) { on -> change { it.copy(metronomeEnabled = on) } } }
        item { WideButton("Tempo", "${settings.bpm} stappen/min") { onEdit(EditKey.BPM) } }
        item {
            WideButton("Signaal", settings.metronomeOutput.label) {
                change { it.copy(metronomeOutput = MetronomeOutput.entries[(it.metronomeOutput.ordinal + 1) % MetronomeOutput.entries.size]) }
            }
        }
        item { Toggle("Ook tijdens wandelen", settings.metronomeDuringWalk) { on -> change { it.copy(metronomeDuringWalk = on) } } }
        item {
            WideButton(if (testing) "Stop test" else "Test", colors = ButtonDefaults.buttonColors()) {
                testing = !testing
                if (testing) metronome.start(scope) else metronome.stop()
            }
        }
    }
}

@Composable
fun SettingsScreen(settings: AppSettings, repo: SettingsRepository, onEdit: (EditKey) -> Unit, onDemo: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    fun change(block: (AppSettings) -> AppSettings) {
        scope.launch { repo.update(block) }
    }

    val update by Updater.step.collectAsStateWithLifecycle()

    ListScreen {
        header("Instellingen")
        item { Text("Meldingen en stem stel je in op je gsm, bij Instellingen.", Modifier.fillMaxWidth(), color = Quiet, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
        item { Toggle("Auto-pauze", settings.autoPause, "Pauzeert als je stilstaat") { on -> change { it.copy(autoPause = on) } } }
        header("Hartslag")
        item { WideButton("Max. hartslag", "${settings.maxHr} bpm") { onEdit(EditKey.MAX_HR) } }
        item { Toggle("Vast hartslagalarm", settings.hrAlertEnabled, "Ook als je vrij loopt") { on -> change { it.copy(hrAlertEnabled = on) } } }
        item { WideButton("Alarm boven", "${settings.hrAlertBpm} bpm") { onEdit(EditKey.HR_ALERT) } }
        item {
            Text(
                (1..5).joinToString("\n") { "Z$it ${HeartRateZones.names[it - 1]}: ≥${HeartRateZones.lowerBpm(it, settings.maxHr)}" },
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        header("Testen")
        item { WideButton("Demo-training", "Nep-run met route", onClick = onDemo) }
        header("Bijwerken")
        item {
            val about = when (val u = update) {
                is Updater.Step.Available -> "Je hebt ${version}. De app sluit bij het installeren; je trainingen blijven."
                is Updater.Step.Allow -> "Sta eerst toe dat Corunner apps installeert, en kom dan terug."
                is Updater.Step.Failed -> u.why
                is Updater.Step.Newest -> "Corunner $version is de nieuwste versie."
                else -> "Corunner $version"
            }
            Text(about, Modifier.fillMaxWidth(), color = Quiet, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
        }
        item { UpdateButton(update) }
    }
}

/** Eén knop, die telkens de volgende stap doet. */
@Composable
private fun UpdateButton(step: Updater.Step) {
    val context = LocalContext.current
    when (step) {
        is Updater.Step.Busy -> WideButton(step.what) {}
        is Updater.Step.Available -> WideButton("Installeer ${step.info.name}", "${(step.info.size / 1e6).roundToInt().coerceAtLeast(1)} MB", ButtonDefaults.buttonColors()) { Updater.install(context, step.info) }
        is Updater.Step.Allow -> {
            // Terug uit de instellingen, met toestemming: meteen verder.
            LifecycleResumeEffect(step) {
                if (context.packageManager.canRequestPackageInstalls()) Updater.install(context, step.info)
                onPauseOrDispose {}
            }
            WideButton("Toestaan", colors = ButtonDefaults.buttonColors()) { Updater.allow(context) }
        }
        is Updater.Step.Confirm -> WideButton("Bevestig", "Android vraagt je akkoord", ButtonDefaults.buttonColors()) { Updater.ask(context, step.question) }
        else -> WideButton("Zoek een nieuwe versie") { Updater.check(context) }
    }
}

/** Eén getal aanpassen met de kroon of de knoppen; bij de metronoom ook door mee te tikken. */
@Composable
fun NumberEditScreen(key: EditKey, repo: SettingsRepository) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val taps = remember { TapTempo() }
    var value by remember { mutableStateOf<Int?>(null) }
    var crown by remember { mutableStateOf(0f) }

    LaunchedEffect(key) {
        value = key.get(repo.current())
        focus.requestFocus()
    }
    fun save(new: Int) {
        val v = new.coerceIn(key.min, key.max)
        if (v == value) return
        value = v
        scope.launch { repo.update { key.set(it, v) } }
    }
    fun step(direction: Int) {
        value?.let { save(it + direction * key.step) }
    }

    ScreenScaffold {
        Column(
            Modifier
                .fillMaxSize()
                .onRotaryScrollEvent {
                    crown += it.verticalScrollPixels
                    if (abs(crown) > CROWN_PX) {
                        step(if (crown > 0) 1 else -1)
                        crown = 0f
                    }
                    true
                }
                .focusRequester(focus)
                .focusable(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(key.title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(value?.let(key.format).orEmpty(), fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ step(-1) }, Modifier.size(52.dp)) { Text("−", fontSize = 24.sp) }
                if (key == EditKey.BPM) {
                    FilledIconButton({ taps.tap(SystemClock.elapsedRealtime())?.let(::save) }, Modifier.size(52.dp)) { Text("Tik", fontSize = 14.sp) }
                }
                FilledTonalIconButton({ step(1) }, Modifier.size(52.dp)) { Text("+", fontSize = 24.sp) }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (key == EditKey.BPM) "Kroon draaien of mee-tikken" else "Draai aan de kroon",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private const val CROWN_PX = 30f
