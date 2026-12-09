package at.ferdinand.skitracker

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View

/** Höhenprofil (Fläche) + Geschwindigkeit (farbige Linie) über die Strecke. Mit Finger abfahrbar. */
class ProfileView(ctx: Context, private val onSelect: (Int) -> Unit) : View(ctx) {
    private var pts: List<TrackPoint> = emptyList()
    private var sMax = 60.0
    var selected = -1
        set(v) { field = v; invalidate() }
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val altLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = 0xFF6F86A8.toInt() }
    private val spd = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; strokeCap = Paint.Cap.ROUND }
    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 1.5f * d }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.SUB; textSize = 10.5f * d }
    private val grid = Paint().apply { color = 0x1FFFFFFF; strokeWidth = 1f }

    fun setTrack(p: List<TrackPoint>, scaleMax: Double) {
        pts = p; sMax = scaleMax
        if (selected >= p.size) selected = -1
        invalidate()
    }

    private fun xOf(i: Int, w: Float): Float {
        val tot = pts.last().dist
        return if (tot > 0) (pts[i].dist / tot * w).toFloat() else i.toFloat() / (pts.size - 1) * w
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val top = 16 * d; val bot = height - 2 * d; val ch = bot - top
        for (k in 0..2) { val y = top + ch * k / 2; c.drawLine(0f, y, w, y, grid) }
        if (pts.size < 2) {
            txt.textAlign = Paint.Align.CENTER; c.drawText("Noch keine Daten", w / 2, height / 2f, txt); txt.textAlign = Paint.Align.LEFT
            return
        }
        var aMin = Double.MAX_VALUE; var aMax = -Double.MAX_VALUE
        for (p in pts) if (!p.alt.isNaN()) { if (p.alt < aMin) aMin = p.alt; if (p.alt > aMax) aMax = p.alt }
        if (aMax > aMin - 1 && aMin != Double.MAX_VALUE) {
            val range = maxOf(aMax - aMin, 20.0)
            val area = Path(); val outline = Path(); var started = false; var lx = -10f; var lastX = 0f
            for (i in pts.indices) {
                val a = pts[i].alt; if (a.isNaN()) continue
                val x = xOf(i, w); if (x - lx < 1.5f * d && i != pts.lastIndex) continue
                val y = (bot - (a - aMin) / range * ch * 0.92).toFloat()
                if (!started) { area.moveTo(x, bot); area.lineTo(x, y); outline.moveTo(x, y); started = true }
                else { area.lineTo(x, y); outline.lineTo(x, y) }
                lx = x; lastX = x
            }
            area.lineTo(lastX, bot); area.close()
            fill.shader = LinearGradient(0f, top, 0f, bot, 0x664A6A96, 0x084A6A96, Shader.TileMode.CLAMP)
            c.drawPath(area, fill); c.drawPath(outline, altLine)
            c.drawText("Höhe ${fmt(aMin, 0)}–${fmt(aMax, 0)} m", 0f, 11 * d, txt)
        }
        var lx = -1f; var ly = 0f
        for (i in pts.indices) {
            val x = xOf(i, w); val y = (bot - (pts[i].v / sMax).coerceIn(0.0, 1.0) * ch).toFloat()
            if (lx < 0) { lx = x; ly = y; continue }
            if (x - lx >= 1.5f * d || i == pts.lastIndex) {
                spd.color = SpeedColors.color(pts[i].v, sMax)
                c.drawLine(lx, ly, x, y, spd); lx = x; ly = y
            }
        }
        txt.textAlign = Paint.Align.RIGHT
        c.drawText("Speed 0–${fmt(sMax, 0)} km/h  ·  ${fmt(pts.last().dist / 1000, 1)} km", w, 11 * d, txt)
        txt.textAlign = Paint.Align.LEFT
        if (selected in pts.indices) {
            val x = xOf(selected, w); val y = (bot - (pts[selected].v / sMax).coerceIn(0.0, 1.0) * ch).toFloat()
            c.drawLine(x, top, x, bot, sel)
            fill.shader = null
            fill.color = Color.WHITE; c.drawCircle(x, y, 5.5f * d, fill)
            fill.color = SpeedColors.color(pts[selected].v, sMax); c.drawCircle(x, y, 3.5f * d, fill)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pts.size < 2) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val f = (e.x / width).coerceIn(0f, 1f)
                val tot = pts.last().dist
                val i = if (tot > 0) {
                    val target = f * tot
                    var lo = 0; var hi = pts.lastIndex
                    while (lo < hi) { val m = (lo + hi) / 2; if (pts[m].dist < target) lo = m + 1 else hi = m }
                    lo
                } else (f * pts.lastIndex).toInt()
                if (i != selected) { selected = i; onSelect(i) }
            }
        }
        return true
    }
}
