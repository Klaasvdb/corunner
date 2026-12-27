package nl.corunner.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import nl.corunner.plan.Session
import nl.corunner.plan.WatchPlan
import java.io.File
import java.time.LocalDate

/** De trainingen van de komende week, zoals de gsm ze stuurde. Werkt dus ook als de gsm thuis blijft. */
object PlanCopy {
    private val state = MutableStateFlow<WatchPlan?>(null)
    val plan: StateFlow<WatchPlan?> = state

    private fun file(context: Context) = File(context.filesDir, "schema.json")

    suspend fun load(context: Context): WatchPlan? = state.value ?: withContext(Dispatchers.IO) {
        runCatching { WatchPlan.read(file(context).readText()) }.getOrNull()
    }.also { state.value = it }

    suspend fun save(context: Context, text: String) {
        val old = load(context)
        val new = WatchPlan.read(text)
        withContext(Dispatchers.IO) {
            val tmp = File(context.filesDir, "schema.json.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file(context))) throw java.io.IOException("Schema bewaren mislukt")
        }
        state.value = new
        // Enkel als de gsm een andere waarde stuurt: wat je op het horloge zelf instelt, blijft anders staan.
        if (new.maxHr > 0 && new.maxHr != old?.maxHr) SettingsRepository(context).update { it.copy(maxHr = new.maxHr) }
    }

    /** De training van vandaag, tenzij je ze al liep. */
    suspend fun today(context: Context): Session? {
        val s = load(context)?.sessions?.firstOrNull { it.date == LocalDate.now() } ?: return null
        return s.takeIf { WorkoutHistory(context).load().none { w -> w.sessionId == s.id } }
    }
}
