package ru.rovno.finance

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationManager.GPS_PROVIDER
import android.location.LocationManager.NETWORK_PROVIDER
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock

// Wall time can change while the editor is open. Check age against the monotonic clock.
internal const val FIX_LIFETIME_MS = 30_000L

internal fun Location.isFresh(now: Long = SystemClock.elapsedRealtimeNanos()): Boolean =
    elapsedRealtimeNanos > 0 && (now - elapsedRealtimeNanos) in 0L..(FIX_LIFETIME_MS * 1_000_000L) &&
        time > 0 && latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
        hasAccuracy() && accuracy.isFinite() && accuracy > 0

/** Only Android's device providers. Access is gated before each lookup and again at save time. */
internal class LocationProbe(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var listener: LocationListener? = null
    private val fixes = mutableMapOf<String, Location>()

    private val fine get() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val permitted get() = fine || context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun enabled(provider: String): Boolean = try {
        manager?.isProviderEnabled(provider) == true
    } catch (_: RuntimeException) { false }

    val enabled: Boolean get() = try {
        if (Build.VERSION.SDK_INT >= 28) manager?.isLocationEnabled == true
        else enabled(GPS_PROVIDER) || enabled(NETWORK_PROVIDER)
    } catch (_: RuntimeException) { false }

    private fun providers(): List<String> {
        if (!permitted || !enabled) return emptyList()
        return buildList {
            if (fine && enabled(GPS_PROVIDER)) add(GPS_PROVIDER)
            if (enabled(NETWORK_PROVIDER)) add(NETWORK_PROVIDER)
        }
    }

    private fun accept(location: Location) {
        val provider = location.provider ?: return
        if (!location.isFresh()) return
        val old = fixes[provider]
        if (old == null || old.elapsedRealtimeNanos <= location.elapsedRealtimeNanos)
            fixes[provider] = Location(location)
    }

    @SuppressLint("MissingPermission")
    fun current(): Location? {
        val sources = providers()
        for (provider in sources) {
            try { manager?.getLastKnownLocation(provider)?.let(::accept) }
            catch (_: RuntimeException) { fixes.remove(provider) }
        }
        val candidates = sources.mapNotNull { fixes[it] }.filter { it.isFresh() }
        val newest = candidates.maxOfOrNull { it.elapsedRealtimeNanos } ?: return null
        return candidates.filter { newest - it.elapsedRealtimeNanos <= 10_000_000_000L }
            .minByOrNull { it.accuracy }
    }

    @SuppressLint("MissingPermission")
    fun start(update: () -> Unit): Boolean {
        stop()
        val service = manager ?: return false
        val observer = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (listener !== this) return
                accept(location)
                update()
            }
            override fun onProviderDisabled(provider: String) {
                if (listener !== this) return
                fixes.remove(provider)
                update()
            }
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Needed for Android 8 and 9")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        var started = false
        listener = observer
        for (provider in providers()) {
            try {
                service.requestLocationUpdates(provider, 2_000L, 0f, observer, Looper.getMainLooper())
                started = true
            } catch (_: RuntimeException) {
                // A provider can disappear or access can be revoked while the sheet is open.
            }
        }
        if (!started) listener = null
        return started
    }

    fun stop() {
        val active = listener ?: return
        listener = null
        try { manager?.removeUpdates(active) } catch (_: RuntimeException) { }
    }

    fun clear() {
        stop()
        fixes.clear()
    }
}
