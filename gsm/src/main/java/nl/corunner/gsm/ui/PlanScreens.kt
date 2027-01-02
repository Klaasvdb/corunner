package nl.corunner.gsm.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.haaik.core.Fmt
import kotlinx.coroutines.launch
import nl.corunner.gsm.Forecast
import nl.corunner.gsm.LoopTask
import nl.corunner.gsm.PlanData
import nl.corunner.gsm.phone
import nl.corunner.plan.Aim
import nl.corunner.plan.Air
import nl.corunner.plan.Alerts
import nl.corunner.plan.ClimbGoal
import nl.corunner.plan.Coach
import nl.corunner.plan.Course
import nl.corunner.plan.Hills
import nl.corunner.plan.Kind
import nl.corunner.plan.Level
import nl.corunner.plan.Plan
import nl.corunner.plan.Planner
import nl.corunner.plan.Race
import nl.corunner.plan.Routine
import nl.corunner.plan.Session
import nl.corunner.plan.Setup
import nl.corunner.plan.Vdot
import nl.corunner.plan.Verdict
import nl.corunner.plan.Weather
import nl.corunner.shared.Feeling
import nl.corunner.shared.Format
import nl.corunner.shared.PhaseType
import nl.corunner.shared.WorkoutSummary
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

private val dutch = Locale.forLanguageTag("nl-BE")
private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE d MMMM", dutch)
private val YEAR_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", dutch)
private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE d/M", dutch)
private val DAY_NAMES = listOf("Ma", "Di", "Wo", "Do", "Vr", "Za", "Zo")

/** Hele kilometers zonder komma: 8 km, 8,5 km, 21,1 km. */
private fun km(m: Int): String = if (m % 1000 == 0) "${m / 1000} km" else "${Fmt.one(m / 1000.0)} km"

@Composable
private fun rememberData(): Pair<PlanData, List<WorkoutSummary>>? {
    val phone = LocalContext.current.phone
    val data by phone.plans.data.collectAsState()
    val runs by phone.trainings.trainings.collectAsState()
    LaunchedEffect(Unit) {
        phone.plans.load()
        phone.trainings.load()
    }
    return (data ?: return null) to (runs ?: return null)
}

// --- Overzicht ------------------------------------------------------------------------------------------------------

@Composable
fun PlanScreen(open: (String) -> Unit, make: () -> Unit, settings: () -> Unit, exercises: () -> Unit, toMap: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { context.phone.askTrainings() }
    var stopping by remember { mutableStateOf(false) }
    val both = rememberData()
    val routine = rememberRoutine() ?: Routine()
    val today = LocalDate.now()
    Page("Schema", actions = { if (both?.first?.plan != null) TextButton(settings) { Text("Aanpassen") } }) { p ->
        if (both == null) return@Page
        val (data, runs) = both
        val plan = data.plan
        if (plan == null) {
            Column(Modifier.padding(p).padding(24.dp), Arrangement.spacedBy(12.dp)) {
                Text("Train naar je doel toe", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("Kies een wedstrijd, of werk gewoon aan je conditie. Corunner maakt een schema op maat van je trainingen, zet elke training klaar op je horloge en zoekt er lussen bij.")
                GlowButton("Maak een schema", onClick = make)
                OutlinedButton(exercises, Modifier.fillMaxWidth()) { Text(if (routine.open(today)) "Vandaag: je oefeningen" else "Oefeningen") }
            }
            return@Page
        }
        val coach = remember(data, runs, today) { Coach(plan, runs, data.verdicts, today) }
        val warnings = remember(plan) { Planner.warnings(plan) }
        val proposal = remember(coach) { coach.proposal(data.closed) }
        fun change(edit: (PlanData) -> PlanData) = context.phone.scope.launch { context.phone.change(edit) }
        LazyColumn(Modifier.fillMaxSize().padding(p), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Header(plan, today) }
            items(warnings) { Text(it, color = MaterialTheme.colorScheme.error) }
            proposal?.let { v ->
                item {
                    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Voorstel: ${v.title.lowercase()}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(v.why, Modifier.padding(vertical = 6.dp))
                            Differences(plan, v.plan, today)
                            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                                Button({
                                    change { d ->
                                        // Een lus hoort bij een afstand: verandert die, dan kies je opnieuw.
                                        val same = v.plan.sessions.filter { n -> plan.sessions.any { it.id == n.id && it.distanceM == n.distanceM } }.map { it.id }.toSet()
                                        d.copy(plan = v.plan, closed = d.closed + v.key, loops = d.loops.filterKeys { it in same })
                                    }
                                }) { Text("Pas aan") }
                                TextButton({ change { it.copy(closed = it.closed + v.key) } }) { Text("Laat zo") }
                            }
                        }
                    }
                }
            }
            val last = coach.done.entries.map { it.value }.maxByOrNull { it.startEpochMs }
            if (last != null && System.currentTimeMillis() - last.startEpochMs < 3 * 86_400_000L && last.feeling == null && last.startEpochMs !in data.verdicts) item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Hoe was je training van ${Fmt.date(last.startEpochMs)}?", style = MaterialTheme.typography.titleMedium)
                        Feel(null) { v -> change { it.copy(verdicts = it.verdicts + (last.startEpochMs to v)) } }
                    }
                }
            }
            fun exercisesToday() {
                if (routine.open(today)) item {
                    Card(exercises, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Vandaag", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            Text("Je oefeningen", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Soft(routine.list.joinToString(" · ") { it.name })
                        }
                    }
                }
            }
            // Wat vandaag moet, staat bovenaan; loop je vandaag ook, dan komt dat eerst.
            val first = coach.next?.date == today
            if (!first) exercisesToday()
            coach.next?.let { s ->
                item {
                    val here = data.loops[s.id]
                    Card({ open(s.id) }, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(if (s.date == today) "Vandaag" else if (s.date == today.plusDays(1)) "Morgen" else s.date.format(LONG_DATE), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            Text(s.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Soft(s.detail + s.hrHigh?.let { " · hartslag tot $it" }.orEmpty())
                            if (s.kind != Kind.RACE) {
                                if (here != null) Soft("Lus gekozen", Modifier.padding(top = 4.dp))
                                else GlowButton("Zoek een lus", Modifier.padding(top = 10.dp)) { search(context, plan, s, toMap) }
                            }
                        }
                    }
                }
            }
            if (first) exercisesToday()
            val weeks = plan.sessions.groupBy { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.toSortedMap()
            weeks.forEach { (monday, list) ->
                item(key = "$monday") {
                    val now = today in monday..monday.plusDays(6)
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceBetween) {
                        Text(if (now) "Deze week" else "Week van ${monday.format(DateTimeFormatter.ofPattern("d MMMM", dutch))}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Soft(Fmt.hours(list.sumOf { it.durationSec } * 1000L))
                    }
                }
                val extra = routine.week(monday, today)
                (list.map { it.date } + extra).distinct().sorted().forEach { d ->
                    items(list.filter { it.date == d }, { "s" + it.id }) { s -> Line(s, coach, today, data.loops[s.id] != null) { open(s.id) } }
                    if (d in extra) item(key = "o$d") { RoutineLine(routine, d, today, exercises) }
                }
            }
            item {
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(make) { Text("Nieuw schema") }
                    TextButton({ stopping = true }) { Text("Stop dit schema") }
                }
            }
        }
    }
    if (stopping) AlertDialog({ stopping = false }, {
        TextButton({
            stopping = false
            context.phone.scope.launch { context.phone.change { it.copy(plan = null, closed = emptySet(), loops = emptyMap()) } }
        }) { Text("Stop schema") }
    }, dismissButton = { TextButton({ stopping = false }) { Text("Toch niet") } }, title = { Text("Schema stoppen?") }, text = { Text("Het schema verdwijnt. Je trainingen en routes blijven staan.") })
}

@Composable
private fun Header(plan: Plan, today: LocalDate) = Column {
    val r = plan.setup.race?.takeIf { plan.setup.aim == Aim.RACE }
    if (r == null) {
        Text(plan.setup.aim.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        if (plan.sessions.none { it.date > today.plusDays(7) }) Soft("Dit schema loopt bijna af. Maak een nieuw; het gaat verder op wat je nu kunt.")
        return@Column
    }
    val left = ChronoUnit.DAYS.between(today, r.date)
    Text(r.name.ifBlank { "Wedstrijd van ${km(r.distanceM)}" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Soft("${r.date.format(LONG_DATE)} · " + if (left > 14) "nog ${left / 7} weken" else if (left > 1) "nog $left dagen" else if (left == 1L) "morgen!" else if (left == 0L) "vandaag!" else "voorbij")
    val hope = Vdot.predict(plan.level.vdot, r.effortM)
    Soft(r.climbM?.let { "$it m stijgen: ${r.course.label} parcours" } ?: "Hoogtemeters niet ingevuld: het schema gaat uit van een vlak parcours.")
    Figures(
        km(r.distanceM) to "afstand", (r.targetSec?.let { Format.seconds(it) } ?: "uitlopen") to "doel", Format.seconds(hope) to "geschat nu",
        modifier = Modifier.padding(top = 10.dp),
    )
}

/** Wat er de komende twee weken verandert, zodat je weet waar je ja op zegt. */
@Composable
private fun Differences(old: Plan, new: Plan, today: LocalDate) {
    val span = today..today.plusDays(13)
    val a = old.sessions.filter { it.date in span }.associateBy { it.date }
    val b = new.sessions.filter { it.date in span }.associateBy { it.date }
    fun text(s: Session?) = s?.let { if (it.timed) it.title else "${it.title.lowercase()} ${it.minutes} min" } ?: "rust"
    val changed = (a.keys + b.keys).sorted().filter { a[it]?.let { s -> s.kind to s.durationSec } != b[it]?.let { s -> s.kind to s.durationSec } }
    changed.take(5).forEach { d -> Text("${d.format(SHORT_DAY)}: ${text(a[d])} → ${text(b[d])}", style = MaterialTheme.typography.bodyMedium) }
    if (changed.size > 5) Soft("en nog ${changed.size - 5} wijzigingen in de komende twee weken")
    if (changed.isEmpty()) Soft("De komende twee weken veranderen enkel de tempo's.")
}

@Composable
private fun Line(s: Session, coach: Coach, today: LocalDate, loop: Boolean, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val done = coach.done[s.id]
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(42.dp).clip(CircleShape).background(if (done != null) c.primary else c.primaryContainer), Alignment.Center) {
        Text(DAY_NAMES[s.date.dayOfWeek.value - 1].lowercase(), color = if (done != null) c.onPrimary else c.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
    }
    Column(Modifier.weight(1f)) {
        Text(s.title, fontWeight = FontWeight.SemiBold)
        val state = when {
            done != null -> "Gelopen: ${Format.duration(done.activeMs)} · ${Fmt.dist(done.distanceM)}"
            coach.missed(s) -> "Niet gelopen"
            else -> listOfNotNull(s.detail, if (s.date == today) "vandaag" else null, if (loop) "lus gekozen" else null).joinToString(" · ")
        }
        Soft(state)
    }
    Soft("${s.date.dayOfMonth}/${s.date.monthValue}")
}

@Composable
private fun RoutineLine(r: Routine, d: LocalDate, today: LocalDate, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val done = d in r.done
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(if (done) c.primary else c.surfaceContainerHigh), Alignment.Center) {
        Text(DAY_NAMES[d.dayOfWeek.value - 1].lowercase(), color = if (done) c.onPrimary else c.onSurface, fontWeight = FontWeight.SemiBold)
    }
    Column(Modifier.weight(1f)) {
        Text("Oefeningen", fontWeight = FontWeight.SemiBold)
        Soft(if (done) "Gedaan" else if (d == today) "vandaag" else if (r.list.size == 1) r.list[0].name else "${r.list.size} oefeningen")
    }
    Soft("${d.dayOfMonth}/${d.monthValue}")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Feel(now: Verdict?, say: (Verdict) -> Unit) = FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
    var pain by remember(now) { mutableStateOf(now?.pain == true) }
    Feeling.entries.forEach { f -> FilterChip(now?.feeling == f, { say(Verdict(f, pain)) }, { Text(f.label) }) }
    FilterChip(pain, {
        pain = !pain
        if (now != null || pain) say(Verdict(now?.feeling, pain))
    }, { Text("Ik had pijn") })
}

// --- Een training ---------------------------------------------------------------------------------------------------

@Composable
fun SessionScreen(id: String, back: () -> Unit, openRoute: (String) -> Unit, openRun: (Long) -> Unit, toMap: () -> Unit) {
    val context = LocalContext.current
    val both = rememberData()
    val today = LocalDate.now()
    val plan = both?.first?.plan
    val s = plan?.sessions?.firstOrNull { it.id == id } ?: return Page("Training", back) { p -> if (both != null) Soft("Deze training staat niet meer in je schema.", Modifier.padding(p).padding(16.dp)) }
    val (data, runs) = both
    val routes by context.phone.routes.routes.collectAsState()
    val starts by context.phone.plans.starts.collectAsState()
    LaunchedEffect(Unit) { context.phone.routes.load() }
    val coach = remember(data, runs, today) { Coach(plan, runs, data.verdicts, today) }
    val run = coach.done[s.id]
    val choice = data.loops[s.id]
    val route = choice?.let { c -> routes?.firstOrNull { it.id == c.route } }
    val soon = s.date in today..today.plusDays(7) && run == null
    val weather by produceState<Weather?>(null, s.date, route?.id, starts) { value = if (soon) context.phone.placeFor(s.id)?.let { Forecast.on(s.date, it.first, it.second) } else null }
    val air by produceState<Air?>(null, s.date, route?.id, starts) { value = if (soon) context.phone.placeFor(s.id)?.let { Forecast.air(s.date, it.first, it.second) } else null }
    fun change(edit: (PlanData) -> PlanData) = context.phone.scope.launch { context.phone.change(edit) }
    Page(s.title, back) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Soft(s.date.format(LONG_DATE).replaceFirstChar { it.uppercase() } + if (coach.missed(s)) " · niet gelopen" else "")
            Figures(
                Fmt.hours(s.durationSec * 1000L) to if (s.kind == Kind.RACE) "ongeveer" else "tijd", (if (s.timed) "± ${km(s.distanceM)}" else km(s.distanceM)) to "afstand",
                (if (s.hrLow != null) "${s.hrLow}–${s.hrHigh}" else s.paceSec?.let { Format.pace(it.toDouble()) } ?: if (s.hills) "op gevoel" else "rustig") to if (s.hrLow != null) "hartslag" else if (s.paceSec != null) "min per km" else "tempo",
                modifier = Modifier.padding(vertical = 14.dp),
            )
            Text(s.note)
            s.hrWarn?.let { Soft("De tijd en je hartslag tellen, niet de kilometers. Boven $it zegt je horloge dat het rustiger mag.", Modifier.padding(top = 4.dp)) }
            if (s.phases.isNotEmpty()) {
                Title("Opbouw")
                Steps(s)
                Soft("Je horloge telt mee en trilt bij elke wissel.", Modifier.padding(top = 6.dp))
            }
            if (run != null) {
                Title("Gelopen")
                Card({ openRun(run.startEpochMs) }, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("${Fmt.dist(run.distanceM)} · ${Format.duration(run.activeMs)}", style = MaterialTheme.typography.titleMedium)
                        Soft("${Format.pace(run.avgPaceSecPerKm)} per km" + run.avgHr?.let { " · $it bpm" }.orEmpty())
                    }
                }
                Feel(data.verdicts[run.startEpochMs] ?: Verdict(run.feeling, run.pain)) { v -> change { it.copy(verdicts = it.verdicts + (run.startEpochMs to v)) } }
            }
            if (soon) {
                Title("Weer en lucht")
                val w = weather
                val a = air
                if (w != null) {
                    Text("${w.low} tot ${w.high} °C, ${w.rain}% kans op regen")
                    Text(if (a != null) "Luchtkwaliteit: ${a.label}" else "Luchtkwaliteit: nog niet bekend")
                    (w.warnings + a?.warnings.orEmpty()).forEach { Text("$it.", color = MaterialTheme.colorScheme.error) }
                    Soft("Voorspelling van Open-Meteo.com (CC BY 4.0), lucht met gegevens van Copernicus Atmosphere Monitoring Service")
                } else Soft(if (starts.isEmpty() && route == null) "Bewaar op de kaart een vertrekpunt, dan zie je hier het weer." else "Nog geen voorspelling.")
            }
            if (run == null && s.date >= today) {
                if (s.kind != Kind.RACE) {
                    Title("Lus")
                    val goal = Hills.goal(plan.setup, s, plan.made)
                    goal?.let { Soft(it.text(s), Modifier.padding(bottom = 6.dp)) }
                    if (route != null) {
                        Card({ openRoute(route.id) }, Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(route.name, style = MaterialTheme.typography.titleMedium)
                                if (choice.bikeM > 0) Soft("Eerst ongeveer ${Fmt.dist(choice.bikeM.toDouble())} fietsen")
                            }
                        }
                        if (choice.bikeM > 0) TextButton({ bikeTo(context, route.line.lat[0], route.line.lon[0]) }) { Text("Fiets naar het vertrekpunt") }
                    }
                    val find = { search(context, plan, s, toMap) }
                    if (route == null) GlowButton("Zoek een lus van ${km(s.distanceM)}", onClick = find) else OutlinedButton(find, Modifier.fillMaxWidth()) { Text("Zoek een andere lus") }
                    Title("Aanpassen")
                    val taken = plan.sessions.map { it.date }.toSet()
                    fun shift(to: LocalDate) = change { d -> d.copy(plan = d.plan?.let { pl -> pl.copy(sessions = pl.sessions.map { if (it.id == s.id) it.copy(date = to) else it }.sortedBy { it.date }) }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ shift(s.date.minusDays(1)) }, Modifier.weight(1f), s.date > today && s.date.minusDays(1) !in taken) { Text("Dag eerder") }
                        OutlinedButton({ shift(s.date.plusDays(1)) }, Modifier.weight(1f), s.date.plusDays(1) !in taken) { Text("Dag later") }
                    }
                    if (s.kind.hard || s.kind == Kind.LONG) Soft("Houd een rustige dag tussen een snelle training en je lange loop.", Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** Naar de kaart, om een lus voor deze training te zoeken. */
private fun search(context: Context, plan: Plan, s: Session, toMap: () -> Unit) {
    context.phone.loop.value = LoopTask(s.id, "${s.title.lowercase()} op ${s.date.format(SHORT_DAY)}", ((s.distanceM / 500f).roundToInt() / 2f).coerceIn(2f, 32f), !s.kind.hard, Hills.goal(plan.setup, s, plan.made))
    toMap()
}

/** Wat de lusmaker met hoogte doet voor deze training. */
private fun ClimbGoal.text(s: Session): String {
    fun meters(perKm: Double) = (perKm * s.distanceM / 10_000).roundToInt() * 10
    return when {
        s.hills -> "Zoek een lus met een klim waar je anderhalve minuut bergop kunt lopen."
        s.kind.hard -> "Zo vlak mogelijk, zodat je tempo klopt."
        low > 0 -> "Met ongeveer ${meters(low)} tot ${meters(high)} m stijgen, op weg naar je wedstrijd" + if (avoidSteep) ", maar zonder steile klimmen." else "."
        else -> "Zonder steile klimmen" + if (s.kind == Kind.RUNWALK) "." else ", want je wedstrijd vraagt die niet."
    }
}

/** De stukken, met gelijke herhalingen samen op een regel. */
@Composable
private fun Steps(s: Session) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val runs = s.phases.filter { it.type == PhaseType.RUN }
    val rest = s.phases.firstOrNull { it.type == PhaseType.JOG || it.type == PhaseType.WALK }
    val gentle = if (s.kind == Kind.RUNWALK) "wandelen" else "inlopen"
    s.phases.firstOrNull { it.type == PhaseType.WARMUP }?.let { Text("•  ${Format.seconds(it.durationSec)} $gentle") }
    runs.firstOrNull()?.let { r ->
        Text("•  ${runs.size} × ${Format.seconds(r.durationSec)} ${if (s.hills) "bergop" else "lopen"}" + r.paceSec?.let { " aan ${Format.pace(it.toDouble())} per km" }.orEmpty(), fontWeight = FontWeight.SemiBold)
        rest?.let { Text("    met telkens ${Format.seconds(it.durationSec)} ${if (it.type == PhaseType.WALK) "wandelen" else "heel rustig"} ertussen") }
    }
    s.phases.firstOrNull { it.type == PhaseType.COOLDOWN }?.let { Text("•  ${Format.seconds(it.durationSec)} ${if (s.kind == Kind.RUNWALK) "wandelen" else "uitlopen"}") }
}

// --- Schema maken ---------------------------------------------------------------------------------------------------

private val DISTANCES = listOf("5 km" to 5000, "10 km" to 10_000, "10 mijl" to 16_093, "Halve" to 21_098, "Marathon" to 42_195)

/** "25:30" of "1:45:00" naar seconden; null als het geen tijd is. */
private fun seconds(text: String): Int? {
    val p = text.trim().split(":", ".").map { it.toIntOrNull() ?: return null }
    if (p.size !in 2..3 || p.any { it < 0 } || p.drop(1).any { it > 59 }) return null
    return p.fold(0) { a, b -> a * 60 + b }
}

private fun number(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }

/** Een wereldrecord is zo'n 2:20 per km, en trager dan 15 minuten per km is wandelen. */
private fun likely(sec: Int, m: Int) = sec * 1000.0 / m in 140.0..900.0

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanSetupScreen(done: () -> Unit) {
    val context = LocalContext.current
    val both = rememberData() ?: return Page("Nieuw schema", done) { }
    val (data, runs) = both
    val today = LocalDate.now()
    val before = data.plan?.setup
    var aim by rememberSaveable { mutableStateOf(before?.aim ?: Aim.RACE) }
    val was = before?.race?.takeIf { it.date > today }
    var name by rememberSaveable { mutableStateOf(was?.name.orEmpty()) }
    var distance by rememberSaveable { mutableStateOf(km(was?.distanceM ?: 10_000).removeSuffix(" km")) }
    var date by rememberSaveable { mutableStateOf(was?.date) }
    var target by rememberSaveable { mutableStateOf(was?.targetSec?.let { Format.seconds(it) }.orEmpty()) }
    var climb by rememberSaveable { mutableStateOf(was?.climbM?.toString().orEmpty()) }
    var steep by rememberSaveable { mutableStateOf(before?.steep ?: false) }
    var tune by remember { mutableStateOf(before?.tune.orEmpty().filter { it.date > today }) }
    var adding by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(before?.days ?: setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY)) }
    var longDay by remember { mutableStateOf(before?.longDay ?: DayOfWeek.SUNDAY) }
    var maxMin by rememberSaveable { mutableStateOf((before?.maxMin ?: 60).toFloat()) }
    var maxHr by rememberSaveable { mutableStateOf((before?.maxHr ?: 190).toString()) }
    val hr = maxHr.toIntOrNull()?.takeIf { it in 120..230 }
    val learned = remember(runs, hr) { Level.learn(runs, hr ?: 190, today) }
    var own by rememberSaveable { mutableStateOf(false) }
    var week by rememberSaveable { mutableStateOf("") }
    var longest by rememberSaveable { mutableStateOf("") }
    var knownKm by rememberSaveable { mutableStateOf("") }
    var knownTime by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    // Afgeronde afstanden als "21,1" bedoelen de officiele afstand.
    fun meters(text: String) = number(text)?.let { v -> DISTANCES.firstOrNull { Fmt.one(it.second / 1000.0).replace(',', '.').toDouble() == v }?.second ?: (v * 1000).roundToInt() }
    fun make() {
        val m = meters(distance)
        val sec = if (target.isBlank()) null else seconds(target)
        val up = climb.trim().toIntOrNull()
        val on = date
        val ask = learned == null || own
        val told = knownKm.isNotBlank() || knownTime.isNotBlank()
        error = when {
            aim == Aim.RACE && (m == null || m !in 1000..60_000) -> "Vul een afstand tussen 1 en 60 km in."
            aim == Aim.RACE && on == null -> "Kies de datum van je wedstrijd."
            aim == Aim.RACE && target.isNotBlank() && (sec == null || !likely(sec, m!!)) -> "Schrijf je streeftijd als 55:00 of 1:55:00, en kijk na of ze bij de afstand past."
            aim == Aim.RACE && climb.isNotBlank() && (up == null || up < 0 || up * 1000.0 / m!! > 150) -> "Vul de hoogtemeters van je wedstrijd in als een getal, bijvoorbeeld 80, of laat ze leeg."
            days.size !in 2..6 -> "Kies twee tot zes loopdagen; minstens een dag rust hoort erbij."
            hr == null -> "Een maximale hartslag ligt tussen 120 en 230."
            ask && (number(week) == null || number(longest) == null) -> "Vul in hoeveel je nu loopt; 0 mag ook."
            ask && number(week)!! > 200 -> "Zoveel kilometers per week kan ik niet plannen."
            ask && told && (meters(knownKm).let { it == null || it < 1000 } || seconds(knownTime).let { it == null || !likely(it, meters(knownKm)!!) }) -> "Vul bij je recente tijd een afstand vanaf 1 km en een tijd als 27:30 in, of laat beide leeg."
            else -> null
        }
        if (error != null) return
        val setup = Setup(aim, if (aim == Aim.RACE) Race(name.trim().take(40), on!!, m!!, sec, up) else null, tune.filter { aim != Aim.RACE || it.date < on!! }, days, if (longDay in days) longDay else days.max(), maxMin.roundToInt(), hr!!, steep)
        val level = if (ask) Level.told(number(week)!!, number(longest)!!, meters(knownKm)?.toDouble(), seconds(knownTime)) else learned
        context.phone.scope.launch { context.phone.change { it.copy(plan = Plan(setup, level, today, Planner(setup, level).build(today)), closed = emptySet(), loops = emptyMap()) } }
        done()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Page("Nieuw schema", done) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Aim.entries.forEach { a -> FilterChip(aim == a, { aim = a }, { Text(a.label) }) } }
            if (aim == Aim.RACE) {
                Title("Wedstrijd")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DISTANCES.forEach { (label, m) -> FilterChip(meters(distance) == m, { distance = km(m).removeSuffix(" km") }, { Text(label) }) }
                }
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Field("Afstand in km", distance, Modifier.weight(1f)) { distance = it }
                    Field("Streeftijd", target, Modifier.weight(1f), "Mag leeg", KeyboardType.Text) { target = it }
                }
                Field("Hoogtemeters van het parcours", climb, Modifier.fillMaxWidth().padding(top = 6.dp), "Mag leeg", KeyboardType.Number) { climb = it }
                val far = meters(distance)?.takeIf { it >= 1000 }
                val course = if (far == null) Course.FLAT else Course.of((climb.trim().toIntOrNull() ?: 0) * 1000.0 / far)
                Soft(
                    when {
                        climb.isBlank() -> "Leeg betekent vlak. Je vindt het getal meestal op de site van de wedstrijd."
                        course == Course.HILLY -> "Heuvelachtig: je schema krijgt trainingen bergop en lussen met steeds meer klimwerk."
                        course == Course.ROLLING -> "Glooiend: je lussen krijgen geleidelijk wat meer klimwerk."
                        else -> "Vlak: je trainingen blijven weg van steile klimmen."
                    },
                    Modifier.padding(top = 4.dp),
                )
                if (course != Course.HILLY) Steep(steep) { steep = it }
                DateButton(date, "Kies de datum", Modifier.padding(vertical = 8.dp)) { date = it }
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Naam (mag leeg)") }, singleLine = true)
            }
            Title("Tussenwedstrijden")
            Soft("Bijvoorbeeld een 5 km onderweg. Het schema geeft er rust voor en na.")
            tune.sortedBy { it.date }.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${km(r.distanceM)} op ${r.date.format(YEAR_DATE)}", Modifier.weight(1f))
                    TextButton({ tune = tune - r }) { Text("Weg") }
                }
            }
            TextButton({ adding = true }) { Text("Voeg toe") }
            Title("Je week")
            Text("Op welke dagen loop je?")
            Days(days) { d -> days = if (d in days) days - d else days + d }
            Text("Lange loop op", Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { days.sorted().forEach { d -> FilterChip(d == longDay, { longDay = d }, { Text(DAY_NAMES[d.value - 1]) }) } }
            Text("Andere trainingen duren hoogstens ${maxMin.roundToInt()} minuten", Modifier.padding(top = 8.dp))
            Slider(maxMin, { maxMin = (it / 5).roundToInt() * 5f }, valueRange = 30f..120f, steps = 17)
            Field("Maximale hartslag", maxHr, Modifier.fillMaxWidth()) { maxHr = it }
            Soft("Ken je die niet, neem dan 208 min 0,7 keer je leeftijd.")
            Title("Waar sta je nu?")
            if (learned != null && !own) {
                Text("Uit je ${learned.runs} laatste trainingen, met de recentste het zwaarst: ongeveer ${learned.weekKm.roundToInt()} km per week, langste loop ${learned.longestKm.roundToInt()} km, en een rustig tempo van ${Format.pace(learned.easy.toDouble())} per km.")
                TextButton({ own = true }) { Text("Klopt niet, zelf invullen") }
            } else {
                if (learned == null) Soft("Er zijn nog geen bruikbare trainingen, dus vul zelf in. 0 mag ook: dan begin je met lopen en wandelen.")
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Field("Km per week nu", week, Modifier.weight(1f)) { week = it }
                    Field("Langste loop in km", longest, Modifier.weight(1f)) { longest = it }
                }
                Text("Een recente tijd, als je die hebt", Modifier.padding(top = 10.dp))
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Field("Afstand in km", knownKm, Modifier.weight(1f)) { knownKm = it }
                    Field("Tijd", knownTime, Modifier.weight(1f), "27:30", KeyboardType.Text) { knownTime = it }
                }
                if (learned != null) TextButton({ own = false }) { Text("Toch uit mijn trainingen") }
            }
            Soft("Heb je een blessure, hartklachten of een andere twijfel over je gezondheid, praat dan eerst met je dokter.", Modifier.padding(top = 14.dp))
            error?.let { Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error) }
            GlowButton("Maak schema", Modifier.padding(top = 12.dp)) {
                make()
                if (error == null && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    if (adding) {
        var far by remember { mutableStateOf("5") }
        var on by remember { mutableStateOf<LocalDate?>(null) }
        AlertDialog({ adding = false }, {
            TextButton({
                val m = meters(far)?.takeIf { it in 1000..60_000 }
                val d = on
                if (m != null && d != null) {
                    tune = tune.filter { it.date != d } + Race("", d, m)
                    adding = false
                }
            }) { Text("Voeg toe") }
        }, dismissButton = { TextButton({ adding = false }) { Text("Toch niet") } }, title = { Text("Tussenwedstrijd") }, text = {
            Column {
                Field("Afstand in km", far, Modifier.fillMaxWidth()) { far = it }
                DateButton(on, "Kies de datum", Modifier.padding(top = 8.dp)) { on = it }
            }
        })
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier, hint: String = "", type: KeyboardType = KeyboardType.Decimal, set: (String) -> Unit) = OutlinedTextField(
    value, set, modifier, label = { Text(label, maxLines = 1) }, placeholder = { Text(hint) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = type),
)

/** Zeven gelijke knoppen op een regel; met de marges van gewone chips past zondag er niet bij. */
@Composable
internal fun Days(on: Set<DayOfWeek>, toggle: (DayOfWeek) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(4.dp)) {
    DayOfWeek.entries.forEach { d ->
        val chosen = d in on
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                .toggleable(chosen, role = Role.Checkbox) { toggle(d) }.padding(vertical = 14.dp),
            Alignment.Center,
        ) { Text(DAY_NAMES[d.value - 1], color = if (chosen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(date: LocalDate?, empty: String, modifier: Modifier, set: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, modifier.fillMaxWidth()) { Text(date?.format(YEAR_DATE) ?: empty) }
    if (!open) return
    val first = LocalDate.now().plusDays(1)
    // De kiezer rekent in UTC, los van je tijdzone.
    fun ms(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(date?.let(::ms), selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in ms(first)..ms(first.plusYears(1))
        override fun isSelectableYear(year: Int) = year in first.year..first.year + 1
    })
    DatePickerDialog({ open = false }, {
        TextButton({
            state.selectedDateMillis?.let { set(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            open = false
        }) { Text("Kies") }
    }, dismissButton = { TextButton({ open = false }) { Text("Toch niet") } }) { DatePicker(state) }
}

// --- Instellingen ---------------------------------------------------------------------------------------------------

@Composable
fun PlanSettingsScreen(back: () -> Unit, exercises: () -> Unit, alerts: () -> Unit) {
    val context = LocalContext.current
    val data = rememberData()?.first ?: return Page("Schema aanpassen", back) { }
    val starts by context.phone.plans.starts.collectAsState()
    fun change(edit: (PlanData) -> PlanData) = context.phone.scope.launch { context.phone.change(edit) }
    Page("Schema aanpassen", back) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Title("Oefeningen")
            Soft("Bijvoorbeeld van je kinesist, op vaste dagen naast het lopen.")
            OutlinedButton(exercises, Modifier.padding(top = 6.dp)) { Text("Stel je oefeningen in") }
            Title("Meldingen")
            Soft("Herinneringen en alles wat je horloge tijdens het lopen zegt.")
            OutlinedButton(alerts, Modifier.padding(top = 6.dp)) { Text("Stel meldingen in") }
            data.plan?.setup?.takeIf { it.aim == Aim.RACE && it.race != null && it.race?.course != Course.HILLY }?.let { s ->
                Title("Hoogtemeters")
                Steep(s.steep) { on -> change { d -> d.copy(plan = d.plan?.let { it.copy(setup = it.setup.copy(steep = on)) }) } }
                Soft("Geldt voor nieuwe lussen. Snelle trainingen blijven vlak.")
            }
            Title("Eerst fietsen")
            var bike by remember(data.bikeKm) { mutableStateOf(data.bikeKm.toFloat()) }
            Text(if (bike < 1) "Enkel lussen vanaf je vertrekpunt" else "Zoek ook lussen tot ${bike.roundToInt()} km verder")
            Slider(bike, { bike = it.roundToInt().toFloat() }, valueRange = 0f..7f, steps = 6, onValueChangeFinished = { change { it.copy(bikeKm = bike.roundToInt()) } })
            Soft("Enkel bij rustige en lange lopen, en alleen als de lus daar duidelijk mooier is.")
            Title("Vertrekpunten")
            if (starts.isEmpty()) Soft("Tik op de kaart en kies Bewaar als vertrekpunt.")
            starts.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.name, Modifier.weight(1f))
                    TextButton({ context.phone.scope.launch { context.phone.plans.saveStarts(starts - s) } }) { Text("Wis") }
                }
            }
            Soft("Deze blijven op je telefoon en gaan niet mee in een back-up of naar je server. Een kaart- of weerdienst krijgt wel het gebied te zien waarin je zoekt; de weerdienst op tien kilometer nauwkeurig.", Modifier.padding(top = 6.dp))
        }
    }
}

/** Alle meldingen van gsm en horloge op een plek. */
@Composable
fun AlertsScreen(back: () -> Unit) {
    val context = LocalContext.current
    val data = rememberData()?.first ?: return Page("Meldingen", back) { }
    fun change(edit: (PlanData) -> PlanData) = context.phone.scope.launch { context.phone.change(edit) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) context.phone.notice.value = "Zet meldingen voor Corunner aan bij de instellingen van je telefoon" }
    fun ask(on: Boolean) {
        if (on && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun set(edit: (Alerts) -> Alerts) = change { it.copy(alerts = edit(it.alerts)) }
    val a = data.alerts
    Page("Meldingen", back) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Title("Herinnering op je gsm")
            Reminder("De avond ervoor", data.eveBefore, data.eveAt, { on -> ask(on); change { it.copy(eveBefore = on) } }) { m -> change { it.copy(eveAt = m) } }
            Reminder("Op de dag zelf", data.sameDay, data.dayAt, { on -> ask(on); change { it.copy(sameDay = on) } }) { m -> change { it.copy(dayAt = m) } }
            Soft("Met het weer erbij als je een lus of vertrekpunt hebt. Het tijdstip kan enkele minuten schuiven.")
            Title("Tijdens het lopen")
            Option("Hartslag te hoog", "rustige en lange lopen", a.heartRate) { on -> set { it.copy(heartRate = on) } }
            Option("Nieuw stuk bij intervallen", "en de laatste 3 seconden", a.phases) { on -> set { it.copy(phases = on) } }
            Option("Tempo te snel of te traag", "alleen bij snelle stukken", a.pace) { on -> set { it.copy(pace = on) } }
            Option("Afslag op je lus", "en als je van de lus afwijkt", a.turns) { on -> set { it.copy(turns = on) } }
            Option("Elke kilometer", null, a.perKm) { on -> set { it.copy(perKm = on) } }
            Option("Stem", "naast trillen", a.voice) { on -> set { it.copy(voice = on) } }
            Soft("Als je tijd erop zit, krijg je altijd een seintje. Wijzigingen gaan vanzelf naar je horloge en gelden vanaf de volgende training.", Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun Option(label: String, about: String?, on: Boolean, set: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = set).padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label)
        if (about != null) Soft(about)
    }
    Switch(on, null)
}

@Composable
private fun Steep(on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Text("Steile klimmen toelaten bij rustige en lange lopen", Modifier.weight(1f))
    Switch(on, set)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Reminder(label: String, on: Boolean, at: Int, toggle: (Boolean) -> Unit, set: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton({ open = true }, enabled = on) { Text("%d:%02d".format(at / 60, at % 60)) }
        Switch(on, toggle)
    }
    if (!open) return
    val state = rememberTimePickerState(at / 60, at % 60, true)
    AlertDialog({ open = false }, {
        TextButton({
            set(state.hour * 60 + state.minute)
            open = false
        }) { Text("Kies") }
    }, dismissButton = { TextButton({ open = false }) { Text("Toch niet") } }, text = { TimePicker(state) })
}
