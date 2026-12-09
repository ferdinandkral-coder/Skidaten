package at.ferdinand.skitracker

import android.graphics.*
import android.os.SystemClock
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** Eigene Position: blauer Punkt mit Genauigkeitskreis (gelb = nur WLAN). */
class MyLocationOverlay(private val d: Float) : Overlay() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pt = Point()

    fun position(): GeoPoint? =
        if (SkiState.lat.isNaN() || SystemClock.elapsedRealtime() - SkiState.lastFixMs > 60000) null
        else GeoPoint(SkiState.lat, SkiState.lon)

    override fun draw(c: Canvas, mv: MapView, shadow: Boolean) {
        if (shadow) return
        val g = position() ?: return
        mv.projection.toPixels(g, pt)
        val x = pt.x.toFloat(); val y = pt.y.toFloat()
        val col = if (SkiState.gpsFix) 0xFF2D7DFF.toInt() else C.YELLOW
        val acc = SkiState.gpsAcc
        if (!acc.isNaN()) {
            val r = mv.projection.metersToPixels(acc)
            p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or 0x30000000
            c.drawCircle(x, y, r, p)
        }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE; c.drawCircle(x, y, 9f * d, p)
        p.color = col; c.drawCircle(x, y, 6.5f * d, p)
    }
}
