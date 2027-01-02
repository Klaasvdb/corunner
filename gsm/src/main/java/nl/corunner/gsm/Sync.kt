package nl.corunner.gsm

import android.util.Log
import app.haaik.core.Brand
import app.haaik.data.Net
import app.haaik.data.RouteStore
import app.haaik.data.attempt
import app.haaik.data.writeSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.corunner.plan.Routine
import nl.corunner.shared.WorkoutSummary
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Hoe het met de synchronisatie staat. [sent] onthoudt per stuk wat de server al heeft. */
data class SyncState(val key: String? = null, val who: String = "", val version: Long = 0, val kinds: Int = KINDS, val sent: Map<String, String> = emptyMap(), val okAt: Long = 0, val problem: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("sleutel", key ?: JSONObject.NULL).put("wie", who).put("versie", version).put("soorten", kinds).put("verstuurd", JSONObject(sent as Map<*, *>)).put("gelukt", okAt)

    companion object {
        /** Schema, trainingen, routes, (sinds 0.6.2) oefeningen en (sinds 0.6.3) hun figuurtjes. */
        private const val KINDS = 5

        /** Een oudere app sloeg over wat ze nog niet kende. Daarom halen we na zo'n update alles nog eens op. */
        fun fromJson(o: JSONObject) = o.getJSONObject("verstuurd").let { v ->
            SyncState(if (o.isNull("sleutel")) null else o.getString("sleutel"), o.getString("wie"), if (o.optInt("soorten", 3) < KINDS) 0 else o.getLong("versie"), KINDS, v.keys().asSequence().associateWith { v.getString(it) }, o.getLong("gelukt"))
        }
    }
}

/** De code die je op de website intikt om deze gsm te koppelen. */
class Pairing(val code: String, val poll: String)

/**
 * Houdt schema, trainingen en routes gelijk met je eigen server. Per stuk wint de laatste wijziging. De sleutel en je
 * vertrekpunten gaan nooit mee, ook niet in de back-up van Google.
 */
class Sync(private val phone: GsmApp) {
    private val file = File(phone.noBackupFilesDir, "sync.json")
    private val lock = Mutex()
    private val flow = MutableStateFlow<SyncState?>(null)
    val state: StateFlow<SyncState?> = flow
    private var waiting: Job? = null

    private class Piece(val data: JSONObject?, val at: Long) {
        val hash = if (data == null) GONE else MessageDigest.getInstance("SHA-256").digest(data.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private class Refused(val code: Int, text: String) : IOException(text)

    suspend fun load(): SyncState = flow.value ?: withContext(Dispatchers.IO) {
        runCatching { SyncState.fromJson(JSONObject(file.readText())) }.getOrDefault(SyncState())
    }.also { flow.value = it }

    private suspend fun keep(s: SyncState) {
        withContext(Dispatchers.IO) { file.writeSafely(s.toJson().toString().toByteArray()) }
        flow.value = s
    }

    /** Enkele seconden na de laatste wijziging, zodat een reeks wijzigingen in een keer gaat. */
    fun soon() {
        waiting?.cancel()
        waiting = phone.scope.launch {
            if (load().key == null) return@launch
            delay(3000)
            // Wat al bezig is, laten we uitlopen, ook als er intussen iets nieuws bijkomt.
            phone.scope.launch { attempt { run() } }
        }
    }

    // --- Koppelen ---

    suspend fun pair(): Pairing = call("POST", "/api/koppel/start", JSONObject(), null).let { Pairing(it.getString("code"), it.getString("poll")) }

    /** Waar zodra je de code op de website hebt ingetikt. */
    suspend fun paired(p: Pairing): Boolean {
        val o = call("GET", "/api/koppel/status?poll=" + p.poll, null, null)
        if (o.optBoolean("wacht")) return false
        lock.withLock { keep(SyncState(o.getString("sleutel"), o.getString("wie"))) }
        soon()
        return true
    }

    suspend fun leave() = lock.withLock { keep(SyncState()) }

    // --- Gelijk zetten ---

    suspend fun run(): Boolean = lock.withLock {
        val start = load()
        val key = start.key ?: return false
        if (!Net.online(phone)) return false
        val r = attempt {
            // Eerst ophalen: een nieuwe, lege gsm mag de server niet overschrijven.
            exchange(key, emptyList())
            val local = pieces()
            val sent = load().sent
            val gone = sent.keys.filter { it.startsWith("route/") && it !in local && sent[it] != GONE }.associateWith { Piece(null, System.currentTimeMillis()) }
            val todo = (local + gone).filter { (k, p) -> p.hash != sent[k] && !(p.data == null && k !in sent) }.toList()
            var batch = ArrayList<Pair<String, Piece>>()
            var size = 0
            for (t in todo) {
                val n = t.second.data?.toString()?.length ?: 0
                if (batch.isNotEmpty() && (size + n > 2_000_000 || batch.size >= 100)) {
                    exchange(key, batch)
                    batch = ArrayList()
                    size = 0
                }
                batch.add(t)
                size += n
            }
            if (batch.isNotEmpty()) exchange(key, batch)
        }
        val e = r.exceptionOrNull()
        if (e != null) Log.w("Corunner", "Synchroniseren mislukt: ${e.message}")
        val now = load()
        keep(
            when {
                e == null -> now.copy(okAt = System.currentTimeMillis(), problem = null)
                e is Refused && e.code == 401 -> SyncState(problem = "Deze gsm is niet meer gekoppeld.")
                else -> now.copy(problem = if (e is Refused) "De server weigert: ${e.message}" else "De server is nu niet bereikbaar.")
            },
        )
        e == null
    }

    private suspend fun exchange(key: String, batch: List<Pair<String, Piece>>) {
        var out = batch
        while (true) {
            val body = JSONObject().put("sinds", load().version).put("stukken", JSONArray().also { a ->
                out.forEach { (k, p) -> a.put(JSONObject().put("soort", k.substringBefore('/')).put("id", k.substringAfter('/')).put("gewijzigd", p.at).put("weg", p.data == null).put("data", p.data ?: JSONObject.NULL)) }
            })
            val o = call("POST", "/api/sync", body, key)
            val sent = load().sent + out.associate { (k, p) -> k to p.hash }
            keep(load().copy(sent = sent))
            val a = o.getJSONArray("stukken")
            for (i in 0 until a.length()) take(a.getJSONObject(i))
            keep(load().copy(version = o.getLong("versie")))
            if (!o.getBoolean("meer")) return
            out = emptyList()
        }
    }

    /** Alles wat hier staat en mee mag. */
    private suspend fun pieces(): Map<String, Piece> = withContext(Dispatchers.IO) {
        val keys = listOf(PLAN, ROUTINE) + phone.trainings.known().map { "training/$it" } + phone.routes.load().map { "route/${it.id}" }
        keys.mapNotNull { k -> piece(k)?.let { k to it } }.toMap()
    }

    private suspend fun piece(k: String): Piece? = withContext(Dispatchers.IO) {
        val id = k.substringAfter('/')
        when (k.substringBefore('/')) {
            "schema" -> phone.plans.load().takeIf { it.plan != null || it.verdicts.isNotEmpty() }?.let { Piece(it.toJson(), File(phone.filesDir, "schema.json").lastModified()) }
            "oefeningen" -> phone.routine.load().takeIf { phone.routine.file.exists() }?.let { Piece(it.toJson(), phone.routine.file.lastModified()) }
            "training" -> phone.trainings.load().firstOrNull { "${it.startEpochMs}" == id }?.let { Piece(it.toJson(), File(phone.filesDir, "trainingen/$id.json").lastModified()) }
                ?: if (id.toLongOrNull() in phone.trainings.wiped()) Piece(null, System.currentTimeMillis()) else null
            "route" -> phone.routes.get(id)?.let { Piece(RouteStore.write(it), File(phone.filesDir, "routes/$id.json").lastModified()) }
            else -> null
        }
    }

    /** Neemt een stuk van de server over, tenzij je het hier intussen zelf nog veranderde. */
    private suspend fun take(o: JSONObject) {
        val kind = o.getString("soort")
        val id = o.getString("id")
        val k = "$kind/$id"
        val gone = o.getBoolean("weg")
        val mine = piece(k)
        if (mine != null && mine.hash != load().sent[k] && mine.at > o.getLong("gewijzigd")) return
        when (kind) {
            "training" -> if (gone) phone.trainings.delete(id.toLong()) else phone.trainings.receive(WorkoutSummary.fromJson(o.getJSONObject("data")).takeIf { "${it.startEpochMs}" == id } ?: return)
            "route" -> if (gone) phone.routes.delete(id) else phone.routes.save(RouteStore.read(o.getJSONObject("data")).takeIf { it.id == id && RouteStore.validId(id) } ?: return)
            "schema" -> {
                if (gone) return
                val d = PlanData.fromJson(o.getJSONObject("data"))
                phone.plans.update { d }
                phone.scope.launch { attempt { phone.refresh() } }
            }
            "oefeningen" -> {
                if (gone) return
                val r = Routine.fromJson(o.getJSONObject("data"))
                phone.routine.update { r }
                phone.scope.launch { attempt { phone.refresh() } }
            }
            else -> return
        }
        keep(load().copy(sent = load().sent + (k to (piece(k)?.hash ?: GONE))))
    }

    private suspend fun call(method: String, path: String, body: JSONObject?, key: String?): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(SERVER + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            // Een omleiding zou naar een aanmeldpagina gaan, en daar hoort de sleutel niet.
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", Brand.userAgent)
            if (key != null) c.setRequestProperty("Authorization", "Bearer $key")
            if (body != null) {
                val bytes = body.toString().toByteArray()
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { with(Net) { String(it.readLimited(20_000_000)) } }.orEmpty()
            val o = runCatching { JSONObject(text) }.getOrNull()
            if (code != 200 || o == null) {
                // Enkel een antwoord van onze eigen server telt als weigering; de rest is gewoon even stuk.
                if (o?.has("fout") == true) throw Refused(code, o.getString("fout"))
                throw IOException("Server antwoordt $code")
            }
            o
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val SERVER = BuildConfig.SERVER
        private const val GONE = "weg"
        private const val PLAN = "schema/schema"
        private const val ROUTINE = "oefeningen/oefeningen"
    }
}
