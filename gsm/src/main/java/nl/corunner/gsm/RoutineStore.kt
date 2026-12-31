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
import nl.corunner.plan.Routine
import org.json.JSONObject
import java.io.File

/** Je oefeningen, in een eigen bestand: ze blijven staan als je een nieuw loopschema maakt. */
class RoutineStore(context: Context) {
    val file = File(context.filesDir, "oefeningen.json")
    private val lock = Mutex()
    private val state = MutableStateFlow<Routine?>(null)

    /** Null zolang er nog niet gelezen is. */
    val data: StateFlow<Routine?> = state

    suspend fun load(): Routine = lock.withLock { read() }

    private suspend fun read(): Routine = state.value ?: withContext(Dispatchers.IO) {
        if (!file.exists()) Routine() else try {
            Routine.fromJson(JSONObject(file.readText()))
        } catch (e: Exception) {
            // Onleesbaar: opzijzetten in plaats van overschrijven.
            Log.e("Corunner", "${file.name} is beschadigd", e)
            file.renameTo(File("${file.path}.stuk"))
            Routine()
        }
    }.also { state.value = it }

    suspend fun update(change: (Routine) -> Routine) = lock.withLock {
        val new = change(read())
        withContext(Dispatchers.IO) { file.writeSafely(new.toJson().toString().toByteArray()) }
        state.value = new
    }
}
