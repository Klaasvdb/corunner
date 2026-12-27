package nl.corunner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.launch
import nl.corunner.data.AppSettings
import nl.corunner.data.SettingsRepository
import nl.corunner.data.WorkoutHistory
import nl.corunner.shared.DemoData
import nl.corunner.shared.PhaseType
import nl.corunner.workout.WorkoutSession

val RunColor = Color(0xFFFF6B35)
val WalkColor = Color(0xFF42A5F5)
val WarmupColor = Color(0xFFFFCA28)
val CooldownColor = Color(0xFF26C6DA)
val GoodColor = Color(0xFF66BB6A)
val BadColor = Color(0xFFEF5350)
val StopColor = Color(0xFF8E2A2A)
val SpotifyColor = Color(0xFF1DB954)

private val zoneColors = listOf(Color(0xFF9E9E9E), WalkColor, GoodColor, Color(0xFFFFA726), BadColor)

val PhaseType.color: Color
    get() = when (this) {
        PhaseType.WARMUP -> WarmupColor
        PhaseType.RUN -> RunColor
        PhaseType.WALK, PhaseType.JOG -> WalkColor
        PhaseType.COOLDOWN -> CooldownColor
    }

fun zoneColor(zone: Int): Color = zoneColors.getOrElse(zone - 1) { Color.Gray }

object Routes {
    const val HOME = "home"
    const val PREPARE = "prepare"
    const val WORKOUT = "workout"
    const val SUMMARY = "summary"
    const val INTERVALS = "intervals"
    const val METRONOME = "metronome"
    const val MUSIC = "music"
    const val SETTINGS = "settings"
    const val EDIT = "edit/{key}"
    const val HISTORY = "history"
    const val HISTORY_DETAIL = "history/{start}"

    fun edit(key: EditKey) = "edit/${key.name}"
    fun historyDetail(start: Long) = "history/$start"
}

@Composable
fun CorunnerApp(isAmbient: Boolean) {
    val context = LocalContext.current.applicationContext
    val repo = remember { SettingsRepository(context) }
    val history = remember { WorkoutHistory(context) }
    val settings by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val nav = rememberSwipeDismissableNavController()
    val scope = rememberCoroutineScope()

    // Loopt er al een training, dan meteen naar dat scherm.
    LaunchedEffect(Unit) {
        if (WorkoutSession.state.value.isRunning) nav.navigate(Routes.WORKOUT)
    }

    MaterialTheme {
        AppScaffold {
            SwipeDismissableNavHost(nav, startDestination = Routes.HOME) {
                composable(Routes.HOME) { HomeScreen(settings, nav::navigate) }
                composable(Routes.PREPARE) {
                    PrepareScreen(settings) { nav.navigate(Routes.WORKOUT) { popUpTo(Routes.HOME) } }
                }
                composable(Routes.WORKOUT) {
                    WorkoutScreen(settings, isAmbient) { nav.navigate(Routes.SUMMARY) { popUpTo(Routes.HOME) } }
                }
                composable(Routes.SUMMARY) {
                    val state by WorkoutSession.state.collectAsStateWithLifecycle()
                    state.summary?.let { SummaryScreen(it, state.error, history) }
                }
                composable(Routes.INTERVALS) { IntervalSetupScreen(settings) { nav.navigate(Routes.edit(it)) } }
                composable(Routes.METRONOME) { MetronomeSetupScreen(settings, repo) { nav.navigate(Routes.edit(it)) } }
                composable(Routes.MUSIC) { MusicPage() }
                composable(Routes.SETTINGS) {
                    SettingsScreen(settings, repo, onEdit = { nav.navigate(Routes.edit(it)) }) {
                        scope.launch {
                            history.add(DemoData.workout())
                            nav.navigate(Routes.HISTORY)
                        }
                    }
                }
                composable(Routes.EDIT) { entry ->
                    val key = EditKey.valueOf(entry.arguments?.getString("key") ?: EditKey.RUN.name)
                    NumberEditScreen(key, repo)
                }
                composable(Routes.HISTORY) { HistoryScreen(history) { nav.navigate(Routes.historyDetail(it)) } }
                composable(Routes.HISTORY_DETAIL) { entry ->
                    val start = entry.arguments?.getString("start")?.toLongOrNull() ?: 0
                    HistoryDetailScreen(history, start) { nav.popBackStack() }
                }
            }
        }
    }
}
