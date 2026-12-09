package at.ferdinand.skitracker

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.widget.*
import androidx.core.content.FileProvider
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var speed: TextView
    private lateinit var stats: TextView
    private lateinit var start: Button
    private val handler = Handler(Looper.getMainLooper())
    private val loop = object : Runnable { override fun run() { render(); handler.postDelayed(this, 300) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        speed = findViewById(R.id.speed); stats = findViewById(R.id.stats); start = findViewById(R.id.start)
        start.setOnClickListener {
            if (SkiState.running) startService(Intent(this, TrackingService::class.java).setAction(TrackingService.ACTION_STOP))
            else startWithPermissions()
        }
        findViewById<Button>(R.id.share).setOnClickListener { share() }
    }

    override fun onResume() { super.onResume(); handler.post(loop) }
    override fun onPause() { handler.removeCallbacks(loop); super.onPause() }

    private fun startWithPermissions() {
        val need = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startTracking() else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startTracking()
        else Toast.makeText(this, "Ohne genauen Standort geht's nicht.", Toast.LENGTH_LONG).show()
    }

    private fun startTracking() = startForegroundService(Intent(this, TrackingService::class.java))

    private fun share() {
        val f = SkiState.logFile ?: getExternalFilesDir(null)?.listFiles()?.maxByOrNull { it.lastModified() }
        if (f == null || !f.exists()) { Toast.makeText(this, "Noch kein Log vorhanden", Toast.LENGTH_SHORT).show(); return }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Log teilen"))
    }

    private fun render() {
        val s = SkiState
        start.text = if (s.running) "Stopp" else "Start"
        speed.text = String.format(Locale.GERMAN, "%.1f", s.speed * 3.6)
        val t = if (s.running) (System.currentTimeMillis() - s.startMs) / 1000 else 0
        val avg = if (s.movingTime > 0) s.distance / s.movingTime * 3.6 else 0.0
        fun f(v: Double, d: Int = 1) = if (v.isNaN()) "–" else String.format(Locale.GERMAN, "%.${d}f", v)
        stats.text = """
            Phase          ${s.phase}
            Max            ${f(s.maxSpeed * 3.6)} km/h
            Ø in Bewegung  ${f(avg)} km/h
            Horizontal     ${f(s.vh * 3.6)} km/h (GPS)
            Vertikal       ${f(s.vz, 2)} m/s
            Hangneigung    ${f(s.slopeDeg)}°
            Höhe           ${f(s.alt, 0)} m
            Strecke        ${f(s.distance / 1000, 2)} km
            Abfahrt ges.   ${f(s.descent, 0)} Hm
            Aufstieg ges.  ${f(s.ascent, 0)} Hm
            Abfahrten      ${s.runs}
            Max G-Kraft    ${f(s.maxG, 2)} g
            Zeit           ${t / 3600}:${String.format("%02d:%02d", t / 60 % 60, t % 60)}
            GPS-Genauigk.  ${if (s.gpsAcc.isNaN()) "kein Fix" else f(s.gpsAcc.toDouble(), 0) + " m"}
            Barometer      ${if (s.hasBaro) "ja" else "nein (nur GPS-Höhe)"}
        """.trimIndent()
    }
}
