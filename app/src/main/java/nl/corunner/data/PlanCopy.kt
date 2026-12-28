package nl.corunner.data

import app.haaik.data.writeSafely
import android.content.Context
import app.haaik.core.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import nl.corunner.corunner
import nl.corunner.plan.Alerts
import nl.corunner.plan.Session
import nl.corunner.plan.WatchPlan
import nl.corunner.tile.TodayTile
import java.io.File
import java.time.LocalDate

/** Wat er vandaag op het programma staat. */
class Today(
    val date: LocalDate,
    /** De training van vandaag die nog moet, of null: dan is het rust, of je liep al. */
    val session: Session?,
    val ran: Boolean,
    /** De eerstvolgende training na vandaag. */
    val next: Session?,
    val week: List<Session>,
    val done: Set<String>,
    val planned: Boolean,
) {
    val nextDay get() = next?.let { if (it.date == date.plusDays(1)) "Morgen" else DAYS[it.date.dayOfWeek.value - 1] }

    companion object {
        val DAYS = listOf("Maandag", "Dinsdag", "Woensdag", "Donderdag", "Vrijdag", "Zaterdag", "Zondag")
    }
}

/** De trainingen van deze en volgende week, zoals de gsm ze stuurde. Werkt dus ook als de gsm thuis blijft. */
object PlanCopy {
    private val state = MutableStateFlow<WatchPlan?>(null)
    val plan: StateFlow<WatchPlan?> = state

    /** De lus die je op het horloge koos, voor de eerstvolgende training. Leeg betekent: zonder lus. */
    val pick = MutableStateFlow<String?>(null)

    private fun file(context: Context) = File(context.filesDir, "schema.json")

    suspend fun load(context: Context): WatchPlan? = state.value ?: withContext(Dispatchers.IO) {
        runCatching { WatchPlan.read(file(context).readText()) }.getOrNull()
    }.also { state.value = it }

    suspend fun save(context: Context, text: String) {
        val old = load(context)
        val new = WatchPlan.read(text)
        withContext(Dispatchers.IO) { file(context).writeSafely(text.encodeToByteArray()) }
        if (new.loops != old?.loops) pick.value = null
        state.value = new
        // Enkel als de gsm een andere waarde stuurt: wat je op het horloge zelf instelt, blijft anders staan.
        if (new.maxHr > 0 && new.maxHr != old?.maxHr) SettingsRepository(context).update { it.copy(maxHr = new.maxHr) }
        TodayTile.refresh(context)
    }

    suspend fun alerts(context: Context): Alerts = load(context)?.alerts ?: Alerts()

    suspend fun today(context: Context): Today {
        val p = load(context)
        val now = LocalDate.now()
        val done = p?.done.orEmpty() + WorkoutHistory(context).load().mapNotNull { it.sessionId }
        val s = p?.on(now)
        return Today(now, s?.takeIf { it.id !in done }, s != null && s.id in done, p?.next(now.plusDays(1), done), p?.week(now).orEmpty(), done, p != null && p.sessions.isNotEmpty())
    }

    /** De lus voor deze training: wat je hier koos, anders wat je op de gsm koos. */
    suspend fun routeFor(context: Context, session: Session?): Route? {
        val chosen = pick.value
        if (chosen != null) return if (chosen.isEmpty()) null else context.corunner.routes.get(chosen)
        return context.corunner.routes.get(load(context)?.loops?.get(session?.id ?: return null))
    }
}
