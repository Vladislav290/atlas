package io.github.atlas.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.atlas.core.At
import io.github.atlas.core.Calm
import io.github.atlas.core.Geo
import io.github.atlas.core.Here
import kotlinx.coroutines.flow.MutableStateFlow

/** Satellites of one system: how many are heard and how many are used for the position. */
data class Sky(val name: String, val heard: Int, val used: Int, val strong: Float)

/** The position of this phone. Works only while somebody [want]s it: the open screen or a running trip. */
@SuppressLint("MissingPermission")
class Finder(private val c: Context) {
    val here = MutableStateFlow<Here?>(null)
    val sky = MutableStateFlow<List<Sky>>(emptyList())
    private val fused = LocationServices.getFusedLocationProviderClient(c)
    private val gps = c.getSystemService(LocationManager::class.java)
    private val wanted = HashSet<String>()
    private val calm = Calm()
    /** False while a page covers the map. */
    private var seen = true
    private val power = c.getSystemService(android.os.PowerManager::class.java)
    private val sensors = c.getSystemService(android.hardware.SensorManager::class.java)
    /** What is running now; null when nothing is. */
    private var gait: Gait? = null
    private enum class Gait(val ms: Long, val sats: Boolean) { TRIP(1000, true), MAP(2000, true), SAVE(6000, true), REST(15_000, false) }
    /** A chip of its own notices that the phone was picked up and carried; it costs next to nothing. */
    private val moved = object : android.hardware.TriggerEventListener() { override fun onTrigger(e: android.hardware.TriggerEvent?) { calm.wake(); settle() } }

    val allowed get() = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val roughly get() = allowed || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val heard = object : LocationCallback() { override fun onLocationResult(r: LocationResult) { r.lastLocation?.let(::take) } }
    private val stars = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(s: GnssStatus) {
            sky.value = (0 until s.satelliteCount).groupBy { s.getConstellationType(it) }.map { (k, v) ->
                Sky(NAMES[k] ?: "SBAS", v.count { s.getCn0DbHz(it) > 0 }, v.count { s.usedInFix(it) }, v.maxOf { s.getCn0DbHz(it) })
            }.filter { it.heard > 0 }.sortedByDescending { it.used * 100 + it.heard }
        }
        override fun onStopped() { sky.value = emptyList() }
    }

    private fun take(l: Location) {
        val h = read(l)
        // While resting the cheap positions of Wi-Fi are rougher; the good one already known stays
        val old = here.value
        if (calm.still && old != null && h.acc > old.acc * 1.5f && Geo.metres(old.at, h.at) < h.acc) { calm.on(h.copy(speed = 0f), android.os.SystemClock.elapsedRealtime()); return }
        here.value = h; calm.on(h, android.os.SystemClock.elapsedRealtime()); settle()
    }
    private fun read(l: Location) =
        Here(At(l.latitude, l.longitude), l.accuracy, l.speed, if (l.hasBearing() && l.speed > 1f) l.bearing else null, l.time, if (l.hasAltitude()) l.altitude else null)

    /** Whether the map can be seen; under another page the position may rest. */
    fun seen(yes: Boolean) { if (seen != yes) { seen = yes; if (yes) calm.wake(); settle() } }
    fun want(who: String, yes: Boolean) { if (yes) wanted += who else wanted -= who; settle() }

    /** Fetches the exact time and the orbits of the satellites from the network: the first fix comes much sooner. */
    fun hurry(): Boolean = listOf("force_time_injection", "force_psds_injection").map { runCatching { gps.sendExtraCommand(LocationManager.GPS_PROVIDER, it, null) }.getOrDefault(false) }.any { it }

    /** Brings the receivers to what is needed now. Also called after the permission dialog. */
    fun settle() {
        val want = when { wanted.isEmpty() || !roughly -> null; "trip" in wanted -> Gait.TRIP; !seen || calm.still -> Gait.REST; power.isPowerSaveMode -> Gait.SAVE; else -> Gait.MAP }
        val was = gait
        if (want == was) return
        gait = want
        if (want == null) { fused.removeLocationUpdates(heard); gps.unregisterGnssStatusCallback(stars); sky.value = emptyList(); watchMoves(false); calm.wake(); return }
        runCatching {
            if (was == null) fused.lastLocation.addOnSuccessListener { l -> if (l != null && here.value == null) take(l) }
            // The same callback again replaces the running request
            fused.requestLocationUpdates(LocationRequest.Builder(if (want.sats) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY, want.ms).setMinUpdateIntervalMillis(want.ms / 2).setMaxUpdateDelayMillis(0).build(), heard, Looper.getMainLooper())
            if (want.sats && was?.sats != true && allowed) gps.registerGnssStatusCallback(stars, Handler(Looper.getMainLooper())) else if (!want.sats && was?.sats == true) gps.unregisterGnssStatusCallback(stars)
            watchMoves(want == Gait.REST)
        }.onFailure { gait = null }
    }
    private fun watchMoves(yes: Boolean) { val s = sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_SIGNIFICANT_MOTION) ?: return; runCatching { if (yes) sensors.requestTriggerSensor(moved, s) else sensors.cancelTriggerSensor(moved, s) } }
    private companion object {
        val NAMES = mapOf(
            GnssStatus.CONSTELLATION_GPS to "GPS", GnssStatus.CONSTELLATION_GLONASS to "GLONASS", GnssStatus.CONSTELLATION_GALILEO to "Galileo",
            GnssStatus.CONSTELLATION_BEIDOU to "BeiDou", GnssStatus.CONSTELLATION_QZSS to "QZSS", GnssStatus.CONSTELLATION_IRNSS to "NavIC",
        )
    }
}