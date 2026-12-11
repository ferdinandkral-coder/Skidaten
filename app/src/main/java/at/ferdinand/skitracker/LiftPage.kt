package at.ferdinand.skitracker

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LiftPage(private val a: MainActivity) {
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(16)) }
    val root = ScrollView(a).apply { addView(list) }
    private val tf = SimpleDateFormat("HH:mm", Locale.GERMAN)

    private var loading = false
    private var failMs = 0L

    fun refresh() {
        val pts = a.sessionPoints()
        val rides = Lifts.detect(pts)
        val box = bbox(pts)
        var status = ""
        if (box != null && rides.isNotEmpty()) {
            val cached = LiftCache.all(a)
            Lifts.match(pts, rides, cached)
            val covered = LiftCache.covered(a, box)
            val named = rides.any { it.fromOsm }
            status = when {
                covered -> "Liftnamen aus OpenStreetMap (offline gespeichert)"
                loading -> "Lade Liftdaten aus OpenStreetMap …"
                System.currentTimeMillis() - failMs < 60000 ->
                    if (named) "Offline – gespeicherte Liftdaten verwendet" else "Offline – Lifttyp aus Geschwindigkeit geschätzt"
                else -> { load(box); "Lade Liftdaten aus OpenStreetMap …" }
            }
        }
        render(a.sessionName(), pts, rides, status)
    }

    private fun bbox(p: List<TrackPoint>): DoubleArray? {
        if (p.isEmpty()) return null
        return doubleArrayOf(p.minOf { it.lat }, p.minOf { it.lon }, p.maxOf { it.lat }, p.maxOf { it.lon })
    }

    private fun load(box: DoubleArray) {
        if (loading) return
        loading = true
        Track.io.execute {
            val ok = runCatching { LiftCache.fetch(a, box) }.isSuccess
            a.runOnUiThread { loading = false; if (!ok) failMs = System.currentTimeMillis(); refresh() }
        }
    }

    private fun dur(s: Double): String { val m = (s / 60).toLong(); return if (m >= 60) "${m / 60}:%02d h".format(m % 60) else "$m min" }

    private fun render(name: String, pts: List<TrackPoint>, rides: List<LiftRide>, status: String) {
        list.removeAllViews()
        list.addView(a.text("Lifte", 28f, C.TEXT, true))
        list.addView(a.text(listOf(name, status).filter { it.isNotEmpty() }.joinToString(" · "), 12f, C.SUB),
            lp(MATCH, WRAP).apply { bottomMargin = a.dp(14) })
        val lifts = rides.filter { it.kind != "Aufstieg zu Fuß" }
        if (lifts.isEmpty()) {
            list.addView(a.text(if (pts.isEmpty()) "Noch keine Daten. Starte eine Fahrt oder öffne eine unter „Fahrten“."
                else "In dieser Fahrt wurde noch keine Liftfahrt erkannt (ab 30 Hm Steigung).", 15f, C.SUB))
            return
        }
        val liftS = lifts.sumOf { it.durS }; val km = lifts.sumOf { it.lengthM } / 1000
        grid(listOf(
            "Liftfahrten" to lifts.size.toString(), "Zeit im Lift" to dur(liftS), "Höhenmeter" to fmt(lifts.sumOf { it.gain }, 0),
            "Lift-km" to fmt(km, 1), "Ø km/h" to fmt(if (liftS > 0) km / liftS * 3600 else 0.0), "Längste · Hm" to fmt(lifts.maxOf { it.gain }, 0)))

        // Zeitaufteilung Abfahrt / Lift / Pause
        val total = if (pts.size > 1) (pts.last().t - pts.first().t) / 1000.0 else 0.0
        if (total > 0) {
            val inLift = BooleanArray(pts.size); rides.forEach { r -> for (k in r.from..r.to) inLift[k] = true }
            var ski = 0.0
            for (k in 1 until pts.size) if (!inLift[k] && pts[k].v > 5) ski += (pts[k].t - pts[k - 1].t).coerceAtMost(5000) / 1000.0
            val pause = (total - ski - liftS).coerceAtLeast(0.0)
            val card = card()
            card.addView(a.text("ZEITAUFTEILUNG", 10.5f, C.SUB, true))
            val bar = LinearLayout(a).apply { clipToOutline = true; background = a.round(C.LINE, 6) }
            for ((v, c) in listOf(ski to C.RED, liftS to C.ACCENT, pause to C.LINE))
                bar.addView(View(a).apply { setBackgroundColor(c) }, lp(0, a.dp(12), v.toFloat().coerceAtLeast(0.001f)))
            card.addView(bar, lp(MATCH, a.dp(12)).apply { topMargin = a.dp(8); bottomMargin = a.dp(6) })
            fun pct(v: Double) = fmt(v / total * 100, 0) + " %"
            card.addView(a.text("● Abfahrt ${dur(ski)} (${pct(ski)})   ● Lift ${dur(liftS)} (${pct(liftS)})   ● Pause ${dur(pause)}", 12.5f, C.TEXT))
            list.addView(card, lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        }

        // Meistgefahren
        val groups = lifts.groupBy { it.name ?: it.kind }.entries.sortedByDescending { it.value.size }.take(5)
        val top = card()
        top.addView(a.text("MEISTGEFAHREN", 10.5f, C.SUB, true), lp(MATCH, WRAP).apply { bottomMargin = a.dp(4) })
        for ((n, rs) in groups) {
            val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, a.dp(4), 0, a.dp(4)) }
            row.addView(badge(rs[0].kind))
            row.addView(a.text(n, 15f, C.TEXT, true).apply { setPadding(a.dp(10), 0, 0, 0) }, lp(0, WRAP, 1f))
            row.addView(a.text("${rs.size}×  ·  ${fmt(rs.sumOf { it.gain }, 0)} Hm", 13f, C.SUB))
            top.addView(row)
        }
        list.addView(top, lp(MATCH, WRAP).apply { bottomMargin = a.dp(14) })

        list.addView(a.text("Alle Fahrten", 18f, C.TEXT, true), lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        lifts.forEachIndexed { i, r ->
            val c = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL; background = a.round(C.CARD, 14)
                setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12)); setOnClickListener { a.openMapAt(r.from) }
            }
            c.addView(a.text("${i + 1}", 15f, C.SUB, true), lp(a.dp(28), WRAP))
            val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            t.addView(a.text(r.name ?: r.kind, 16f, C.TEXT, true))
            t.addView(a.text((if (r.name != null) r.kind + " · " else if (!r.fromOsm) "geschätzt · " else "") +
                "${tf.format(Date(r.startT))} · ${dur(r.durS)} · ${fmt(r.lengthM / 1000, 1)} km · ${fmt(r.kmh)} km/h", 12.5f, C.SUB))
            c.addView(t, lp(0, WRAP, 1f))
            c.addView(a.text("↑ " + fmt(r.gain, 0), 16f, Lifts.color(r.kind), true))
            list.addView(c, lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        }
        list.addView(a.text("Antippen zeigt den Lift auf der Karte.", 12f, C.SUB))
    }

    private fun card() = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL; background = a.round(C.CARD, 14); setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
    }

    private fun badge(kind: String) = View(a).apply {
        background = a.round(Lifts.color(kind), 5); layoutParams = lp(a.dp(10), a.dp(10))
    }

    private fun grid(items: List<Pair<String, String>>) {
        items.chunked(3).forEach { row ->
            val r = LinearLayout(a)
            row.forEachIndexed { i, (k, v) ->
                val c = card()
                c.addView(a.text(k.uppercase(), 10.5f, C.SUB, true)); c.addView(a.text(v, 21f, C.TEXT, true))
                r.addView(c, lp(0, WRAP, 1f).apply { if (i > 0) marginStart = a.dp(8) })
            }
            list.addView(r, lp(MATCH, WRAP).apply { bottomMargin = a.dp(8) })
        }
    }
}
