package nl.corunner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.launch
import nl.corunner.data.AppSettings
import nl.corunner.data.SettingsRepository
import nl.corunner.data.WorkoutHistory
import nl.corunner.shared.DemoData
import nl.corunner.workout.WorkoutSession

val WalkColor = Color(0xFF42A5F5)
val WarmupColor = Color(0xFFFFCA28)
val GoodColor = Color(0xFF66BB6A)
val BadColor = Color(0xFFEF5350)
val StopColor = Color(0xFF8E2A2A)
val SpotifyColor = Color(0xFF1DB954)

private val zoneColors = listOf(Color(0xFF9E9E9E), WalkColor, GoodColor, Color(0xFFFFA726), BadColor)

fun zoneColor(zone: Int): Color = zoneColors.getOrElse(zone - 1) { Color.Gray }

object Routes {
    const val HOME = "home"
    const val PREPARE = "prepare"
    const val WORKOUT = "workout"
    const val SUMMARY = "summary"
    const val WEEK = "week"
    const val LOOPS = "loops"
    const val MORE = "more"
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
fun CorunnerApp(isAmbient: Boolean, start: MutableState<Boolean>) {
    val context = LocalContext.current.applicationContext
    val repo = remember { SettingsRepository(context) }
    val history = remember { WorkoutHistory(context) }
    val settings by repo.settings.collectAsStateWithLifecycle(AppSettings())
    val nav = rememberSwipeDismissableNavController()
    val scope = rememberCoroutineScope()

    // Loopt er al een training, dan meteen naar dat scherm.
    LaunchedEffect(Unit) {
        if (WorkoutSession.state.value.isRunning) {
            start.value = false
            nav.navigate(Routes.WORKOUT)
        }
    }
    LaunchedEffect(start.value) {
        if (!start.value) return@LaunchedEffect
        if (WorkoutSession.state.value.isRunning) start.value = false else if (nav.currentDestination?.route != Routes.PREPARE) nav.popBackStack(Routes.HOME, false)
    }

    CorunnerTheme {
        AppScaffold {
            SwipeDismissableNavHost(nav, startDestination = Routes.HOME) {
                composable(Routes.HOME) {
                    val begin = rememberStart(settings) { nav.navigate(Routes.PREPARE) }
                    HomeScreen(begin, start, nav::navigate)
                }
                composable(Routes.WEEK) { WeekScreen(rememberStart(settings) { nav.navigate(Routes.PREPARE) }) }
                composable(Routes.LOOPS) { LoopsScreen { nav.popBackStack(Routes.HOME, false) } }
                composable(Routes.MORE) { MoreScreen(settings, nav::navigate) }
                composable(Routes.PREPARE) {
                    PrepareScreen(settings) { nav.navigate(Routes.WORKOUT) { popUpTo(Routes.HOME) } }
                }
                composable(Routes.WORKOUT) {
                    WorkoutScreen(settings, isAmbient) { nav.navigate(Routes.SUMMARY) { popUpTo(Routes.HOME) } }
                }
                composable(Routes.SUMMARY) {
                    val state by WorkoutSession.state.collectAsStateWithLifecycle()
                    state.summary?.let { SummaryScreen(it, state.error, history, settings.maxHr, state.recoveryUntilMs) }
                }
                composable(Routes.INTERVALS) {
                    val begin = rememberStart(settings) { nav.navigate(Routes.PREPARE) }
                    IntervalSetupScreen(settings, { begin.start(own = true) }) { nav.navigate(Routes.edit(it)) }
                }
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
                    val at = entry.arguments?.getString("start")?.toLongOrNull() ?: 0
                    HistoryDetailScreen(history, at, settings.maxHr) { nav.popBackStack() }
                }
            }
        }
    }
}
