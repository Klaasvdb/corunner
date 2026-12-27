package nl.corunner.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.corunner.shared.WorkoutSummary
import org.json.JSONArray
import java.io.File
import java.io.IOException

/** De laatste 100 trainingen in history.json, nieuwste eerst. */
class WorkoutHistory(context: Context) {
    private val file = File(context.filesDir, "history.json")

    suspend fun load(): List<WorkoutSummary> = withContext(Dispatchers.IO) { lock.withLock { read() } }

    suspend fun find(startEpochMs: Long): WorkoutSummary? = load().find { it.startEpochMs == startEpochMs }

    suspend fun add(summary: WorkoutSummary) = change { (listOf(summary) + it).take(MAX_ENTRIES) }

    suspend fun replace(summary: WorkoutSummary) = change { list -> list.map { if (it.startEpochMs == summary.startEpochMs) summary else it } }

    suspend fun delete(startEpochMs: Long) = change { list -> list.filter { it.startEpochMs != startEpochMs } }

    private suspend fun change(block: (List<WorkoutSummary>) -> List<WorkoutSummary>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val json = JSONArray().also { a -> block(read()).forEach { a.put(it.toJson()) } }
            // Eerst naar een tijdelijk bestand, zodat een crash de geschiedenis niet half overschrijft.
            val tmp = File(file.parentFile, "history.json.tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(file)) throw IOException("Geschiedenis bewaren mislukt")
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
