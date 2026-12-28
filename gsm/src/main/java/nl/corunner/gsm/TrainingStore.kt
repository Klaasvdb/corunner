package nl.corunner.gsm

import android.content.Context
import android.util.Log
import app.haaik.data.writeSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.corunner.shared.WorkoutSummary
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Alle trainingen op de gsm, een bestand per training. Het horloge bewaart er maar honderd, hier blijven ze allemaal. */
class TrainingStore(context: Context) {
    private val dir = File(context.filesDir, "trainingen")
    private val wiped = File(context.filesDir, "gewiste-trainingen.json")
    private val lock = Mutex()
    private val state = MutableStateFlow<List<WorkoutSummary>?>(null)

    /** Nieuwste eerst; null zolang er nog niet gelezen is. */
    val trainings: StateFlow<List<WorkoutSummary>?> = state

    suspend fun load(): List<WorkoutSummary> = lock.withLock { read() }

    private suspend fun read(): List<WorkoutSummary> = state.value ?: withContext(Dispatchers.IO) {
        dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { f ->
            try {
                WorkoutSummary.fromJson(JSONObject(f.readText()))
            } catch (e: Exception) {
                // Onleesbaar: opzijzetten in plaats van wissen.
                Log.e("Corunner", "${f.name} is beschadigd", e)
                f.renameTo(File("${f.path}.stuk"))
                null
            }
        }.sortedByDescending { it.startEpochMs }
    }.also { state.value = it }

    /** Wat je hier wiste, komt niet terug van het horloge. */
    suspend fun receive(w: WorkoutSummary) = lock.withLock {
        val all = read()
        if (w.demo || w.startEpochMs in readWiped()) return@withLock
        withContext(Dispatchers.IO) { File(dir, "${w.startEpochMs}.json").writeSafely(w.toJson().toString().toByteArray()) }
        state.value = (all.filter { it.startEpochMs != w.startEpochMs } + w).sortedByDescending { it.startEpochMs }
    }

    suspend fun delete(start: Long) = lock.withLock {
        val all = read()
        val gone = readWiped() + start
        withContext(Dispatchers.IO) {
            // Eerst onthouden, dan wissen: valt de app ertussen uit, dan komt de training hoogstens nog eens in beeld.
            wiped.writeSafely(JSONArray(gone.sorted()).toString().toByteArray())
            File(dir, "$start.json").delete()
        }
        state.value = all.filter { it.startEpochMs != start }
    }

    /** Alles wat het horloge niet meer hoeft te sturen. */
    suspend fun known(): Set<Long> = lock.withLock { read().map { it.startEpochMs }.toSet() + readWiped() }

    /** Wat je hier wiste, zodat het ook op de server verdwijnt. */
    suspend fun wiped(): Set<Long> = lock.withLock { readWiped() }

    private suspend fun readWiped(): Set<Long> = withContext(Dispatchers.IO) {
        if (!wiped.exists()) emptySet() else runCatching { JSONArray(wiped.readText()).let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() } }.getOrDefault(emptySet())
    }
}
