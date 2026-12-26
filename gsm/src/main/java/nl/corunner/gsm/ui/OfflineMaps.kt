package nl.corunner.gsm.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.haaik.core.Bounds
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/** Bewaart de wandelkaart rond je laatste routes op de telefoon. */
object OfflineMaps {
    private const val KEEP = 6

    fun save(context: Context, id: String, b: Bounds) {
        val app = context.applicationContext
        // MapLibre verwacht dit op de hoofdthread.
        Handler(Looper.getMainLooper()).post {
            val manager = OfflineManager.getInstance(app)
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val all = offlineRegions.orEmpty().sortedBy { it.id }
                    if (all.any { String(it.metadata) == id }) return
                    all.dropLast(KEEP - 1).forEach { it.delete(nothing) }
                    val area = LatLngBounds.from(b.north + 0.01, b.east + 0.015, b.south - 0.01, b.west - 0.015)
                    val what = OfflineTilePyramidRegionDefinition(STYLE, area, 10.0, 15.0, app.resources.displayMetrics.density)
                    manager.createOfflineRegion(what, id.toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                        override fun onCreate(offlineRegion: OfflineRegion) {
                            offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                                override fun onStatusChanged(status: OfflineRegionStatus) {
                                    if (!status.isComplete) return
                                    offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                    Log.i("Corunner", "Kaart offline: ${status.completedResourceCount} stukken")
                                }

                                override fun onError(error: OfflineRegionError) = Unit
                                override fun mapboxTileCountLimitExceeded(limit: Long) = Unit
                            })
                            offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                        }

                        override fun onError(error: String) = Unit
                    })
                }

                override fun onError(error: String) = Unit
            })
        }
    }

    private val nothing = object : OfflineRegion.OfflineRegionDeleteCallback {
        override fun onDelete() = Unit
        override fun onError(error: String) = Unit
    }
}
