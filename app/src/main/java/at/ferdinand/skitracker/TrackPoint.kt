package at.ferdinand.skitracker

import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.*

/** Ein Messpunkt (1 pro Sekunde). v/vh in km/h, vz in m/s. */
data class TrackPoint(
    val t: Long, val lat: Double, val lon: Double, val alt: Double,
    val v: Double, val vh: Double, val vz: Double, val slope: Double,
    val acc: Double, val sats: Int, var dist: Double = 0.0
)

object Track {
    const val HEADER = "time,lat,lon,alt_m,v3d_kmh,vh_kmh,vz_ms,slope_deg,gps_acc_m,sats\n"
    val io = Executors.newSingleThreadExecutor()

    fun toCsv(p: TrackPoint) = String.format(Locale.US, "%d,%.6f,%.6f,%.1f,%.2f,%.2f,%.2f,%.1f,%.1f,%d\n",
        p.t, p.lat, p.lon, p.alt, p.v, p.vh, p.vz, p.slope, p.acc, p.sats)

    fun dist3d(a: TrackPoint, b: TrackPoint): Double {
        if (b.v < 2) return 0.0  // Stillstand: GPS-Zittern nicht als Strecke zählen
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
        val hz = 6371000.0 * sqrt(dLat * dLat + dLon * dLon)
        val dz = if (a.alt.isNaN() || b.alt.isNaN()) 0.0 else b.alt - a.alt
        return sqrt(hz * hz + dz * dz)
    }

    fun load(f: File): List<TrackPoint> {
        val out = ArrayList<TrackPoint>()
        f.forEachLine { l ->
            val c = l.split(',')
            if (c.size < 9 || c[0] == "time") return@forEachLine
            runCatching {
                TrackPoint(c[0].toLong(), c[1].toDouble(), c[2].toDouble(), c[3].toDouble(), c[4].toDouble(),
                    c[5].toDouble(), c[6].toDouble(), c[7].toDouble(), c[8].toDouble(), c.getOrNull(9)?.toIntOrNull() ?: 0)
            }.getOrNull()?.let { if (it.lat != 0.0 || it.lon != 0.0) out += it }
        }
        for (i in 1 until out.size) out[i].dist = out[i - 1].dist + dist3d(out[i - 1], out[i])
        return out
    }

    fun niceName(f: File): String = runCatching {
        val d = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).parse(f.name.removePrefix("ski_").removeSuffix(".csv"))!!
        SimpleDateFormat("EEE, dd.MM.yyyy · HH:mm", Locale.GERMAN).format(d)
    }.getOrDefault(f.name)

    data class Stats(val durMs: Long, val distKm: Double, val maxV: Double, val avgV: Double,
                     val descent: Double, val ascent: Double, val runs: Int) {
        fun line(): String {
            val m = durMs / 60000
            return String.format(Locale.GERMAN, "%.1f km · max %.1f km/h · Ø %.0f km/h\n↓ %,.0f Hm · %d Abfahrten · %d:%02d h",
                distKm, maxV, avgV, descent, runs, m / 60, m % 60)
        }
    }

    /**
     * Robuste Höchstgeschwindigkeit: Der Wert muss ~3 s gehalten werden (Minimum von 3 Punkten),
     * Lifte und ungenaue GPS-Punkte zählen nicht. So verfälschen einzelne Ausreißer den Max-Wert nicht.
     * Rückgabe: Index und Wert.
     */
    fun robustMax(p: List<TrackPoint>, skip: BooleanArray?): Pair<Int, Double> {
        var best = -1; var bv = 0.0
        for (i in 1 until p.size - 1) {
            if (skip != null && (skip[i - 1] || skip[i] || skip[i + 1])) continue
            if (p[i].acc > 20) continue
            val v = minOf(p[i - 1].v, p[i].v, p[i + 1].v)
            if (v > bv) { bv = v; best = i }
        }
        return best to bv
    }

    fun stats(p: List<TrackPoint>): Stats {
        val lift = Lifts.mask(p.size, Lifts.detect(p))
        val maxV = robustMax(p, lift).second
        var sum = 0.0; var n = 0; var desc = 0.0; var asc = 0.0; var runs = 0
        var ref = Double.NaN; var runD = 0.0; var climb = 0.0
        for ((i, q) in p.withIndex()) {
            if (lift[i]) { if (runD > 50) runs++; runD = 0.0; climb = 0.0; ref = Double.NaN; continue }
            if (q.v > 3) { sum += q.v; n++ }
            if (q.alt.isNaN()) continue
            if (ref.isNaN()) ref = q.alt
            if (q.alt < ref - 2) { val d = ref - q.alt; desc += d; runD += d; climb = 0.0; ref = q.alt }
            else if (q.alt > ref + 2) {
                val d = q.alt - ref; asc += d; climb += d; ref = q.alt
                if (climb > 20) { if (runD > 50) runs++; runD = 0.0 }
            }
        }
        if (runD > 50) runs++
        return Stats(if (p.size > 1) p.last().t - p.first().t else 0, (p.lastOrNull()?.dist ?: 0.0) / 1000,
            maxV, if (n > 0) sum / n else 0.0, desc, asc, runs)
    }
}

/** Farbskala blau → cyan → grün → gelb → orange → rot mit fließendem Übergang. */
object SpeedColors {
    private val stops = floatArrayOf(0f, .2f, .4f, .6f, .8f, 1f)
    val colors = intArrayOf(0xFF2B6CFF.toInt(), 0xFF00C8FF.toInt(), 0xFF2EE59D.toInt(),
        0xFFFFE14D.toInt(), 0xFFFF8A1F.toInt(), 0xFFFF2D55.toInt())

    fun scaleMax(maxV: Double) = max(30.0, ceil(maxV / 10) * 10)

    fun color(v: Double, max: Double): Int {
        val f = (v / max).coerceIn(0.0, 1.0).toFloat()
        var i = 0
        while (i < stops.size - 2 && f > stops[i + 1]) i++
        val t = ((f - stops[i]) / (stops[i + 1] - stops[i])).coerceIn(0f, 1f)
        val a = colors[i]; val b = colors[i + 1]
        fun ch(s: Int) = (((a shr s) and 0xFF) + (((b shr s) and 0xFF) - ((a shr s) and 0xFF)) * t).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
