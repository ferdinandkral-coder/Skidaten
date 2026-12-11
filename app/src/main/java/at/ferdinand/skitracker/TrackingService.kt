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
        private const val BARO_R = 1.0
        private const val GPS_FRESH_MS = 3000L
    }

    private lateinit var sm: SensorManager
    private lateinit var lm: LocationManager
    private var gnss: GnssMonitor? = null
    private var wl: PowerManager.WakeLock? = null
    private val kf = VerticalKalman()
    private val grav = FloatArray(3); private var hasGrav = false
    private var lastAccNs = 0L
    private var baroOffset = Double.NaN
    private var vh = 0.0; private var lastFixMs = 0L
    private var lastLoc: Location? = null; private var lastLocMs = 0L
    private var refH = Double.NaN; private var runDescent = 0.0; private var climb = 0.0
    private var gEma = 1.0
    private var sec1 = 0.0; private var sec2 = 0.0; private var sec3 = 0.0; private var lastRaw = 0.0
    private var log: BufferedWriter? = null
    private var lastLogMs = 0L; private var lastNotifMs = 0L; private var lastFlushMs = 0L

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
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            // Fallback-Position aus WLAN/Mobilfunk (wie Google Maps) – nur für Position, nie für Speed
            if (Build.VERSION.SDK_INT >= 31 && lm.allProviders.contains(LocationManager.FUSED_PROVIDER))
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
        }
        catch (e: SecurityException) { stopSelf(); return START_NOT_STICKY }
        gnss = GnssMonitor(this, false).also { it.start() }

        val f = File(getExternalFilesDir(null), "ski_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".csv")
        SkiState.logFile = f
        log = f.bufferedWriter().apply { write(Track.HEADER) }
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
        // Plausibilität: steiler als ~56° fährt niemand -> Barometer-Sprünge (Tür, Wind) begrenzen
        val vzLim = max(1.5, 1.5 * h)
        val vz = kf.v.coerceIn(-vzLim, vzLim)
        val v3 = sqrt(h * h + vz * vz)
        s.vh = h; s.vz = vz; s.speed = v3
        s.slopeDeg = if (h > 2) Math.toDegrees(atan2(-vz, h)) else 0.0
        s.alt = if (s.hasBaro) (if (baroOffset.isNaN()) Double.NaN else kf.h + baroOffset) else kf.h
        if (fresh && v3 > 1.0) { s.distance += v3 * dt; s.movingTime += dt }

        if (kf.initialized) {
            if (refH.isNaN()) refH = kf.h
            if (kf.h < refH - 2) { val d = refH - kf.h; s.descent += d; runDescent += d; climb = 0.0; refH = kf.h }
            else if (kf.h > refH + 2) {
                val d = kf.h - refH; s.ascent += d; climb += d; refH = kf.h
                if (climb > 20) { if (runDescent > 50) s.runs++; runDescent = 0.0 }
            }
        }
        s.phase = when { vz < -0.7 && h > 3 -> "Abfahrt"; vz > 0.7 -> "Lift / Aufstieg"; v3 < 1 -> "Stillstand"; else -> "Flach" }

        if (now - lastLogMs >= 1000) {
            lastLogMs = now
            // Max nur, wenn die Geschwindigkeit ~3 s gehalten wird und kein unrealistischer Sprung (> 6 m/s pro s) vorliegt
            val ok = fresh && (s.gpsAcc.isNaN() || s.gpsAcc < 20) && abs(v3 - lastRaw) < 6
            lastRaw = v3
            sec3 = sec2; sec2 = sec1; sec1 = if (ok) v3 else 0.0
            s.maxSpeed = max(s.maxSpeed, minOf(sec1, sec2, sec3))
            val l = lastLoc
            if (l != null && now - lastLocMs < 5000) {
                val p = TrackPoint(System.currentTimeMillis(), l.latitude, l.longitude, s.alt, v3 * 3.6, h * 3.6, vz,
                    s.slopeDeg, l.accuracy.toDouble(), s.satsUsed)
                val prev = synchronized(s.track) { s.track.lastOrNull() }
                if (prev != null) p.dist = prev.dist + Track.dist3d(prev, p)
                s.track.add(p)
                log?.write(Track.toCsv(p))
            }
            if (now - lastFlushMs > 10000) { lastFlushMs = now; log?.flush() }
        }
        if (now - lastNotifMs >= 3000) {
            lastNotifMs = now
            getSystemService(NotificationManager::class.java).notify(1,
                notif(String.format(Locale.GERMAN, "%.1f km/h · max %.1f km/h · %d Sat.", v3 * 3.6, s.maxSpeed * 3.6, s.satsUsed)))
        }
    }

    private var lastGpsMs = 0L
    private var lastPrefetchMs = -10 * 60000L

    override fun onLocationChanged(loc: Location) {
        val now = SystemClock.elapsedRealtime()
        if (loc.provider != LocationManager.GPS_PROVIDER) {
            // Nur nutzen, wenn kein echtes GPS da ist (z. B. drinnen)
            if (now - lastGpsMs > 5000) { lastLoc = loc; lastLocMs = now; SkiState.updateAccuracy(loc, false) }
            return
        }
        lastGpsMs = now
        lastLoc = loc; lastLocMs = now
        if (loc.accuracy < 30 && now - lastPrefetchMs > 5 * 60000) {
            lastPrefetchMs = now
            val box = doubleArrayOf(loc.latitude - 0.02, loc.longitude - 0.03, loc.latitude + 0.02, loc.longitude + 0.03)
            Track.io.execute { runCatching { LiftCache.fetch(this, box) } }
        }
        SkiState.updateAccuracy(loc, true)
        // GPS-Doppler = nur horizontal. Die Vertikale kommt aus dem Kalman-Filter.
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
        gnss?.stop()
        if (runDescent > 50) SkiState.runs++
        log?.close(); log = null
        wl?.let { if (it.isHeld) it.release() }
        SkiState.endMs = System.currentTimeMillis()
        SkiState.running = false
        super.onDestroy()
    }
}
