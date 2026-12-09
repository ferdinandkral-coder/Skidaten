package at.ferdinand.skitracker

import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class LivePage(private val a: MainActivity) {
    val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val speed = a.text("0,0", 96f, C.TEXT).apply {
        gravity = Gravity.CENTER; includeFontPadding = false
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val phase = a.text("Bereit", 13f, C.TEXT, true).apply {
        setPadding(a.dp(14), a.dp(5), a.dp(14), a.dp(5)); background = a.round(C.CARD, 14, C.LINE)
    }
    private val vals = HashMap<String, TextView>()
    private val satBig = a.text("–", 26f, C.TEXT, true)
    private val satSub = a.text("", 12.5f, C.SUB).apply { setLineSpacing(0f, 1.2f) }
    private val accRow = a.text("", 13f, C.TEXT)
    private val quality = a.text("", 12f, C.BG, true).apply { setPadding(a.dp(10), a.dp(3), a.dp(10), a.dp(3)) }
    private val baro = a.text("", 12f, C.SUB)
    private val btn = a.text("Start", 18f, Color.WHITE, true).apply { gravity = Gravity.CENTER }

    init {
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(16)) }
        col.addView(speed, lp(MATCH, WRAP))
        col.addView(a.text("km/h  ·  echte Geschwindigkeit entlang des Hangs", 12.5f, C.SUB).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        col.addView(phase, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(10); bottomMargin = a.dp(16) })
        val keys = listOf("Max" to "km/h", "Ø Fahrt" to "km/h", "Strecke" to "km", "Horizontal" to "km/h", "Vertikal" to "m/s",
            "Neigung" to "°", "Höhe" to "m", "Tiefenmeter" to "Hm", "Höhenmeter" to "Hm", "Abfahrten" to "", "Max G" to "g", "Zeit" to "")
        keys.chunked(3).forEach { rowKeys ->
            val row = LinearLayout(a)
            rowKeys.forEachIndexed { i, (k, u) ->
                val card = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL; background = a.round(C.CARD, 14)
                    setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))
                }
                card.addView(a.text(if (u.isEmpty()) k.uppercase() else "${k.uppercase()} · $u", 10.5f, C.SUB, true))
                val v = a.text("–", 21f, C.TEXT, true); card.addView(v); vals[k] = v
                row.addView(card, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = a.dp(8) })
            }
            col.addView(row, lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        }
        val g = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; background = a.round(C.CARD, 14)
            setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        }
        val gh = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        gh.addView(a.text("GPS / GNSS", 10.5f, C.SUB, true), lp(0, WRAP, 1f)); gh.addView(quality)
        g.addView(gh); g.addView(satBig); g.addView(satSub)
        g.addView(accRow, lp(MATCH, WRAP).apply { topMargin = a.dp(8) })
        g.addView(baro, lp(MATCH, WRAP).apply { topMargin = a.dp(4) })
        col.addView(g, lp(MATCH, WRAP))
        root.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        btn.setOnClickListener { a.toggleTracking() }
        root.addView(btn, lp(MATCH, a.dp(58)).apply { setMargins(a.dp(16), a.dp(4), a.dp(16), a.dp(12)) })
    }

    private fun set(k: String, v: String) { vals[k]?.text = v }

    fun render() {
        val s = SkiState
        speed.text = fmt(s.speed * 3.6)
        phase.text = if (s.running) s.phase else "Bereit"
        btn.text = if (s.running) "Stopp" else "Start"
        btn.background = a.round(if (s.running) C.RED else C.ACCENT, 16)
        val end = if (s.running) System.currentTimeMillis() else s.endMs
        val t = if (s.startMs > 0 && end > 0) (end - s.startMs) / 1000 else 0L
        set("Max", fmt(s.maxSpeed * 3.6)); set("Ø Fahrt", fmt(if (s.movingTime > 10) s.distance / s.movingTime * 3.6 else 0.0))
        set("Strecke", fmt(s.distance / 1000, 2)); set("Horizontal", fmt(s.vh * 3.6)); set("Vertikal", fmt(s.vz))
        set("Neigung", fmt(s.slopeDeg, 0)); set("Höhe", fmt(s.alt, 0)); set("Tiefenmeter", fmt(s.descent, 0))
        set("Höhenmeter", fmt(s.ascent, 0)); set("Abfahrten", s.runs.toString()); set("Max G", fmt(s.maxG, 2))
        set("Zeit", String.format("%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60))

        val fresh = SystemClock.elapsedRealtime() - s.lastFixMs < 5000 && !s.gpsAcc.isNaN()
        val acc = s.gpsAcc.toDouble()
        val (q, qc) = when {
            !fresh -> "Suche …" to C.SUB
            !s.gpsFix -> "Nur WLAN" to C.YELLOW
            acc <= 5 -> "Sehr gut" to C.GREEN
            acc <= 10 -> "Gut" to C.LIME
            acc <= 20 -> "Mittel" to C.YELLOW
            else -> "Schwach" to C.RED
        }
        quality.text = q; quality.background = a.round(qc, 10)
        satBig.text = "${s.satsUsed} / ${s.satsVisible} Satelliten"
        satSub.text = "genutzt / sichtbar · Signal Ø ${fmt(s.cn0, 0)} dB-Hz\n" + s.constellations.ifEmpty { "–" }
        accRow.text = if (fresh && !s.gpsFix) "Position nur aus WLAN/Mobilfunk (±${fmt(acc, 0)} m) – für die Geschwindigkeit braucht es echtes GPS. Geh ins Freie."
            else if (fresh) "Genauigkeit:  horiz. ±${fmt(acc, 0)} m   vert. ±${fmt(s.vAcc.toDouble(), 0)} m   " +
            "Speed ±${fmt(s.sAcc * 3.6)} km/h" else "Noch kein GPS-Fix – am besten unter freiem Himmel warten."
        baro.text = if (s.hasBaro) "Barometer aktiv – Höhenänderung auf ~10 cm genau" else "Kein Barometer – Höhe nur aus GPS"
    }
}
