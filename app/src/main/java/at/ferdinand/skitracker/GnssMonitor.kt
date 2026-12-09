package at.ferdinand.skitracker

import android.annotation.SuppressLint
import android.content.Context
import android.location.*
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper

/** Satelliten-Status (genutzt/sichtbar, Systeme, Signalstärke) und optional Genauigkeit. */
class GnssMonitor(ctx: Context, private val withLocation: Boolean) : LocationListener {
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val cb = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(s: GnssStatus) {
            var used = 0; var cn = 0.0
            val cons = sortedSetOf<String>()
            for (i in 0 until s.satelliteCount) if (s.usedInFix(i)) {
                used++; cn += s.getCn0DbHz(i); cons += name(s.getConstellationType(i))
            }
            SkiState.satsUsed = used
            SkiState.satsVisible = s.satelliteCount
            SkiState.cn0 = if (used > 0) cn / used else 0.0
            SkiState.constellations = cons.joinToString(" · ")
        }
        override fun onStopped() { SkiState.satsUsed = 0 }
    }

    private fun name(t: Int) = when (t) {
        GnssStatus.CONSTELLATION_GPS -> "GPS"
        GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
        GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
        GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
        GnssStatus.CONSTELLATION_QZSS -> "QZSS"
        GnssStatus.CONSTELLATION_SBAS -> "SBAS"
        GnssStatus.CONSTELLATION_IRNSS -> "NavIC"
        else -> "andere"
    }

    @SuppressLint("MissingPermission")
    fun start() {
        try {
            lm.registerGnssStatusCallback(cb, Handler(Looper.getMainLooper()))
            if (withLocation) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
                if (Build.VERSION.SDK_INT >= 31 && lm.allProviders.contains(LocationManager.FUSED_PROVIDER))
                    lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
            }
        } catch (_: SecurityException) { }
    }

    fun stop() {
        lm.unregisterGnssStatusCallback(cb)
        if (withLocation) lm.removeUpdates(this)
    }

    private var lastGpsMs = 0L
    override fun onLocationChanged(l: Location) {
        val now = SystemClock.elapsedRealtime()
        if (l.provider == LocationManager.GPS_PROVIDER) { lastGpsMs = now; SkiState.updateAccuracy(l, true) }
        else if (now - lastGpsMs > 5000) SkiState.updateAccuracy(l, false)
    }
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
    @Deprecated("") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
}
