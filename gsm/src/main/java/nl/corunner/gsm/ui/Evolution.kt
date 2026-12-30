package nl.corunner.gsm.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.haaik.core.Fmt
import nl.corunner.gsm.phone
import nl.corunner.plan.Trend
import nl.corunner.plan.TrendChange
import nl.corunner.plan.TrendPoint
import nl.corunner.plan.smooth
import nl.corunner.shared.Format
import java.time.Instant

fun Trend.show(v: Double): String = when (this) {
    Trend.PACE, Trend.FLAT -> Format.pace(v)
    Trend.BEAT, Trend.LANDING -> Format.one(v, 2)
    Trend.VO2, Trend.BALANCE, Trend.BOUNCE, Trend.RHYTHM, Trend.DRIFT -> Format.one(v)
    else -> Format.one(v, 0)
}

/** Kleinste bereik van de as, zodat meetruis er niet uitziet als een berg. */
private val Trend.minSpan
    get() = when (this) {
        Trend.VO2 -> 6.0
        Trend.BEAT -> 0.2
        Trend.PACE, Trend.FLAT -> 60.0
        Trend.HEART, Trend.CADENCE, Trend.STEP, Trend.RECOVERY -> 15.0
        Trend.BALANCE, Trend.BOUNCE, Trend.RHYTHM -> 3.0
        Trend.DRIFT -> 6.0
        Trend.LANDING -> 0.4
        Trend.ARM -> 20.0
        Trend.CONTACT, Trend.LOAD -> 40.0
    }

/** Bij tempo is minder beter zichtbaar als het bovenaan staat. */
private val Trend.isPace get() = this == Trend.PACE || this == Trend.FLAT

/** In gewone woorden hoe de laatste vier weken zich verhouden tot de vier ervoor. */
private fun Trend.words(c: TrendChange): String {
    if (c.steady(noise)) return "Ongeveer gelijk aan de vier weken ervoor"
    val more = c.diff > 0
    val by = if (isPace) "${Format.one(kotlin.math.abs(c.diff), 0)} s per km" else "${show(kotlin.math.abs(c.diff))} $unit"
    val way = if (isPace) (if (more) "trager" else "sneller") else if (this == Trend.STEP) (if (more) "langer" else "korter") else if (more) "hoger" else "lager"
    return "$by $way dan de vier weken ervoor" + if (up == null) "" else if (up == more) ", dat is beter" else ", dat is minder goed"
}

@Composable
private fun rememberTrends(): Map<Trend, List<TrendPoint>>? {
    val phone = LocalContext.current.phone
    val runs by phone.trainings.trainings.collectAsState()
    val plan by phone.plans.data.collectAsState()
    LaunchedEffect(Unit) {
        phone.trainings.load()
        phone.plans.load()
    }
    val maxHr = plan?.plan?.setup?.maxHr ?: 190
    return remember(runs, maxHr) { runs?.let { all -> Trend.entries.associateWith { it.points(all, maxHr) }.filterValues { it.isNotEmpty() } } }
}

/** Alles naast elkaar: per meting waar je nu staat, en welke kant het uitgaat. */
@Composable
fun EvolutionScreen(back: () -> Unit, open: (Trend) -> Unit) = Page("Evolutie", back) { p ->
    val trends = rememberTrends() ?: return@Page
    LazyColumn(Modifier.fillMaxSize().padding(p), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (trends.isEmpty()) {
            item { Soft("Hier zie je hoe je loopt over je trainingen heen. Daarvoor is een training van minstens tien minuten en een kilometer nodig.") }
            return@LazyColumn
        }
        item { Soft("Gemiddelde van je laatste vier weken. Tik voor de grafiek.") }
        items(trends.entries.toList(), { it.key }) { (t, points) ->
            val change = remember(points) { TrendChange.of(points, Instant.now()) }
            Card({ open(t) }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.label, style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(t.show(change?.now ?: points.last().value), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Text(t.unit, Modifier.padding(bottom = 3.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(change?.let { t.words(it) } ?: "Laatste training, nog te weinig om te vergelijken", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (points.size > 1) Spark(remember(points) { points.smooth().takeLast(30).map { it.value } }, t.isPace, t.minSpan, Modifier.size(96.dp, 44.dp))
                }
            }
        }
    }
}

private enum class Period(val label: String, val days: Long?) { QUARTER("3 maanden", 92), YEAR("Jaar", 365), ALL("Alles", null) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrendScreen(t: Trend, back: () -> Unit, open: (Long) -> Unit) = Page(t.label, back) { p ->
    val all = rememberTrends()?.let { it[t].orEmpty() } ?: return@Page
    var period by rememberSaveable { mutableStateOf(Period.QUARTER) }
    val now = remember { System.currentTimeMillis() }
    // De lijn rekent met alles, zodat ze niet verspringt als je een andere periode kiest.
    val smooth = remember(all) { all.smooth() }
    val since = period.days?.let { now - it * 86_400_000 } ?: 0
    val seen = remember(all, period) { all.filter { it.at >= since } }
    var chosen by remember(all, period) { mutableStateOf<Int?>(null) }
    val change = remember(all) { TrendChange.of(all, Instant.ofEpochMilli(now)) }
    Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Period.entries.forEach { o -> FilterChip(period == o, { period = o }, { Text(o.label) }) } }
        val pick = chosen?.let(seen::getOrNull)
        val main = pick?.value ?: change?.now ?: all.lastOrNull()?.value
        if (main != null) Column {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.show(main), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Text(t.unit, Modifier.padding(bottom = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Soft(if (pick != null) Fmt.date(pick.at) else if (change != null) "Laatste vier weken. ${t.words(change)}." else "Je laatste training. Vergelijken kan met twee trainingen in de laatste vier weken en twee in de vier ervoor.")
        }
        if (seen.isEmpty()) Soft("Geen trainingen in deze periode.")
        else {
            val from = if (period.days == null) seen.first().at else since
            val span = (now - from).coerceAtLeast(1)
            fun x(at: Long) = ((at - from).toDouble() / span).toFloat().coerceIn(0f, 1f)
            Plot(
                remember(seen) { if (seen.size < 2) emptyList() else smooth.filter { it.at >= since }.map { Dot(x(it.at), it.value) } }, "${t.label} per training, ${seen.size} trainingen", t::show,
                dots = remember(seen) { seen.map { Dot(x(it.at), it.value) } }, flip = t.isPace, minSpan = t.minSpan, ends = Fmt.date(from) to "vandaag", chosen = chosen, choose = { chosen = it },
            )
            Soft("Elk punt is een training, de lijn het gemiddelde van vijf. Tik een punt aan om het af te lezen.")
        }
        if (pick != null) OutlinedButton({ open(pick.at) }, Modifier.fillMaxWidth()) { Text("Bekijk deze training") }
        Title("Wat zegt dit?")
        Soft(t.about, Modifier.padding(bottom = 24.dp))
    }
}
