package at.ferdinand.skitracker

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.TilesOverlay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Tiles {
    private val SAT = object : OnlineTileSourceBase("EsriWorldImagery", 1, 19, 256, ".jpg",
        arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"), "© Esri") {
        override fun getTileURLString(i: Long): String =
            baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getY(i) + "/" + MapTileIndex.getX(i)
    }
    private val DARK = XYTileSource("CartoDark", 1, 19, 256, ".png", arrayOf(
        "https://a.basemaps.cartocdn.com/dark_all/", "https://b.basemaps.cartocdn.com/dark_all/",
        "https://c.basemaps.cartocdn.com/dark_all/"), "© OpenStreetMap © CARTO")
    val PISTES = XYTileSource("OpenSnowMap", 1, 18, 256, ".png", arrayOf("https://tiles.opensnowmap.org/pistes/"))
    val BASE: List<ITileSource> = listOf(TileSourceFactory.OpenTopo, SAT, DARK)
    val NAMES = listOf("Topo", "Satellit", "Dunkel")
    val ATTRIB = listOf("© OpenStreetMap-Mitwirkende, SRTM · © OpenTopoMap (CC-BY-SA)",
        "© Esri, Maxar, Earthstar Geographics", "© OpenStreetMap-Mitwirkende · © CARTO")
}

class MapPage(private val a: MainActivity) {
    val root = FrameLayout(a)
    val map: MapView
    private val track: TrackOverlay
    private val me: MyLocationOverlay
    private var centeredOnMe = false
    private val profile: ProfileView
    private val piste: TilesOverlay
    private val title: TextView
    private val titleSide: TextView
    private val sub: TextView
    private val legendMid: TextView
    private val legendHi: TextView
    private val attrib: TextView
    private val layerBtn: TextView
    private val pisteBtn: TextView
    private val followBtn: TextView
    private val liveBtn: TextView
    private var liveMode = true
    private var follow = true
    private var layer = 1
    private var pisteOn = true
    private var fitted = false
    private var stats: Track.Stats? = null
    private var heading = "Aktuelle Fahrt"
    var sessionFile: File? = null; private set
    val points: List<TrackPoint> get() = track.points
    val sessionName: String get() = heading

    fun focus(i: Int) {
        if (i !in track.points.indices) return
        map.controller.setZoom(maxOf(map.zoomLevelDouble, 15.0))
        select(i, false); map.controller.animateTo(track.geo[i])
    }
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.GERMAN)

    init {
        val cfg = Configuration.getInstance()
        cfg.load(a, a.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        cfg.userAgentValue = a.packageName
        cfg.osmdroidBasePath = File(a.cacheDir, "osmdroid")
        cfg.osmdroidTileCache = File(a.cacheDir, "osmdroid/tiles")

        map = MapView(a).apply {
            setDestroyMode(false)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0; maxZoomLevel = 19.0
            controller.setZoom(12.0); controller.setCenter(GeoPoint(47.25, 13.0))
        }
        piste = TilesOverlay(MapTileProviderBasic(a, Tiles.PISTES), a).apply {
            setLoadingBackgroundColor(Color.TRANSPARENT); setLoadingLineColor(Color.TRANSPARENT)
        }
        track = TrackOverlay(a.resources.displayMetrics.density) { select(it, true) }
        me = MyLocationOverlay(a.resources.displayMetrics.density)
        map.overlays.add(piste); map.overlays.add(track); map.overlays.add(me)
        root.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))

        // Info-Karte oben
        val top = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; background = a.round(C.CARD_T, 16, C.LINE)
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
        }
        val row = LinearLayout(a).apply { gravity = Gravity.BOTTOM }
        title = a.text("", 22f, C.TEXT, true)
        titleSide = a.text("", 12.5f, C.SUB).apply { setPadding(a.dp(8), 0, 0, a.dp(3)) }
        row.addView(title); row.addView(titleSide)
        sub = a.text("", 12.5f, C.SUB).apply { setLineSpacing(0f, 1.2f) }
        top.addView(row); top.addView(sub)
        root.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).apply { setMargins(a.dp(12), a.dp(12), a.dp(100), 0) })

        // Buttons rechts
        val btns = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        layerBtn = a.pill("Topo") { setLayer((layer + 1) % 3) }
        pisteBtn = a.pill("Pisten") { pisteOn = !pisteOn; piste.isEnabled = pisteOn; styleToggle(it, pisteOn); map.invalidate() }
        val fitBtn = a.pill("Route") { fit() }
        followBtn = a.pill("Folgen") { follow = !follow; styleToggle(it, follow); if (follow) centerLast() }
        liveBtn = a.pill("Live") { showLive() }
        val meBtn = a.pill("Ich") { centerMe(true) }
        for (b in listOf(meBtn, layerBtn, pisteBtn, fitBtn, followBtn, liveBtn))
            btns.addView(b, lp(a.dp(80), WRAP).apply { bottomMargin = a.dp(8) })
        root.addView(btns, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, a.dp(12), a.dp(12), 0) })

        // Legende + Profil unten
        val bottom = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; background = a.round(C.CARD_T, 16, C.LINE)
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(8))
        }
        val bar = View(a).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, SpeedColors.colors).apply { cornerRadius = a.dp(3).toFloat() }
        }
        bottom.addView(bar, lp(MATCH, a.dp(6)))
        val lab = LinearLayout(a)
        legendMid = a.text("", 11f, C.SUB).apply { gravity = Gravity.CENTER }
        legendHi = a.text("", 11f, C.SUB).apply { gravity = Gravity.END }
        lab.addView(a.text("0", 11f, C.SUB), lp(0, WRAP, 1f)); lab.addView(legendMid, lp(0, WRAP, 1f)); lab.addView(legendHi, lp(0, WRAP, 1f))
        bottom.addView(lab)
        profile = ProfileView(a) { select(it, false) }
        bottom.addView(profile, lp(MATCH, a.dp(110)).apply { topMargin = a.dp(6) })
        attrib = a.text("", 9.5f, 0xFF62738F.toInt())
        bottom.addView(attrib, lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        root.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(a.dp(12), 0, a.dp(12), a.dp(12)) })

        setLayer(1); styleToggle(pisteBtn, true); styleToggle(followBtn, true); updateButtons(); setTrack(emptyList(), false)
    }

    private fun setLayer(l: Int) {
        layer = l; map.setTileSource(Tiles.BASE[l]); layerBtn.text = Tiles.NAMES[l]
        attrib.text = Tiles.ATTRIB[l] + " · Pisten © OpenSnowMap.org"
    }

    private fun styleToggle(b: TextView, on: Boolean) { b.background = a.round(if (on) C.ACCENT_DARK else C.CARD_T, 20, C.LINE) }

    private fun updateButtons() {
        followBtn.visibility = if (liveMode) View.VISIBLE else View.GONE
        liveBtn.visibility = if (liveMode) View.GONE else View.VISIBLE
    }

    private fun setTrack(pts: List<TrackPoint>, fit: Boolean) {
        track.setTrack(pts); profile.setTrack(pts, track.scaleMax)
        stats = if (pts.size > 1) Track.stats(pts) else null
        legendMid.text = fmt(track.scaleMax / 2, 0); legendHi.text = fmt(track.scaleMax, 0) + " km/h"
        if (fit) fit() else if (liveMode && follow) centerLast()
        showInfo(); map.invalidate()
    }

    private fun select(i: Int, fromMap: Boolean) {
        val pts = track.points
        if (i !in pts.indices) return
        track.selected = i; profile.selected = i; map.invalidate()
        if (liveMode && follow) { follow = false; styleToggle(followBtn, false) }
        if (!fromMap) { val g = track.geo[i]; if (!map.boundingBox.contains(g)) map.controller.animateTo(g) }
        showInfo()
    }

    private fun showInfo() {
        val pts = track.points; val i = track.selected
        if (i in pts.indices) {
            val p = pts[i]
            title.text = fmt(p.v) + " km/h"; title.setTextColor(SpeedColors.color(p.v, track.scaleMax))
            titleSide.text = timeFmt.format(Date(p.t)) + "  ·  km " + fmt(p.dist / 1000, 2)
            sub.text = "Horizontal ${fmt(p.vh)} km/h · Vertikal ${fmt(p.vz)} m/s\n" +
                "Höhe ${fmt(p.alt, 0)} m · Neigung ${fmt(p.slope, 0)}° · GPS ±${fmt(p.acc, 0)} m" +
                (if (p.sats > 0) " · ${p.sats} Sat." else "")
        } else {
            title.text = heading; title.setTextColor(C.TEXT); titleSide.text = ""
            val st = stats
            sub.text = if (st == null) (if (liveMode) "Starte das Tracking – die Route erscheint hier live." else "Keine GPS-Daten in dieser Fahrt.")
            else st.line() + "\nFinger über die Linie oder das Profil ziehen für Details."
        }
    }

    private fun fit() {
        val g = track.geo
        if (g.isEmpty()) return
        if (g.size == 1) { map.controller.setCenter(g[0]); map.controller.setZoom(15.0); return }
        map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(g).increaseByScale(1.5f), true, a.dp(30)) }
    }

    private fun centerMe(userClick: Boolean) {
        val g = me.position()
        if (g == null) { if (userClick) android.widget.Toast.makeText(a, "Noch keine Position", android.widget.Toast.LENGTH_SHORT).show(); return }
        centeredOnMe = true
        map.controller.setZoom(maxOf(map.zoomLevelDouble, 16.0)); map.controller.animateTo(g)
    }

    private fun centerLast() { track.geo.lastOrNull()?.let { map.controller.animateTo(it) } }

    /** Wird alle ~2 s aufgerufen, solange die Karte sichtbar ist. */
    fun tick() {
        map.invalidate()   // eigene Position aktualisieren
        if (!centeredOnMe && track.points.isEmpty()) centerMe(false)
        if (!liveMode) return
        val pts = synchronized(SkiState.track) { ArrayList(SkiState.track) }
        if (pts.size == track.points.size) return
        val first = !fitted && pts.isNotEmpty()
        setTrack(pts, first)
        if (pts.isNotEmpty()) fitted = true
    }

    fun showLive() {
        liveMode = true; heading = "Aktuelle Fahrt"; sessionFile = null; follow = true; styleToggle(followBtn, true)
        track.selected = -1; profile.selected = -1; fitted = false; updateButtons()
        setTrack(emptyList(), false); tick()
    }

    fun showFile(f: File) {
        val name = Track.niceName(f)
        liveMode = false; heading = name; sessionFile = f; track.selected = -1; profile.selected = -1; updateButtons()
        setTrack(emptyList(), false); sub.text = "Lade …"
        Track.io.execute {
            val pts = runCatching { Track.load(f) }.getOrDefault(emptyList())
            a.runOnUiThread { if (!liveMode && heading == name) setTrack(pts, true) }
        }
    }
}
