package nl.corunner

import android.app.Application
import android.content.Context
import app.haaik.core.Brand
import app.haaik.data.MapStore
import app.haaik.data.RouteStore
import nl.corunner.link.Updater
import nl.corunner.workout.SessionStatus
import nl.corunner.workout.WorkoutSession

/** Lussen en kaarten die van de gsm kwamen, voor alle schermen dezelfde. */
class WearApp : Application() {
    val routes by lazy { RouteStore(this) }
    val maps by lazy { MapStore(this) }

    override fun onCreate() {
        super.onCreate()
        Brand.name = "Corunner"
        Brand.userAgent = "Corunner (running app)"
        Updater.refuse = {
            val s = WorkoutSession.state.value
            if (s.status == SessionStatus.IDLE || s.status == SessionStatus.ENDED && s.recoveryUntilMs == 0L) null else "Je training loopt nog. Werk daarna bij."
        }
    }
}

val Context.corunner get() = applicationContext as WearApp
