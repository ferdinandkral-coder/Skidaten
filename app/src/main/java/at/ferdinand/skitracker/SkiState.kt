package at.ferdinand.skitracker

import java.io.File

/** Gemeinsamer Zustand zwischen Service und Oberfläche. */
object SkiState {
    @Volatile var running = false
    @Volatile var startMs = 0L
    @Volatile var speed = 0.0       // m/s, 3D
    @Volatile var vh = 0.0          // m/s, horizontal (GPS-Doppler)
    @Volatile var vz = 0.0          // m/s, vertikal (Barometer+Accel), + = hoch
    @Volatile var slopeDeg = 0.0
    @Volatile var alt = Double.NaN
    @Volatile var maxSpeed = 0.0
    @Volatile var distance = 0.0    // m, 3D
    @Volatile var movingTime = 0.0  // s
    @Volatile var descent = 0.0
    @Volatile var ascent = 0.0
    @Volatile var runs = 0
    @Volatile var maxG = 0.0
    @Volatile var gpsAcc = Float.NaN
    @Volatile var hasBaro = false
    @Volatile var phase = "–"
    @Volatile var logFile: File? = null

    fun reset() {
        speed = 0.0; vh = 0.0; vz = 0.0; slopeDeg = 0.0; alt = Double.NaN; maxSpeed = 0.0
        distance = 0.0; movingTime = 0.0; descent = 0.0; ascent = 0.0; runs = 0; maxG = 0.0
        gpsAcc = Float.NaN; phase = "–"; startMs = System.currentTimeMillis()
    }
}
