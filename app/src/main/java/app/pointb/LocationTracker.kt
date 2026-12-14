package app.pointb

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Location straight from the platform LocationManager — no Google Play services needed.
 */
class LocationTracker(private val context: Context, private val onLocation: (Location) -> Unit) {

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var running = false
    private var gpsAt = 0L
    var last: Location? = null
        private set

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            accept(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
        }

        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isLocationEnabled(): Boolean = try {
        if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else true
    } catch (e: Exception) {
        true
    }

    private fun accept(l: Location) {
        // The satellite receiver is the one to drive by. While it reports, the other sources only
        // repeat the same moment a little differently, which made the marker move in jerks.
        if (l.provider == LocationManager.GPS_PROVIDER) {
            gpsAt = android.os.SystemClock.elapsedRealtime()
        } else if (android.os.SystemClock.elapsedRealtime() - gpsAt < 3500L) {
            return
        }
        val prev = last
        // Keep a clearly better recent fix over a much worse fresh one.
        if (prev != null && l.time - prev.time < 10_000 && l.accuracy > prev.accuracy * 3 && prev.accuracy < 60f) return
        last = l
        onLocation(l)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !hasPermission()) return
        running = true
        val providers = ArrayList<String>()
        val all = try {
            lm.allProviders
        } catch (e: Exception) {
            emptyList<String>()
        }
        if (Build.VERSION.SDK_INT >= 31 && all.contains(LocationManager.FUSED_PROVIDER)) providers.add(LocationManager.FUSED_PROVIDER)
        if (all.contains(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER)
        if (all.contains(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER)
        for (p in providers) {
            try {
                lm.getLastKnownLocation(p)?.let { if (System.currentTimeMillis() - it.time < 10 * 60_000) accept(it) }
                lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
            } catch (e: Exception) {
                android.util.Log.w("PointB", "location provider $p: $e")
            }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        try {
            lm.removeUpdates(listener)
        } catch (e: Exception) {
        }
    }
}
