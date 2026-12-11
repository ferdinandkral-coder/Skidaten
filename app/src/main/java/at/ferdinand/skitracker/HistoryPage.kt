package at.ferdinand.skitracker

import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

class HistoryPage(private val a: MainActivity) {
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(16)) }
    val root = ScrollView(a).apply { addView(list) }

    fun refresh() {
        list.removeAllViews()
        list.addView(a.text("Fahrten", 28f, C.TEXT, true))
        list.addView(a.text("Antippen = auf der Karte öffnen (Lift-Statistik im Tab „Lifte“) · lange drücken = löschen", 12f, C.SUB),
            lp(MATCH, WRAP).apply { bottomMargin = a.dp(14) })
        if (SkiState.running) list.addView(card("● Aktuelle Fahrt (live)", "läuft gerade", null) { a.openLive() })
        val files = a.getExternalFilesDir(null)?.listFiles()?.filter { it.name.endsWith(".csv") }
            ?.sortedByDescending { it.name } ?: emptyList()
        if (files.isEmpty() && !SkiState.running) list.addView(a.text("Noch keine Fahrten aufgezeichnet.", 15f, C.SUB))
        for (f in files) {
            if (SkiState.running && f == SkiState.logFile) continue
            val c = card(Track.niceName(f), "wird berechnet …", f) { a.openFile(f) }
            list.addView(c)
            val subTv = c.tag as TextView
            Track.io.execute {
                val st = runCatching { Track.load(f) }.getOrNull()?.takeIf { it.size > 1 }?.let { Track.stats(it) }
                a.runOnUiThread { subTv.text = st?.line() ?: "keine GPS-Daten" }
            }
        }
    }

    private fun card(title: String, sub: String, f: File?, onClick: () -> Unit): View {
        val c = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL; background = a.round(C.CARD, 14)
            setPadding(a.dp(14), a.dp(12), a.dp(10), a.dp(12))
        }
        val texts = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(a.text(title, 16f, C.TEXT, true))
        val s = a.text(sub, 12.5f, C.SUB).apply { setLineSpacing(0f, 1.2f) }
        texts.addView(s)
        c.addView(texts, lp(0, WRAP, 1f))
        if (f != null) {
            c.addView(a.pill("Teilen") { a.share(f) })
            c.setOnLongClickListener {
                AlertDialog.Builder(a).setTitle("Fahrt löschen?").setMessage(title)
                    .setPositiveButton("Löschen") { _, _ -> f.delete(); File(f.path + ".lifts.json").delete(); refresh() }
                    .setNegativeButton("Abbrechen", null).show()
                true
            }
        }
        c.setOnClickListener { onClick() }
        c.tag = s
        c.layoutParams = lp(MATCH, WRAP).apply { bottomMargin = a.dp(10) }
        return c
    }
}
