package nl.corunner.link

import android.util.Log
import app.haaik.data.attempt
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking
import nl.corunner.data.WorkoutHistory

/** Wordt enkel gewekt als de gsm iets vraagt. */
class LinkService : WearableListenerService() {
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
