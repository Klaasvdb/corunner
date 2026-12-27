package nl.corunner.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import nl.corunner.data.AppSettings
import nl.corunner.data.PlanCopy
import nl.corunner.plan.Session
import nl.corunner.service.WorkoutService
import nl.corunner.shared.Format
import nl.corunner.workout.WorkoutSession

private val requiredPermissions = buildList {
    add(Manifest.permission.ACTIVITY_RECOGNITION)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(WorkoutService.heartRatePermission)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@Composable
fun HomeScreen(settings: AppSettings, navigate: (String) -> Unit) {
    val context = LocalContext.current
    val state by WorkoutSession.state.collectAsStateWithLifecycle()
    var intervals by rememberSaveable { mutableStateOf(false) }
    var session by rememberSaveable { mutableStateOf<String?>(null) }
    val copy by PlanCopy.plan.collectAsStateWithLifecycle()
    // Ook opnieuw kijken na een training: dan is die van vandaag gelopen.
    val today by produceState<Session?>(null, copy, state.status) { value = PlanCopy.today(context) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    // Stappen zijn verplicht; zonder gps of hartslag kan je ook lopen.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        if (ok) {
            error = null
            WorkoutService.prepare(context, intervals, session)
            navigate(Routes.PREPARE)
        } else {
            error = "Toestemming voor 'Fysieke activiteit' is nodig"
        }
    }

    fun begin(withIntervals: Boolean, planned: String? = null) {
        session = planned
        intervals = withIntervals
        launcher.launch(requiredPermissions)
    }

    ListScreen {
        header("Corunner")
        if (state.isRunning) {
            item { WideButton("Terug naar training", colors = ButtonDefaults.buttonColors(containerColor = RunColor)) { navigate(Routes.WORKOUT) } }
        } else {
            today?.let { s ->
                item {
                    WideButton(
                        "Vandaag: ${s.kind.label.lowercase()}", "${Format.km(s.distanceM.toDouble())} km" + s.hrHigh?.let { " · onder $it bpm" }.orEmpty(),
                        ButtonDefaults.buttonColors(containerColor = GoodColor, contentColor = Color.Black, secondaryContentColor = Color.Black),
                    ) { begin(false, s.id) }
                }
            }
            item {
                WideButton(
                    "Vrij lopen",
                    if (settings.metronomeEnabled) "Metronoom ${settings.bpm}" else "Zonder schema",
                    ButtonDefaults.buttonColors(containerColor = RunColor),
                ) { begin(false) }
            }
            item {
                WideButton(
                    "Intervallen",
                    "${Format.seconds(settings.runSec)} / ${Format.seconds(settings.walkSec)} ×${settings.repeats}",
                    ButtonDefaults.buttonColors(),
                ) { begin(true) }
            }
        }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) } }
        item { WideButton("Eigen intervallen", "Totaal ${Format.seconds(settings.intervalPlan.totalSec)}") { navigate(Routes.INTERVALS) } }
        item {
            WideButton("Metronoom", "${settings.bpm} BPM · ${if (settings.metronomeEnabled) "aan" else "uit"}") { navigate(Routes.METRONOME) }
        }
        item { WideButton("Muziek", "Spotify bedienen") { navigate(Routes.MUSIC) } }
        item { WideButton("Geschiedenis") { navigate(Routes.HISTORY) } }
        item { WideButton("Instellingen") { navigate(Routes.SETTINGS) } }
    }
}
