package nl.corunner.data

import android.content.Context
import app.haaik.data.writeSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.corunner.shared.WorkoutSummary
import org.json.JSONArray
import java.io.File

/** De laatste 100 trainingen in history.json, nieuwste eerst. */
class WorkoutHistory(context: Context) {
    private val file = File(context.filesDir, "history.json")

    suspend fun load(): List<WorkoutSummary> = withContext(Dispatchers.IO) { lock.withLock { read() } }

    suspend fun find(startEpochMs: Long): WorkoutSummary? = load().find { it.startEpochMs == startEpochMs }

    suspend fun add(summary: WorkoutSummary) = change { (listOf(summary) + it).take(MAX_ENTRIES) }

    /** In een keer lezen en schrijven: je oordeel en je hartslagherstel mogen elkaar niet overschrijven. */
    suspend fun edit(startEpochMs: Long, block: (WorkoutSummary) -> WorkoutSummary): WorkoutSummary? {
        var new: WorkoutSummary? = null
        change { list -> list.map { w -> if (w.startEpochMs == startEpochMs) block(w).also { new = it } else w } }
        return new
    }

    suspend fun delete(startEpochMs: Long) = change { list -> list.filter { it.startEpochMs != startEpochMs } }

    private suspend fun change(block: (List<WorkoutSummary>) -> List<WorkoutSummary>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val json = JSONArray().also { a -> block(read()).forEach { a.put(it.toJson()) } }
            // Eerst volledig naar de opslag, zodat een lege batterij de geschiedenis niet beschadigt.
            file.writeSafely(json.toString().encodeToByteArray())
        }
    }

    private fun read(): List<WorkoutSummary> {
        if (!file.exists()) return emptyList()
        return try {
            JSONArray(file.readText()).let { a -> List(a.length()) { WorkoutSummary.fromJson(a.getJSONObject(it)) } }
        } catch (e: org.json.JSONException) {
            // Onleesbaar: apart zetten in plaats van bij de volgende training overschrijven.
            file.renameTo(File(file.parentFile, "history-kapot-${System.currentTimeMillis()}.json"))
            emptyList()
        }
    }

    private companion object {
        const val MAX_ENTRIES = 100
        val lock = Mutex()
    }
}
