package at.ferdinand.skitracker

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.*
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

class MainActivity : Activity() {
    private lateinit var live: LivePage
    private lateinit var mapPage: MapPage
    private lateinit var history: HistoryPage
    private lateinit var lifts: LiftPage
    private val pages = ArrayList<View>()
    private val tabs = ArrayList<TextView>()
    private var tab = 0
    private var resumed = false
    private var pendingStart = false
    private var monitor: GnssMonitor? = null
    private var tickN = 0
    private val h = Handler(Looper.getMainLooper())
    private val loop = object : Runnable { override fun run() { tick(); h.postDelayed(this, 300) } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = C.BG; window.navigationBarColor = C.NAV
        SkiState.hasBaro = (getSystemService(SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_PRESSURE) != null
        live = LivePage(this); mapPage = MapPage(this); lifts = LiftPage(this); history = HistoryPage(this)

        val content = FrameLayout(this)
        listOf(live.root, mapPage.root, lifts.root, history.root).forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)); pages += it }
        val nav = LinearLayout(this).apply { setBackgroundColor(C.NAV); setPadding(0, dp(4), 0, dp(4)) }
        listOf("Live", "Karte", "Lifte", "Fahrten").forEachIndexed { i, n ->
            val t = text(n, 14f, C.SUB, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)); setOnClickListener { show(i) } }
            tabs += t; nav.addView(t, lp(0, WRAP, 1f))
        }
        val rootL = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }
        rootL.addView(content, lp(MATCH, 0, 1f)); rootL.addView(nav, lp(MATCH, WRAP))
        setContentView(rootL)
        show(0)
        if (!hasLocPerm()) requestPerms()
    }

    private fun show(i: Int) {
        tab = i
        pages.forEachIndexed { k, v -> v.visibility = if (k == i) View.VISIBLE else View.INVISIBLE }
        tabs.forEachIndexed { k, t -> t.setTextColor(if (k == i) C.ACCENT else C.SUB) }
        if (i == 1) mapPage.tick()
        if (i == 2) { mapPage.tick(); lifts.refresh() }
        if (i == 3) history.refresh()
    }

    private fun tick() {
        tickN++
        if (tab == 0) live.render()
        if (tab == 1 && tickN % 7 == 0) mapPage.tick()
        if (tab == 2 && SkiState.running && tickN % 50 == 0) { mapPage.tick(); lifts.refresh() }
        // GNSS-Vorschau, damit man vor dem Start sieht, wie gut der Empfang ist
        if (resumed && !SkiState.running && monitor == null && hasLocPerm()) monitor = GnssMonitor(this, true).also { it.start() }
        if (SkiState.running && monitor != null) { monitor?.stop(); monitor = null }
    }

    override fun onResume() { super.onResume(); resumed = true; mapPage.map.onResume(); h.post(loop) }
    override fun onPause() {
        resumed = false; mapPage.map.onPause(); h.removeCallbacks(loop)
        monitor?.stop(); monitor = null
        super.onPause()
    }
    override fun onDestroy() { mapPage.map.onDetach(); super.onDestroy() }

    private fun hasLocPerm() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestPerms() {
        val need = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        if (hasLocPerm()) { if (pendingStart) { pendingStart = false; startTracking() } }
        else Toast.makeText(this, "Ohne genauen Standort geht's nicht.", Toast.LENGTH_LONG).show()
    }

    fun toggleTracking() {
        if (SkiState.running) startService(Intent(this, TrackingService::class.java).setAction(TrackingService.ACTION_STOP))
        else if (hasLocPerm()) startTracking()
        else { pendingStart = true; requestPerms() }
    }

    private fun startTracking() {
        monitor?.stop(); monitor = null
        startForegroundService(Intent(this, TrackingService::class.java))
        mapPage.showLive()
    }

    fun openFile(f: File) { mapPage.showFile(f); show(1) }
    fun openLive() { mapPage.showLive(); show(1) }
    fun openMapAt(i: Int) { show(1); mapPage.focus(i) }
    fun sessionPoints() = mapPage.points
    fun sessionName() = mapPage.sessionName
    fun sessionFile() = mapPage.sessionFile

    fun share(f: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Fahrt teilen"))
    }
}
