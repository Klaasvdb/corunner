package nl.corunner

import android.app.Application
import android.content.Context
import app.haaik.core.Brand
import app.haaik.data.MapStore
import app.haaik.data.RouteStore

/** Lussen en kaarten die van de gsm kwamen, voor alle schermen dezelfde. */
class WearApp : Application() {
    val routes by lazy { RouteStore(this) }
    val maps by lazy { MapStore(this) }

    override fun onCreate() {
        super.onCreate()
        Brand.name = "Corunner"
        Brand.userAgent = "Corunner (running app)"
    }
}

val Context.corunner get() = applicationContext as WearApp
