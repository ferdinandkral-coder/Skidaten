package at.ferdinand.skitracker

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.*
import android.location.*
import android.os.*
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

class TrackingService : Service(), SensorEventListener, LocationListener {
    companion object {
        const val ACTION_STOP = "stop"
        private const val CH = "tracking"
        private const val BARO_R = 1.0          // Barometer-Rauschen (m²)
        private const val GPS_FRESH_MS = 3000L
    }

    private lateinit var sm: SensorManager
    private lateinit var lm: LocationManager
    private var wl: PowerManager.WakeLock? = null
    private val kf = VerticalKalman()
    private val grav = FloatArray(3); private var hasGrav = false
    private var lastAccNs = 0L
    private var baroOffset = Double.NaN
    private var vh = 0.0; private var lastFixMs = 0L; private var lastLoc: Location? = null
    private var refH = Double.NaN; private var runDescent = 0.0; private var climb = 0.0
    private var gEma = 1.0
    private var log: BufferedWriter? = null
    private var lastLogMs = 0L; private var lastNotifMs = 0L

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (SkiState.running) return START_STICKY
        startFg()
        SkiState.reset(); SkiState.running = true
        wl = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ski:track").apply { acquire(10 * 60 * 60 * 1000L) }

        sm = getSystemService(SENSOR_SERVICE) as SensorManager
        val baro = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)
        SkiState.hasBaro = baro != null
        listOfNotNull(baro, sm.getDefaultSensor(Sensor.TYPE_GRAVITY), sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION))
            .forEach { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }

        lm = getSystemService(LOCATION_SERVICE) as LocationManager
        try { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper()) }
        catch (e: SecurityException) { stopSelf(); return START_NOT_STICKY }

        val f = File(getExternalFilesDir(null), "ski_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".csv")
        SkiState.logFile = f
        log = f.bufferedWriter().apply { write("time,lat,lon,alt_m,v3d_kmh,vh_kmh,vz_ms,slope_deg,gps_acc_m,phase\n") }
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Tracking", NotificationManager.IMPORTANCE_LOW))
        val n = notif("Tracking läuft …")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(1, n)
    }

    private fun notif(text: String): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH).setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Ski Tracker").setContentText(text).setContentIntent(pi).setOngoing(true).build()
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY -> { System.arraycopy(e.values, 0, grav, 0, 3); hasGrav = true }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (!hasGrav) return
                val gn = sqrt(grav[0] * grav[0] + grav[1] * grav[1] + grav[2] * grav[2])
                if (gn < 1f) return
                // Beschleunigung auf die Schwerkraftachse projiziert -> unabhängig davon, wie das Handy in der Tasche liegt
                val aUp = ((e.values[0] * grav[0] + e.values[1] * grav[1] + e.values[2] * grav[2]) / gn).toDouble()
                val tx = e.values[0] + grav[0]; val ty = e.values[1] + grav[1]; val tz = e.values[2] + grav[2]
                gEma += 0.1 * (sqrt((tx * tx + ty * ty + tz * tz).toDouble()) / SensorManager.GRAVITY_EARTH - gEma)
                SkiState.maxG = max(SkiState.maxG, gEma)
                if (lastAccNs != 0L) {
                    val dt = (e.timestamp - lastAccNs) * 1e-9
                    if (dt > 0 && dt < 0.2) { kf.predict(aUp, dt); tick(dt) }
                }
                lastAccNs = e.timestamp
            }
            Sensor.TYPE_PRESSURE -> kf.update(
                SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, e.values[0]).toDouble(), BARO_R)
        }
    }

    private fun tick(dt: Double) {
        val s = SkiState
        val now = SystemClock.elapsedRealtime()
        val fresh = now - lastFixMs < GPS_FRESH_MS
        val h = if (fresh) vh else 0.0
        val vz = kf.v
        val v3 = sqrt(h * h + vz * vz)   // echte Geschwindigkeit entlang des Hangs
        s.vh = h; s.vz = vz; s.speed = v3
        s.slopeDeg = if (h > 2) Math.toDegrees(atan2(-vz, h)) else 0.0
        s.alt = if (s.hasBaro) (if (baroOffset.isNaN()) Double.NaN else kf.h + baroOffset) else kf.h
        if (v3 > 1.0) { s.distance += v3 * dt; s.movingTime += dt }
        if (fresh && abs(vz) < 40 && (s.gpsAcc.isNaN() || s.gpsAcc < 20)) s.maxSpeed = max(s.maxSpeed, v3)

        // Höhenmeter mit 2-m-Hysterese + Abfahrten zählen
        if (kf.initialized) {
            if (refH.isNaN()) refH = kf.h
            if (kf.h < refH - 2) { val d = refH - kf.h; s.descent += d; runDescent += d; climb = 0.0; refH = kf.h }
            else if (kf.h > refH + 2) {
                val d = kf.h - refH; s.ascent += d; climb += d; refH = kf.h
                if (climb > 20) { if (runDescent > 50) s.runs++; runDescent = 0.0 }
            }
        }
        s.phase = when { vz < -0.7 && h > 3 -> "Abfahrt"; vz > 0.7 -> "Lift/Aufstieg"; v3 < 1 -> "Stillstand"; else -> "Flach" }

        if (now - lastLogMs >= 1000) {
            lastLogMs = now
            val l = lastLoc
            log?.write(String.format(Locale.US, "%d,%.6f,%.6f,%.1f,%.2f,%.2f,%.2f,%.1f,%.1f,%s\n",
                System.currentTimeMillis(), l?.latitude ?: 0.0, l?.longitude ?: 0.0, s.alt, v3 * 3.6, h * 3.6, vz,
                s.slopeDeg, s.gpsAcc, s.phase))
        }
        if (now - lastNotifMs >= 3000) {
            lastNotifMs = now
            getSystemService(NotificationManager::class.java).notify(1,
                notif(String.format(Locale.GERMAN, "%.1f km/h · max %.1f km/h", v3 * 3.6, s.maxSpeed * 3.6)))
        }
    }

    override fun onLocationChanged(loc: Location) {
        lastLoc = loc
        SkiState.gpsAcc = loc.accuracy
        // GPS-Doppler-Geschwindigkeit = nur HORIZONTAL. Die vertikale Komponente kommt aus dem Kalman-Filter.
        if (loc.hasSpeed() && loc.accuracy < 25 &&
            (!loc.hasSpeedAccuracy() || loc.speedAccuracyMetersPerSecond < 2.5f)) {
            vh = loc.speed.toDouble(); lastFixMs = SystemClock.elapsedRealtime()
        }
        val gpsAlt = when {
            Build.VERSION.SDK_INT >= 34 && loc.hasMslAltitude() -> loc.mslAltitudeMeters
            loc.hasAltitude() -> loc.altitude
            else -> return
        }
        val va = if (loc.hasVerticalAccuracy()) loc.verticalAccuracyMeters.toDouble() else 10.0
        if (SkiState.hasBaro) {
            // Barometer liefert relative Höhe sehr genau, GPS nur den absoluten Bezug (langsam nachgeführt)
            if (kf.initialized && va < 15) {
                val off = gpsAlt - kf.h
                baroOffset = if (baroOffset.isNaN()) off else baroOffset + 0.02 * (off - baroOffset)
            }
        } else kf.update(gpsAlt, max(va * va, 9.0))
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
    @Deprecated("") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}

    override fun onDestroy() {
        if (::sm.isInitialized) sm.unregisterListener(this)
        if (::lm.isInitialized) lm.removeUpdates(this)
        if (runDescent > 50) SkiState.runs++
        log?.close(); log = null
        wl?.let { if (it.isHeld) it.release() }
        SkiState.running = false
        super.onDestroy()
    }
}
