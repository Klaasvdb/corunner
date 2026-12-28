package nl.corunner.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import app.haaik.core.Route
import kotlinx.coroutines.launch
import nl.corunner.corunner
import nl.corunner.data.AppSettings
import nl.corunner.data.PlanCopy
import nl.corunner.data.Today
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

/** Vraagt de toestemmingen en zet de sensoren aan; daarna volgt het startscherm. */
class Starter(val error: String?, private val go: (own: Boolean, session: Session?) -> Unit) {
    fun start(session: Session? = null, own: Boolean = false) = go(own, session)
}

@Composable
fun rememberStart(settings: AppSettings, onReady: () -> Unit): Starter {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var own by rememberSaveable { mutableStateOf(false) }
    var session by rememberSaveable { mutableStateOf<String?>(null) }
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    // Stappen zijn verplicht; zonder gps of hartslag kan je ook lopen.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED) {
            error = null
            WorkoutService.prepare(context, own, session, route)
            onReady()
        } else {
            error = "Toestemming voor 'Fysieke activiteit' is nodig"
        }
    }
    return Starter(error) { o, s ->
        scope.launch {
            own = o
            session = s?.id
            route = PlanCopy.routeFor(context, s)?.id
            launcher.launch(requiredPermissions)
        }
    }
}

/** Vandaag, opnieuw bekeken als het schema of je gekozen lus verandert en telkens als je de app opent. */
@Composable
fun rememberToday(context: Context): Today? {
    val copy by PlanCopy.plan.collectAsStateWithLifecycle()
    val state by WorkoutSession.state.collectAsStateWithLifecycle()
    var turn by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        turn++
        onPauseOrDispose { }
    }
    return produceState<Today?>(null, copy, state.status, turn) { value = PlanCopy.today(context) }.value
}

@Composable
fun HomeScreen(starter: Starter, fromTile: MutableState<Boolean>, navigate: (String) -> Unit) {
    val context = LocalContext.current
    val state by WorkoutSession.state.collectAsStateWithLifecycle()
    val today = rememberToday(context)
    val routes by context.corunner.routes.routes.collectAsStateWithLifecycle()
    val pick by PlanCopy.pick.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { context.corunner.routes.load() }
    val loop by produceState<Route?>(null, today, routes, pick) { value = PlanCopy.routeFor(context, today?.session) }
    LaunchedEffect(today, fromTile.value) {
        if (today != null && fromTile.value) {
            fromTile.value = false
            starter.start(today.session)
        }
    }
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    ScreenScaffold(scroll) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val full = maxHeight
            Column(
                Modifier.fillMaxSize().requestFocusOnHierarchyActive().rotaryScrollable(RotaryScrollableDefaults.behavior(scroll), focus).verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.fillMaxWidth().height(full).padding(horizontal = 24.dp).padding(top = 26.dp, bottom = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    val s = today?.session
                    when {
                        today == null -> Unit
                        state.isRunning -> {
                            Head("Bezig", state.planned?.title ?: "Vrij lopen", null)
                            BigButton("Verder") { navigate(Routes.WORKOUT) }
                        }
                        s != null -> {
                            Head("Vandaag", s.title, listOfNotNull(s.detail, s.hrHigh?.let { "hartslag tot $it" }).joinToString(if (s.detail.length > 9) "\n" else " · "))
                            BigButton("Start") { starter.start(s) }
                            Chip(loop?.let { it.name } ?: if (routes.isNullOrEmpty()) null else "Kies een lus") { navigate(Routes.LOOPS) }
                        }
                        today.planned -> {
                            Head("Vandaag", if (today.ran) "Gelopen!" else "Rust", today.next?.let { "${today.nextDay}: ${it.title}" })
                            WeekDots(today)
                            Chip("Toch lopen") { starter.start() }
                        }
                        else -> {
                            Head("Corunner", "Vrij lopen", loop?.name ?: "Maak een schema op je gsm voor meer")
                            BigButton("Start") { starter.start() }
                        }
                    }
                    starter.error?.let { Text(it, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                    if (today != null) Text("meer", Modifier.padding(top = 4.dp), color = Quiet, fontSize = 12.sp)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 56.dp), Arrangement.spacedBy(6.dp)) {
                    if (!state.isRunning && today?.session != null) Item("Vrij lopen", "zonder schema") { starter.start() }
                    if (today?.planned == true) Item("Mijn week", "${today.week.count { it.id in today.done }} van ${today.week.size} gelopen") { navigate(Routes.WEEK) }
                    Item("Lussen", if (routes.isNullOrEmpty()) "stuur er een van je gsm" else "${routes!!.size} op je horloge") { navigate(Routes.LOOPS) }
                    Item("Meer", "muziek, metronoom…") { navigate(Routes.MORE) }
                }
            }
        }
    }
}

@Composable
private fun Head(top: String, title: String, line: String?) {
    Text(top, color = SoftPink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    Text(title, fontWeight = FontWeight.Bold, fontSize = 23.sp, textAlign = TextAlign.Center, maxLines = 1)
    if (line != null) Text(line, color = Quiet, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 17.sp)
}

/** De ene knop waar het scherm om draait. */
@Composable
fun BigButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.padding(top = 8.dp).fillMaxWidth(0.92f).height(50.dp).clip(CircleShape).background(Pink).glow().clickable(role = Role.Button, onClick = onClick), Alignment.Center,
) { Text(label, color = OnPink, fontWeight = FontWeight.Bold, fontSize = 20.sp) }

@Composable
fun Chip(label: String?, onClick: () -> Unit) {
    if (label != null) Box(Modifier.padding(top = 7.dp).fillMaxWidth(0.86f).heightIn(min = 40.dp).clip(CircleShape).background(Plum).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), Alignment.Center) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Item(label: String, second: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape).background(Plum).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 7.dp),
    Arrangement.Center, Alignment.CenterHorizontally,
) {
    Text(label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    Text(second, color = Quiet, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private const val LETTERS = "MDWDVZZ"

/** Roze: gelopen. Roze rand: gepland. Wit eromheen: vandaag. */
@Composable
private fun WeekDots(today: Today) = Row(Modifier.padding(vertical = 8.dp).semantics { contentDescription = "Deze week ${today.week.count { it.id in today.done }} van ${today.week.size} gelopen" }, Arrangement.spacedBy(4.dp)) {
    val monday = today.date.minusDays(today.date.dayOfWeek.value - 1L)
    LETTERS.forEachIndexed { i, c ->
        val s = today.week.firstOrNull { it.date == monday.plusDays(i.toLong()) }
        val ran = s != null && s.id in today.done
        val now = today.date.dayOfWeek.value - 1 == i
        Box(
            Modifier.size(21.dp).clip(CircleShape).background(if (ran) Pink else Color.Transparent)
                .border(1.5.dp, if (now) Color.White else if (s != null) Pink else Color.Transparent, CircleShape),
            Alignment.Center,
        ) { Text("$c", color = if (ran) OnPink else if (s != null || now) Color.White else Color(0xFF8D7681), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
    }
}

/** De trainingen van deze week. Tik op een die nog moet om ze nu al te lopen. */
@Composable
fun WeekScreen(starter: Starter) {
    val today = rememberToday(LocalContext.current)
    ListScreen {
        header("Mijn week")
        today?.week?.forEach { s ->
            val ran = s.id in today.done
            item {
                WideButton("${Today.DAYS[s.date.dayOfWeek.value - 1].take(2)} · ${s.title}", if (ran) "Gelopen ✓" else s.detail) { if (!ran) starter.start(s) }
            }
        }
        today?.next?.takeIf { n -> today.week.none { it.id == n.id } }?.let { n ->
            header("Daarna")
            item { WideButton("${Today.DAYS[n.date.dayOfWeek.value - 1].take(2)} · ${n.title}", n.detail) { starter.start(n) } }
        }
        starter.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) } }
    }
}

@Composable
fun MoreScreen(settings: AppSettings, navigate: (String) -> Unit) = ListScreen {
    header("Meer")
    item { WideButton("Eigen intervallen", "${Format.seconds(settings.runSec)} / ${Format.seconds(settings.walkSec)} ×${settings.repeats}") { navigate(Routes.INTERVALS) } }
    item { WideButton("Muziek", "Spotify bedienen") { navigate(Routes.MUSIC) } }
    item { WideButton("Metronoom", "${settings.bpm} BPM · ${if (settings.metronomeEnabled) "aan" else "uit"}") { navigate(Routes.METRONOME) } }
    item { WideButton("Geschiedenis") { navigate(Routes.HISTORY) } }
    item { WideButton("Instellingen") { navigate(Routes.SETTINGS) } }
}
