package nl.corunner.data

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Klein logboek (logboek.txt) over de verbinding met de sensoren, om problemen achteraf te begrijpen. Zonder plaatsen. */
class EventLog(context: Context) {
    private val file = File(context.filesDir, "logboek.txt")

    fun add(text: String) {
        Log.i("Corunner", text)
        try {
            if (file.length() > MAX_BYTES) file.writeText(file.readText().takeLast(MAX_BYTES / 2).substringAfter('\n'))
            file.appendText("${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)} $text\n")
        } catch (e: IOException) {
            Log.w("Corunner", "Logboek", e)
        }
    }

    private companion object {
        const val MAX_BYTES = 64_000
    }
}
