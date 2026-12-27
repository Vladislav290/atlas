package io.github.atlas.phone

import android.content.Context
import io.github.atlas.core.Area
import io.github.atlas.core.At
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/** A saved piece of the map. [part] 0..1 while it is loading, 1 when complete; [cut] when it was stopped at the size limit. */
data class Pack(val id: Long, val name: String, val bytes: Long, val part: Float, val busy: Boolean, val cut: Boolean = false)

/** Areas of the map kept on the phone. All our vector looks share the same tiles, letters and signs, so one download serves them all. */
class Packs(private val c: Context) {
    val all = MutableStateFlow<List<Pack>>(emptyList())
    val trouble = MutableStateFlow<String?>(null)
    private val regions = HashMap<Long, OfflineRegion>()
    private val desk by lazy { MapLibre.getInstance(c); OfflineManager.getInstance(c) }

    fun load() = desk.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
        override fun onList(offlineRegions: Array<OfflineRegion>?) { offlineRegions?.forEach { r -> if (r.id !in regions) { regions[r.id] = r; r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback { override fun onStatus(status: OfflineRegionStatus?) { status?.let { put(r, it, false) } }; override fun onError(error: String?) = Unit }) } } }
        override fun onError(error: String) { trouble.value = error }
    })

    fun save(at: At, km: Double, name: String) {
        if (Area.tiles(at, km) > Area.MAX_TILES || all.value.any { it.busy }) return
        val (a, b) = Area.box(at, km)
        val what = OfflineTilePyramidRegionDefinition(STYLE, LatLngBounds.Builder().include(LatLng(a.lat, a.lon)).include(LatLng(b.lat, b.lon)).build(), 0.0, Area.DEEP.toDouble(), c.resources.displayMetrics.density)
        desk.createOfflineRegion(what, JSONObject().put("name", name).toString().toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) { regions[offlineRegion.id] = offlineRegion; run(offlineRegion) }
            override fun onError(error: String) { trouble.value = error }
        })
    }

    fun resume(id: Long) { regions[id]?.let(::run) }

    private fun run(r: OfflineRegion) {
        r.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val full = status.completedResourceSize >= Area.MAX_BYTES && !status.isComplete
                if (full || status.isComplete) { r.setDownloadState(OfflineRegion.STATE_INACTIVE); r.setObserver(null) }
                put(r, status, !full && !status.isComplete, full)
            }
            override fun onError(error: OfflineRegionError) { trouble.value = error.reason }
            override fun mapboxTileCountLimitExceeded(limit: Long) { r.setDownloadState(OfflineRegion.STATE_INACTIVE) }
        })
        r.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    fun drop(id: Long) {
        val r = regions[id] ?: return
        r.setObserver(null); r.setDownloadState(OfflineRegion.STATE_INACTIVE)
        r.delete(object : OfflineRegion.OfflineRegionDeleteCallback { override fun onDelete() { regions -= id; all.value = all.value.filter { it.id != id } }; override fun onError(error: String) { trouble.value = error } })
    }

    private fun put(r: OfflineRegion, s: OfflineRegionStatus, busy: Boolean, cut: Boolean = false) {
        val name = runCatching { JSONObject(String(r.metadata)).getString("name") }.getOrDefault("?")
        val part = if (s.isComplete) 1f else if (s.requiredResourceCount > 0) (s.completedResourceCount.toFloat() / s.requiredResourceCount).coerceIn(0f, 0.99f) else 0f
        val p = Pack(r.id, name, s.completedResourceSize, part, busy, cut)
        all.value = if (all.value.any { it.id == p.id }) all.value.map { if (it.id == p.id) p else it } else all.value + p
    }

    private companion object { const val STYLE = "https://tiles.openfreemap.org/styles/liberty" }
}