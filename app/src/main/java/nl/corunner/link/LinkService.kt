package nl.corunner.link

import android.util.Log
import app.haaik.data.Link
import app.haaik.data.RouteStore
import app.haaik.data.attempt
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking
import nl.corunner.corunner
import nl.corunner.data.PlanCopy
import nl.corunner.data.WorkoutHistory
import org.json.JSONObject

/** Wordt enkel gewekt als de gsm iets vraagt of een nieuw schema stuurt. */
class LinkService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val items = events.filter { it.type == DataEvent.TYPE_CHANGED }.map { it.dataItem.freeze() }
        runBlocking {
            items.filter { it.uri.path.orEmpty().startsWith(Link.ROUTE) }.forEach { i -> attempt { receive(i) } }
            items.lastOrNull { it.uri.path == RunLink.SCHEMA }?.let { i -> attempt { RunLink.schema(i)?.let { PlanCopy.save(applicationContext, it) } } }
        }
    }

    /** Een lus met de kaart eromheen, zodat ze ook zonder gsm en zonder bereik werkt. */
    private suspend fun receive(item: DataItem) {
        val text = Link.unzip(Link.open(this, item, "route") ?: return)
        val route = RouteStore.read(JSONObject(text))
        if (!RouteStore.validId(route.id) || route.line.size < 2) return
        // Zonder kaart blijft de lus zelf bruikbaar.
        Link.open(this, item, "kaart")?.let { pack -> attempt { corunner.maps.unpack(pack) } }
        corunner.routes.save(route)
        corunner.routes.load().drop(MAX_ROUTES).forEach { corunner.routes.delete(it.id) }
        // Wissen betekent: aangekomen.
        Link.done(this, item.uri)
        Log.i("Corunner", "Lus ontvangen")
    }

    private companion object {
        const val MAX_ROUTES = 25
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != RunLink.ASK) return
        runBlocking {
            attempt {
                val known = RunLink.known(event.data)
                val missing = WorkoutHistory(applicationContext).load().filter { !it.demo && it.startEpochMs !in known }
                missing.forEach { w -> attempt { RunLink.send(this@LinkService, w) } }
                Log.i("Corunner", "Gsm vroeg trainingen: ${missing.size} verstuurd")
            }
        }
    }
}
