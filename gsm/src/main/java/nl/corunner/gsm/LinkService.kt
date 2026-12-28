package nl.corunner.gsm

import android.util.Log
import app.haaik.data.Link
import app.haaik.data.attempt
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import nl.corunner.link.RunLink

/** Ontvangt afgelopen trainingen van het horloge, ook als de app dicht is. */
class LinkService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val items = events.filter { it.type == DataEvent.TYPE_CHANGED }.map { it.dataItem.freeze() }
        runBlocking {
            for (item in items) attempt {
                if (!item.uri.path.orEmpty().startsWith(RunLink.TRAINING)) return@attempt
                phone.trainings.receive(RunLink.read(this@LinkService, item) ?: return@attempt)
                // Wissen betekent: aangekomen.
                Link.done(this@LinkService, item.uri)
                Log.i("Corunner", "Training ontvangen")
            }
            attempt { phone.refresh() }
            withTimeoutOrNull(15_000) { attempt { phone.sync.run() } }
        }
    }
}
