package nl.corunner.link

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import app.haaik.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.corunner.gedeeld.BuildConfig
import nl.corunner.shared.UpdateInfo
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Werkt de app bij, op de gsm en op het horloge, elk voor zich. Kijkt enkel als je erom vraagt. Android neemt een nieuwe versie alleen aan
 * met dezelfde ondertekensleutel, en laat dan al je trainingen en instellingen staan.
 */
object Updater {
    sealed interface Step {
        data object Idle : Step
        data class Busy(val what: String) : Step
        data object Newest : Step
        data class Available(val info: UpdateInfo) : Step

        /** Je toestel moet eerst toestaan dat Corunner apps installeert. */
        data class Allow(val info: UpdateInfo) : Step

        /** Android wil eerst je ja. De vraag is op een horloge snel weggeveegd, dus ze kan opnieuw. */
        data class Confirm(val question: Intent) : Step
        data class Failed(val why: String) : Step
    }

    private val flow = MutableStateFlow<Step>(Step.Idle)
    val step: StateFlow<Step> = flow

    /** Leeft zo lang als de app: weggaan uit Instellingen stopt een download niet. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Welke app dit is: in versie.json staat de gsm-app apart. Null is het horloge. */
    var part: String? = null

    /** Waarom installeren nu niet mag, of null. Installeren sluit de app. */
    var refuse: () -> String? = { null }

    /** Stopt met een uitleg die je op het scherm mag lezen. */
    private class Stop(val why: String) : Exception(why)

    fun check(context: Context) = run("Even kijken…") {
        val app = context.applicationContext
        val text = net("Geen verbinding. Probeer straks opnieuw.") { Net.get(null, "$REPO/releases/latest/download/versie.json", maxBytes = 64_000) }
            ?: throw Stop("Er staat nog geen versie klaar.")
        val info = UpdateInfo.parse(String(text), REPO, part) ?: throw Stop("De versie op de downloadpagina is niet leesbaar.")
        if (info.code > app.installed()) Step.Available(info) else Step.Newest
    }

    fun install(context: Context, info: UpdateInfo) {
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            flow.value = Step.Allow(info)
            return
        }
        run("Downloaden…") {
            mayInstall()
            val bytes = net("De download is afgebroken. Probeer opnieuw.") { Net.get(null, info.apk, 60_000, info.size) } ?: throw Stop("Deze versie is niet te downloaden.")
            flow.value = Step.Busy("Installeren…")
            withContext(Dispatchers.IO) {
                verify(app, bytes, info)
                mayInstall()
                commit(app, bytes)
            }
            // Android antwoordt aan [UpdateReceiver].
            flow.value
        }
    }

    /** Opent de instelling "onbekende apps installeren" voor Corunner; niet elk horloge heeft dat scherm. */
    fun allow(context: Context) {
        val screen = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(screen) }.isFailure) fail("Je toestel heeft geen scherm om dit toe te staan. Zet de nieuwe versie erop vanaf een computer.")
    }

    fun ask(context: Context, question: Intent) {
        flow.value = Step.Confirm(question)
        if (runCatching { context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) fail("Je toestel kan de vraag van Android niet tonen.")
    }

    internal fun fail(why: String) {
        flow.value = Step.Failed(why)
    }

    internal fun done() {
        flow.value = Step.Newest
    }

    private fun run(what: String, block: suspend () -> Step) {
        if (flow.value is Step.Busy) return
        flow.value = Step.Busy(what)
        scope.launch {
            try {
                flow.value = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Corunner", "Bijwerken mislukt", e)
                fail((e as? Stop)?.why ?: "Bijwerken lukt nu niet.")
            }
        }
    }

    private suspend fun <T> net(why: String, block: () -> T): T = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: IOException) {
        Log.w("Corunner", "Bijwerken: ${e.message}")
        throw Stop(why)
    }

    private fun mayInstall() {
        refuse()?.let { throw Stop(it) }
    }

    /** Wat er bij de knop hoort te staan. */
    fun explain(step: Step, version: String): String = when (step) {
        is Step.Available -> "Je hebt $version. De app sluit bij het installeren; je trainingen blijven."
        is Step.Allow -> "Sta eerst toe dat Corunner apps installeert, en kom dan terug."
        is Step.Failed -> step.why
        is Step.Newest -> "Corunner $version is de nieuwste versie."
        else -> "Corunner $version"
    }

    private fun Context.installed() = packageManager.getPackageInfo(packageName, 0).longVersionCode

    /** Android kijkt dit ook na, maar hier kunnen we nog zeggen wat er scheelt. */
    private fun verify(app: Context, bytes: ByteArray, info: UpdateInfo) {
        val sum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (bytes.size != info.size || sum != info.sha256) throw Stop("De download is beschadigd. Probeer opnieuw.")
        val file = File(app.cacheDir, "bijwerken.apk")
        try {
            file.writeBytes(bytes)
            val pm = app.packageManager
            val new = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            if (new == null || new.packageName != app.packageName || new.longVersionCode != info.code) throw Stop("Dit is niet de juiste versie. Probeer later opnieuw.")
            val theirs = new.signingInfo?.apkContentsSigners?.toSet().orEmpty()
            val ours = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.toSet().orEmpty()
            // Sommige toestellen geven de sleutel van een bestand niet; dan beslist Android zelf.
            if (theirs.isNotEmpty() && ours.isNotEmpty() && theirs != ours) throw Stop(OTHER_KEY)
        } catch (e: IOException) {
            throw Stop("Te weinig plaats op je toestel.")
        } finally {
            file.delete()
        }
    }

    private fun commit(app: Context, bytes: ByteArray) {
        val installer = app.packageManager.packageInstaller
        // Een eerdere poging die bleef hangen; haar antwoord telt niet meer.
        remember(app, NONE)
        installer.mySessions.forEach { old -> runCatching { installer.abandonSession(old.sessionId) } }
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(bytes.size.toLong())
            // Een app mag zichzelf bijwerken zonder extra vraag; Android kan ze toch nog stellen.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        remember(app, id)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("corunner.apk", 0, bytes.size.toLong()).use {
                    it.write(bytes)
                    session.fsync(it)
                }
                // Aanpasbaar: Android vult zijn antwoord aan.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(app, id, Intent(app, UpdateReceiver::class.java), flags).intentSender)
            }
        } catch (e: Exception) {
            remember(app, NONE)
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    // Op schijf: Android kan de app herstarten terwijl zijn vraag nog openstaat.
    private fun prefs(context: Context) = context.getSharedPreferences("bijwerken", Context.MODE_PRIVATE)

    private fun remember(context: Context, id: Int) {
        prefs(context).edit().putInt("sessie", id).commit()
    }

    internal fun current(context: Context, id: Int) = id != NONE && prefs(context).getInt("sessie", NONE) == id

    internal const val NONE = -1
    internal const val OTHER_KEY = "Deze versie heeft een andere sleutel. Verwijder Corunner niet: dan ben je je trainingen op dit toestel kwijt."
    private const val REPO = BuildConfig.UPDATES
}

/** Het antwoord van Android op een installatie. Lukt ze, dan is de app intussen vervangen. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Updater.current(context, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, Updater.NONE))) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val question = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (question != null) Updater.ask(context, question) else Updater.fail("Je toestel kan de vraag van Android niet tonen.")
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.done()
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.fail("Niet bijgewerkt: de installatie is geannuleerd.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Updater.fail(Updater.OTHER_KEY)
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.fail("Te weinig plaats op je toestel.")
            else -> {
                Log.w("Corunner", "Installeren mislukt: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Updater.fail("Installeren is mislukt. Je oude versie werkt nog.")
            }
        }
    }
}
