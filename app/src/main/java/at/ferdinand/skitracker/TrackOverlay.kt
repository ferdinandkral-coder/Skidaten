package at.ferdinand.skitracker

import android.graphics.*
import android.view.MotionEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Route mit Farbverlauf nach Geschwindigkeit; Finger auf der Linie = Daten des Punkts. */
class TrackOverlay(private val d: Float, private val onSelect: (Int) -> Unit) : Overlay() {
    var points: List<TrackPoint> = emptyList(); private set
    var geo: List<GeoPoint> = emptyList(); private set
    var scaleMax = 60.0; private set
    var maxIdx = -1; private set
    var maxV = 0.0; private set
    var selected = -1

    private val casing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 7.5f * d; color = 0xFF0A0F18.toInt()
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 4.5f * d
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 12f * d; typeface = Typeface.DEFAULT_BOLD }
    private val pt = Point()
    private var dIdx = IntArray(0); private var dX = FloatArray(0); private var dY = FloatArray(0); private var dN = 0
    private var scrubbing = false

    fun setTrack(p: List<TrackPoint>) {
        points = p; geo = p.map { GeoPoint(it.lat, it.lon) }
        val rm = Track.robustMax(p, Lifts.mask(p.size, Lifts.detect(p)))
        maxIdx = rm.first; maxV = rm.second
        scaleMax = SpeedColors.scaleMax(maxV)
        if (selected >= p.size) selected = -1
        if (dIdx.size < p.size) { dIdx = IntArray(p.size); dX = FloatArray(p.size); dY = FloatArray(p.size) }
        dN = 0
    }

    override fun draw(c: Canvas, mv: MapView, shadow: Boolean) {
        if (shadow) return
        dN = 0
        if (geo.size < 2) return
        val pj = mv.projection
        var lx = 0f; var ly = 0f
        for (i in geo.indices) {
            pj.toPixels(geo[i], pt)
            val x = pt.x.toFloat(); val y = pt.y.toFloat()
            if (dN == 0 || i == geo.lastIndex || abs(x - lx) + abs(y - ly) >= 3f * d) {
                dIdx[dN] = i; dX[dN] = x; dY[dN] = y; dN++; lx = x; ly = y
            }
        }
        for (k in 1 until dN) c.drawLine(dX[k - 1], dY[k - 1], dX[k], dY[k], casing)
        for (k in 1 until dN) {
            val a = dIdx[k - 1]; val b = dIdx[k]
            var s = 0.0
            for (j in a..b) s += points[j].v
            line.color = SpeedColors.color(s / (b - a + 1), scaleMax)
            c.drawLine(dX[k - 1], dY[k - 1], dX[k], dY[k], line)
        }
        dot(c, pj, 0, C.GREEN, 6f)
        dot(c, pj, geo.lastIndex, C.RED, 6f)
        if (maxIdx >= 0) {
            dot(c, pj, maxIdx, SpeedColors.color(maxV, scaleMax), 5f)
            pj.toPixels(geo[maxIdx], pt)
            val txt = "▲ " + fmt(maxV) + " km/h"
            val tw = label.measureText(txt)
            val x = pt.x.toFloat(); val y = pt.y.toFloat() - 16 * d
            fill.color = 0xE6101826.toInt()
            c.drawRoundRect(x - tw / 2 - 8 * d, y - 14 * d, x + tw / 2 + 8 * d, y + 6 * d, 10 * d, 10 * d, fill)
            c.drawText(txt, x - tw / 2, y, label)
        }
        if (selected in geo.indices) dot(c, pj, selected, SpeedColors.color(points[selected].v, scaleMax), 8f)
    }

    private fun dot(c: Canvas, pj: Projection, i: Int, color: Int, r: Float) {
        pj.toPixels(geo[i], pt)
        fill.color = Color.WHITE; c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), (r + 2.5f) * d, fill)
        fill.color = color; c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r * d, fill)
    }

    override fun onTouchEvent(e: MotionEvent, mv: MapView): Boolean {
        if (dN < 2) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val i = nearest(e.x, e.y, 28f * d, mv)
                if (i >= 0) { scrubbing = true; select(i, mv); return true }
            }
            MotionEvent.ACTION_MOVE -> if (scrubbing) {
                val i = nearest(e.x, e.y, Float.MAX_VALUE, mv)
                if (i >= 0) select(i, mv)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> scrubbing = false
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (scrubbing) { scrubbing = false; return true }
        }
        return false
    }

    private fun select(i: Int, mv: MapView) {
        if (i == selected) return
        selected = i; onSelect(i); mv.invalidate()
    }

    private fun nearest(x: Float, y: Float, maxD: Float, mv: MapView): Int {
        var best = -1; var bd = if (maxD == Float.MAX_VALUE) Float.MAX_VALUE else maxD * maxD
        for (k in 0 until dN) {
            val dx = dX[k] - x; val dy = dY[k] - y; val dd = dx * dx + dy * dy
            if (dd < bd) { bd = dd; best = k }
        }
        if (best < 0) return -1
        // genaue Suche zwischen den gezeichneten Nachbarpunkten
        val pj = mv.projection
        val lo = dIdx[max(0, best - 1)]; val hi = dIdx[min(dN - 1, best + 1)]
        var bi = dIdx[best]; var bdd = Float.MAX_VALUE
        for (j in lo..hi) {
            pj.toPixels(geo[j], pt)
            val dx = pt.x - x; val dy = pt.y - y; val dd = dx * dx + dy * dy
            if (dd < bdd) { bdd = dd; bi = j }
        }
        return bi
    }
}
