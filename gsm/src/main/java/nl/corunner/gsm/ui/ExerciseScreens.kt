package nl.corunner.gsm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.corunner.gsm.phone
import nl.corunner.plan.Exercise
import nl.corunner.plan.Motion
import nl.corunner.plan.Routine
import java.time.LocalDate

/** Je oefeningen; null zolang er nog niet gelezen is. */
@Composable
fun rememberRoutine(): Routine? {
    val phone = LocalContext.current.phone
    val r by phone.routine.data.collectAsState()
    LaunchedEffect(Unit) { phone.routine.load() }
    return r
}

@Composable
fun ExercisesScreen(back: () -> Unit) {
    val context = LocalContext.current
    val routine = rememberRoutine() ?: return Page("Oefeningen", back) { }
    val plan by context.phone.plans.data.collectAsState()
    LaunchedEffect(Unit) { context.phone.plans.load() }
    val today = LocalDate.now()
    // Wat je nu al afvinkte. Morgen begint een schone lijst.
    var ticked by rememberSaveable("$today") { mutableStateOf(listOf<String>()) }
    var editing by remember { mutableStateOf<Int?>(null) }
    fun change(edit: (Routine) -> Routine) = context.phone.scope.launch { context.phone.changeRoutine(edit) }
    Page("Oefeningen", back) { p ->
        Column(Modifier.padding(p).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
            val did = today in routine.done
            if (routine.list.isEmpty()) Text("Zet hier je oefeningen, bijvoorbeeld die van je kinesist. Ze komen op vaste dagen in je schema, met een herinnering.")
            else {
                Text("Op welke dagen?", Modifier.padding(top = 4.dp))
                Days(routine.days) { d -> change { it.copy(days = if (d in it.days) it.days - d else it.days + d) } }
                Soft(if (did) "Vandaag gedaan. Goed bezig!" else if (routine.open(today)) "Vandaag aan de beurt." else "Vandaag niet gepland. Doe je ze toch, dan telt dat voor deze week.")
            }
            routine.list.forEachIndexed { i, e ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
                        Checkbox(did || e.name in ticked, { on -> ticked = if (on) ticked + e.name else ticked - e.name }, Modifier.semantics { contentDescription = "${e.name} gedaan" }, enabled = !did)
                        Column(Modifier.weight(1f).clickable(onClickLabel = "Wijzig") { editing = i }.padding(top = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Top) {
                                Text(e.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Wijzig", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                            }
                            val motion = remember(e.motion) { Motion.of(e.motion) }
                            motion?.let { MotionView(it, e.name, did || e.name in ticked, Modifier.padding(vertical = 8.dp)) }
                            if (e.dose.isNotBlank()) Text(e.dose, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            if (e.how.isNotBlank()) Text(e.how, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
                            if (e.harder.isNotBlank()) Soft("Zwaarder: ${e.harder}", Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            OutlinedButton({ editing = routine.list.size }, Modifier.fillMaxWidth()) { Text("Voeg een oefening toe") }
            if (routine.list.isNotEmpty()) {
                if (did) OutlinedButton({ change { it.toggle(today) } }, Modifier.fillMaxWidth()) { Text("Toch niet gedaan vandaag") }
                else GlowButton("Klaar voor vandaag") {
                    change { it.copy(done = it.done + today) }
                    ticked = emptyList()
                }
                if (routine.tip.isNotBlank()) Soft(routine.tip, Modifier.padding(top = 8.dp))
            }
        }
    }
    editing?.let { i ->
        Edit(routine.list.getOrNull(i), { editing = null }, { change { it.copy(list = it.list.filterIndexed { n, _ -> n != i }) } }) { e ->
            change { r ->
                // Bij je eerste oefening kiest de app twee dagen die bij je loopweek passen; daarna beslis jij.
                val days = if (r.list.isEmpty() && r.days.isEmpty()) Routine.suggest(plan?.plan?.sessions.orEmpty().filter { it.date >= today }) else r.days
                r.copy(days = days, list = if (i < r.list.size) r.list.mapIndexed { n, old -> if (n == i) e else old } else r.list + e)
            }
        }
    }
}

@Composable
private fun Edit(old: Exercise?, close: () -> Unit, wipe: () -> Unit, save: (Exercise) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var dose by rememberSaveable { mutableStateOf(old?.dose.orEmpty()) }
    var how by rememberSaveable { mutableStateOf(old?.how.orEmpty()) }
    var harder by rememberSaveable { mutableStateOf(old?.harder.orEmpty()) }
    AlertDialog(close, {
        TextButton({
            save(Exercise(name.trim(), dose.trim(), how.trim(), harder.trim(), old?.motion))
            close()
        }, enabled = name.isNotBlank()) { Text("Bewaar") }
    }, dismissButton = {
        Row {
            if (old != null) TextButton({
                wipe()
                close()
            }) { Text("Wis") }
            TextButton(close) { Text("Toch niet") }
        }
    }, title = { Text(if (old == null) "Nieuwe oefening" else "Oefening wijzigen") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Naam") }, singleLine = true)
            OutlinedTextField(dose, { dose = it }, label = { Text("Hoeveel") }, placeholder = { Text("3 × 12 per been") })
            OutlinedTextField(how, { how = it }, label = { Text("Waar let je op?") })
            OutlinedTextField(harder, { harder = it }, label = { Text("Later zwaarder door…") })
        }
    })
}
