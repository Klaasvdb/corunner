package nl.corunner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import app.haaik.data.attempt
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.corunner.data.WorkoutHistory
import nl.corunner.link.RunLink
import nl.corunner.plan.Effort
import nl.corunner.plan.Vo2
import nl.corunner.shared.Feeling
import nl.corunner.shared.Format
import nl.corunner.shared.WorkoutSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateFormat = SimpleDateFormat("EEE d MMM HH:mm", Locale.forLanguageTag("nl-NL"))

@Composable
fun SummaryScreen(summary: WorkoutSummary, error: String?, history: WorkoutHistory, maxHr: Int, recoveryUntilMs: Long = 0) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var feeling by rememberSaveable { mutableStateOf<Feeling?>(null) }
    var pain by rememberSaveable { mutableStateOf(false) }
    // Bij het bewaren gaat de training opnieuw naar de gsm, nu met je antwoord erbij.
    fun say() {
        val f = feeling
        val p = pain
        scope.launch(NonCancellable) {
            val w = history.edit(summary.startEpochMs) { it.copy(feeling = f, pain = p) } ?: return@launch
            attempt { RunLink.send(context, w) }
        }
    }
    SummaryList(summary, maxHr, fresh = true) { items ->
        item {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                Text("Goed gedaan!", color = SoftPink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(if (summary.activeMs < 60_000) Format.duration(summary.activeMs) else "${(summary.activeMs + 30_000) / 60_000} min", fontWeight = FontWeight.Bold, fontSize = 38.sp, lineHeight = 42.sp)
                Text("${Format.km(summary.distanceM)} km" + summary.avgHr?.let { " · $it bpm" }.orEmpty(), color = Quiet, fontSize = 15.sp)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                Recovery(summary, recoveryUntilMs)
                if (summary.sessionId != null) {
                    Text("Hoe voelde het?", Modifier.padding(top = 8.dp, bottom = 4.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Feeling.entries.forEach { f ->
                            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (feeling == f) Pink else Plum).selectable(feeling == f, role = Role.RadioButton) {
                                feeling = f
                                say()
                            }, Alignment.Center) { Text(f.label, color = if (feeling == f) OnPink else Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                        }
                    }
                }
            }
        }
        if (summary.sessionId != null) {
            item {
                Toggle("Ik had pijn", pain) {
                    pain = it
                    say()
                }
            }
        }
        items()
    }
}

/** Je hartslag een minuut na de loop. */
@Composable
private fun Recovery(w: WorkoutSummary, untilMs: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(untilMs) {
        while (now < untilMs) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    val text = if (untilMs > now) "Sta even stil: herstel meten, nog ${(untilMs - now) / 1000 + 1} s" else w.recovery?.let { "♥ $it slagen gezakt in een minuut" } ?: return
    Text(text, Modifier.padding(top = 4.dp), color = SoftPink, fontSize = 13.sp, textAlign = TextAlign.Center)
}

@Composable
fun HistoryScreen(history: WorkoutHistory, onOpen: (Long) -> Unit) {
    var list by remember { mutableStateOf<List<WorkoutSummary>?>(null) }
    LaunchedEffect(Unit) { list = history.load() }
    ListScreen {
        header("Geschiedenis")
        val trainings = list
        when {
            trainings == null -> item { Text("Laden…") }
            trainings.isEmpty() -> item { Text("Nog geen trainingen") }
            else -> trainings.forEach { w ->
                item {
                    WideButton(
                        "${Format.km(w.distanceM)} km · ${Format.duration(w.activeMs)}",
                        dateFormat.format(Date(w.startEpochMs)) + if (w.intervals) " · interval" else "",
                    ) { onOpen(w.startEpochMs) }
                }
            }
        }
    }
}

@Composable
fun HistoryDetailScreen(history: WorkoutHistory, startEpochMs: Long, maxHr: Int, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<WorkoutSummary?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(startEpochMs) { summary = history.find(startEpochMs) }
    val w = summary ?: return ListScreen { item { Text("Laden…") } }
    SummaryList(w, maxHr) { items ->
        items()
        item {
            WideButton(
                if (confirm) "Zeker? Tik nogmaals" else "Verwijderen",
                colors = ButtonDefaults.buttonColors(containerColor = StopColor, contentColor = Color.White),
            ) {
                if (!confirm) {
                    confirm = true
                } else {
                    scope.launch {
                        history.delete(startEpochMs)
                        onDeleted()
                    }
                }
            }
        }
    }
}

/** Alle cijfers van een training; tik op de route voor schermvullend. */
@Composable
private fun SummaryList(w: WorkoutSummary, maxHr: Int, fresh: Boolean = false, content: ScalingLazyListScope.(items: () -> Unit) -> Unit) {
    var fullscreen by remember { mutableStateOf(false) }
    if (fullscreen) {
        RouteReplay(w, Modifier.fillMaxSize().clickable { fullscreen = false }, durationMs = 10_000)
        return
    }
    ListScreen(if (fresh) 0 else 1) {
        val list = this
        content { list.summaryItems(w, maxHr, !fresh) { fullscreen = true } }
    }
    if (fresh) Spacer(Modifier.fillMaxSize().glow(0.45f))
}

private fun ScalingLazyListScope.summaryItems(w: WorkoutSummary, maxHr: Int, distance: Boolean, onRoute: () -> Unit) {
    item { Text(dateFormat.format(Date(w.startEpochMs)), style = MaterialTheme.typography.bodySmall) }
    if (distance) item { Text("${Format.km(w.distanceM)} km", fontSize = 32.sp, fontWeight = FontWeight.Bold) }
    if (w.route.size >= 2) {
        item {
            RouteReplay(w, Modifier.fillMaxWidth(0.85f).aspectRatio(1f).clip(RoundedCornerShape(20.dp)).clickable(onClick = onRoute))
        }
    }
    item { StatLine("Tijd", Format.duration(w.activeMs)) }
    item { StatLine("Gem. tempo", "${Format.pace(w.avgPaceSecPerKm)} /km") }
    item { StatLine("Gem. hartslag", "${w.avgHr ?: "--"}") }
    item { StatLine("Max. hartslag", "${w.maxHr ?: "--"}") }
    item { StatLine("Calorieën", "${w.calories.toInt()} kcal") }
    item { StatLine("Stijging", "+${w.elevationGainM.toInt()} m") }
    w.descentM?.let { item { StatLine("Daling", "−${it.toInt()} m") } }
    Effort.flatPace(w)?.let { item { StatLine("Tempo op vlak", "${Format.pace(it)} /km") } }
    w.recovery?.let { item { StatLine("Herstel na 1 min", "−$it bpm") } }
    Effort.drift(w)?.let { item { StatLine("Hartslagdrift", "${Format.one(it)}%") } }
    Effort.load(w)?.let { item { StatLine("Belasting", "$it") } }
    (w.vo2 ?: Vo2.of(w, maxHr))?.let { item { StatLine(if (w.vo2 != null) "VO₂max" else "VO₂ geschat", Format.one(it, 0)) } }
    item { StatLine("Stappen", "${w.steps}") }
    header("Loopstijl")
    item { StatLine("Cadans", "${w.cadence ?: "--"} spm") }
    w.stepLengthM?.let { item { StatLine("Paslengte", "${Format.one(it * 100, 0)} cm") } }
    w.imbalance?.let { item { StatLine("Verschil l/r", "${Format.one(it)}%") } }
    w.rhythm?.let { item { StatLine("Schommeling", "${Format.one(it)}%") } }
    w.landingG?.let { item { StatLine("Landing", "${Format.one(it, 2)} g") } }
    w.armDeg?.let { item { StatLine("Armzwaai", "${Format.one(it, 0)}°") } }
    w.contactMs?.let { item { StatLine("Grondcontact", "${Format.one(it, 0)} ms") } }
    w.bounceCm?.let { item { StatLine("Op en neer", "${Format.one(it)} cm") } }
    if (w.splits.isNotEmpty()) {
        header("Splits")
        w.splits.forEach { split ->
            item { StatLine("km ${split.km}", Format.duration(split.durationMs) + split.avgHr?.let { "  ♥$it" }.orEmpty()) }
        }
    }
    val total = w.zoneMs.sum()
    if (total > 0) {
        header("Hartslagzones")
        w.zoneMs.forEachIndexed { i, ms -> item { ZoneBar(i + 1, ms, ms.toFloat() / total) } }
    }
}

@Composable
private fun StatLine(label: String, value: String) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    Text(label, color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
    Text(value, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ZoneBar(zone: Int, ms: Long, fraction: Float) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Z$zone", Modifier.width(26.dp), style = MaterialTheme.typography.bodySmall)
    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color.DarkGray)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(8.dp).background(zoneColor(zone)))
    }
    Text(Format.duration(ms), Modifier.width(44.dp).padding(start = 4.dp), style = MaterialTheme.typography.bodySmall)
}
