package nl.corunner.gsm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.IntentCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.haaik.core.Gpx
import app.haaik.core.GpxException
import app.haaik.data.RouteStore
import app.haaik.data.attempt
import nl.corunner.gsm.ui.AlertsScreen
import nl.corunner.gsm.ui.DiscoverScreen
import nl.corunner.gsm.ui.SyncScreen
import nl.corunner.gsm.ui.Glyph
import nl.corunner.gsm.ui.CorunnerTheme
import nl.corunner.gsm.ui.EvolutionScreen
import nl.corunner.gsm.ui.ExercisesScreen
import nl.corunner.gsm.ui.TrendScreen
import nl.corunner.plan.Trend
import nl.corunner.gsm.ui.PlanScreen
import nl.corunner.gsm.ui.PlanSettingsScreen
import nl.corunner.gsm.ui.PlanSetupScreen
import nl.corunner.gsm.ui.SessionScreen
import nl.corunner.gsm.ui.TrainingScreen
import nl.corunner.gsm.ui.TrainingsScreen
import nl.corunner.gsm.ui.RouteScreen
import nl.corunner.gsm.ui.RoutesScreen
import nl.corunner.gsm.ui.LocalSettings
import nl.corunner.gsm.ui.SettingsScreen
import nl.corunner.gsm.ui.WatchScreen
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val incoming = MutableStateFlow<Uri?>(null)
    private val session = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) take(intent)
        setContent { CorunnerTheme { Frame(incoming, session) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(i: Intent) {
        session.value = i.getStringExtra(SESSION)
        incoming.value = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }?.takeIf { it.scheme == "content" }
    }

    companion object {
        const val SESSION = "sessie"

        /** In plaats van een training: je oefeningen. */
        const val EXERCISES = "oefeningen"
    }
}

/** Leest een gpx-bestand en bewaart het als route; geeft het id terug. */
suspend fun importGpx(context: Context, uri: Uri): String? {
    val r = attempt {
        withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Bestand niet leesbaar")
            input.use { Gpx.read(it, RouteStore.newId(), "Route") }
        }
    }
    r.exceptionOrNull()?.let { context.phone.notice.value = if (it is GpxException) it.message else "Dit bestand kan ik niet lezen" }
    val route = context.phone.elevation.fill(r.getOrNull() ?: return null)
    context.phone.routes.save(route)
    return route.id
}

private class Tab(val path: String, val label: String, val icon: Int)

private val TABS = listOf(
    Tab("schema", "Schema", R.drawable.ic_plan),
    Tab("kaart", "Kaart", R.drawable.ic_map), Tab("routes", "Routes", R.drawable.ic_route), Tab("trainingen", "Trainingen", R.drawable.ic_run), Tab("horloge", "Horloge", R.drawable.ic_watch),
)

@Composable
private fun Frame(incoming: MutableStateFlow<Uri?>, session: MutableStateFlow<String?>) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val bar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        context.phone.notice.filterNotNull().collect {
            context.phone.notice.value = null
            bar.currentSnackbarData?.dismiss()
            bar.showSnackbar(it)
        }
    }
    LaunchedEffect(Unit) {
        incoming.filterNotNull().collect { uri ->
            incoming.value = null
            importGpx(context, uri)?.let { nav.navigate("route/$it") }
        }
    }
    LaunchedEffect(Unit) {
        session.filterNotNull().collect {
            session.value = null
            nav.navigate(if (it == MainActivity.EXERCISES) "schema/oefeningen" else "sessie/$it") { launchSingleTop = true }
        }
    }
    val at by nav.currentBackStackEntryAsState()
    Scaffold(
        snackbarHost = { SnackbarHost(bar) },
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            val path = at?.destination?.route.orEmpty()
            NavigationBar {
                TABS.forEach { t ->
                    val on = path == t.path || t.path == "routes" && path.startsWith("route/") || t.path == "trainingen" && (path.startsWith("training/") || path.startsWith("evolutie")) ||
                        t.path == "schema" && (path.startsWith("sessie/") || path.startsWith("schema/"))
                    NavigationBarItem(on, {
                        // Instellingen hoort bij geen enkel tabblad en blijft er dus niet in hangen.
                        if (path.startsWith("instellingen")) nav.popBackStack("instellingen", true)
                        // De kaart ligt altijd onderaan.
                        if (t.path == "kaart") nav.popBackStack("kaart", false) else nav.navigate(t.path) {
                            popUpTo("kaart") { saveState = true }
                            launchSingleTop = true
                            restoreState = !on
                        }
                    }, { Glyph(t.icon, null) }, label = { Text(t.label) })
                }
            }
        },
    ) { p ->
        CompositionLocalProvider(LocalSettings provides { nav.navigate("instellingen") { launchSingleTop = true } }) { NavHost(nav, "kaart", Modifier.fillMaxSize().padding(p)) {
            composable("kaart") { DiscoverScreen({ nav.navigate("route/$it") }, { nav.navigate("sessie/$it") { launchSingleTop = true } }) }
            composable("schema") { PlanScreen({ nav.navigate("sessie/$it") }, { nav.navigate("schema/maken") }, { nav.navigate("schema/instellingen") }, { nav.navigate("schema/oefeningen") }) { nav.popBackStack("kaart", false) } }
            composable("schema/oefeningen") { ExercisesScreen { nav.popBackStack() } }
            composable("schema/maken") { PlanSetupScreen { nav.popBackStack("schema", false) } }
            composable("schema/instellingen") { PlanSettingsScreen({ nav.popBackStack() }, { nav.navigate("schema/oefeningen") }) { nav.navigate("instellingen/meldingen") } }
            composable("sessie/{id}") { e ->
                SessionScreen(e.arguments?.getString("id").orEmpty(), { nav.popBackStack() }, { nav.navigate("route/$it") }, { nav.navigate("training/$it") }) { nav.popBackStack("kaart", false) }
            }
            composable("routes") { RoutesScreen { nav.navigate("route/$it") } }
            composable("route/{id}") { e -> RouteScreen(e.arguments?.getString("id").orEmpty()) { nav.popBackStack() } }
            composable("evolutie") { EvolutionScreen({ nav.popBackStack() }) { nav.navigate("evolutie/${it.name}") } }
            composable("evolutie/{wat}") { e -> TrendScreen(Trend.valueOf(e.arguments?.getString("wat") ?: Trend.VO2.name), { nav.popBackStack() }) { nav.navigate("training/$it") } }
            composable("trainingen") { TrainingsScreen({ nav.navigate("evolutie") }) { nav.navigate("training/$it") } }
            composable("training/{id}") { e -> TrainingScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0) { nav.popBackStack() } }
            composable("horloge") { WatchScreen { nav.navigate("instellingen/meldingen") } }
            composable("instellingen") { SettingsScreen({ nav.popBackStack() }, { nav.navigate("instellingen/meldingen") }) { nav.navigate("instellingen/sync") } }
            composable("instellingen/meldingen") { AlertsScreen { nav.popBackStack() } }
            composable("instellingen/sync") { SyncScreen { nav.popBackStack() } }
        } }
    }
}
