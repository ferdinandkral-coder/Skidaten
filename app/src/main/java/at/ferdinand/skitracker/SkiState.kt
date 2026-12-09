package at.ferdinand.skitracker

import android.location.Location
import android.os.SystemClock
import java.io.File
import java.util.Collections

/** Gemeinsamer Zustand zwischen Service und Oberfläche. */
object SkiState {
    @Volatile var running = false
    @Volatile var startMs = 0L
    @Volatile var endMs = 0L
    @Volatile var speed = 0.0       // m/s, 3D
    @Volatile var vh = 0.0          // m/s, horizontal (GPS-Doppler)
    @Volatile var vz = 0.0          // m/s, vertikal (Barometer+Accel), + = hoch
    @Volatile var slopeDeg = 0.0
    @Volatile var alt = Double.NaN
    @Volatile var maxSpeed = 0.0
    @Volatile var distance = 0.0
    @Volatile var movingTime = 0.0
    @Volatile var descent = 0.0
    @Volatile var ascent = 0.0
    @Volatile var runs = 0
    @Volatile var maxG = 0.0
    @Volatile var hasBaro = false
    @Volatile var phase = "–"
    @Volatile var logFile: File? = null

    // GNSS
    @Volatile var gpsAcc = Float.NaN
    @Volatile var vAcc = Float.NaN
    @Volatile var sAcc = Float.NaN
    @Volatile var lastFixMs = 0L
    @Volatile var satsUsed = 0
    @Volatile var satsVisible = 0
    @Volatile var cn0 = 0.0
    @Volatile var constellations = ""

    val track: MutableList<TrackPoint> = Collections.synchronizedList(ArrayList())

    @Volatile var lat = Double.NaN
    @Volatile var lon = Double.NaN
    @Volatile var gpsFix = false   // true = echtes GPS, false = Netzwerk/WLAN-Position

    fun updateAccuracy(l: Location, gps: Boolean) {
        gpsFix = gps
        lat = l.latitude; lon = l.longitude
        gpsAcc = l.accuracy
        vAcc = if (l.hasVerticalAccuracy()) l.verticalAccuracyMeters else Float.NaN
        sAcc = if (l.hasSpeedAccuracy()) l.speedAccuracyMetersPerSecond else Float.NaN
        lastFixMs = SystemClock.elapsedRealtime()
    }

    fun reset() {
        speed = 0.0; vh = 0.0; vz = 0.0; slopeDeg = 0.0; alt = Double.NaN; maxSpeed = 0.0
        distance = 0.0; movingTime = 0.0; descent = 0.0; ascent = 0.0; runs = 0; maxG = 0.0
        phase = "–"; startMs = System.currentTimeMillis(); endMs = 0L
        track.clear()
    }
}
