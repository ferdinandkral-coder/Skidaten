package at.ferdinand.skitracker

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

/** Eine erkannte Liftfahrt (Indizes in der Punktliste). */
data class LiftRide(val from: Int, val to: Int, val startT: Long, val durS: Double, val gain: Double,
                    val lengthM: Double, val kmh: Double) {
    var kind = ""; var name: String? = null; var fromOsm = false
}

class OsmLift(val kind: String, val name: String?, val lat: DoubleArray, val lon: DoubleArray)

object Lifts {
    private val KINDS = mapOf(
        "cable_car" to "Pendelbahn", "gondola" to "Gondelbahn", "mixed_lift" to "Kombibahn",
        "chair_lift" to "Sessellift", "drag_lift" to "Schlepplift", "t-bar" to "Schlepplift",
        "j-bar" to "Schlepplift", "platter" to "Tellerlift", "rope_tow" to "Seillift", "magic_carpet" to "Förderband")

    fun color(kind: String) = when {
        kind.contains("Gondel") || kind.contains("Pendel") || kind.contains("Kombi") || kind.contains("Bahn") -> C.ACCENT
        kind.contains("Sessel") -> C.GREEN
        kind.contains("Schlepp") || kind.contains("Teller") || kind.contains("Seil") || kind.contains("Förder") -> C.YELLOW
        else -> C.SUB
    }

    /** Liftfahrten = längere Abschnitte mit stetigem Steigen (aus Barometer/Kalman). */
    fun detect(p: List<TrackPoint>): List<LiftRide> {
        val n = p.size
        if (n < 10) return emptyList()
        val vz = DoubleArray(n) { i ->
            var s = 0.0; var k = 0
            for (j in max(0, i - 3)..min(n - 1, i + 3)) { s += p[j].vz; k++ }
            s / k
        }
        val res = ArrayList<LiftRide>()
        var i = 0
        while (i < n) {
            if (vz[i] <= 0.4) { i++; continue }
            var last = i; var j = i
            while (j < n) {
                if (vz[j] > 0.4) last = j
                else if (p[j].t - p[last].t > 30000 || vz[j] < -0.8) break
                j++
            }
            val dur = (p[last].t - p[i].t) / 1000.0
            val gain = if (!p[i].alt.isNaN() && !p[last].alt.isNaN()) p[last].alt - p[i].alt
                       else (i until last).sumOf { k -> p[k].vz * (p[k + 1].t - p[k].t) / 1000.0 }
            if (gain > 30 && dur > 60) {
                val len = p[last].dist - p[i].dist
                var vh = 0.0; for (k in i..last) vh += p[k].vh
                vh /= (last - i + 1)
                val r = LiftRide(i, last, p[i].t, dur, gain, len, if (dur > 0) len / dur * 3.6 else 0.0)
                r.kind = when { vh < 4.5 -> "Aufstieg zu Fuß"; r.kmh >= 16 -> "Gondel / Kuppelbahn"; else -> "Sessel- / Schlepplift" }
                res += r
            }
            i = last + 1
        }
        return res
    }

    /** Punkte, die in einem Lift (oder beim Aufstieg) liegen. */
    fun mask(n: Int, rides: List<LiftRide>) = BooleanArray(n).also { m -> rides.forEach { r -> for (k in r.from..r.to) m[k] = true } }

    fun download(box: DoubleArray): String {
        val q = String.format(Locale.US, "[out:json][timeout:25];way[\"aerialway\"](%.5f,%.5f,%.5f,%.5f);out geom;",
            box[0], box[1], box[2], box[3])
        val c = URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 40000
        c.setRequestProperty("User-Agent", "SkiTracker-Android/2")
        c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
        if (c.responseCode != 200) throw RuntimeException("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    fun parse(txt: String): List<OsmLift> {
        val out = ArrayList<OsmLift>()
        val els = JSONObject(txt).getJSONArray("elements")
        for (e in 0 until els.length()) {
            val el = els.getJSONObject(e)
            val tags = el.optJSONObject("tags") ?: continue
            val kind = KINDS[tags.optString("aerialway")] ?: continue
            val g = el.optJSONArray("geometry") ?: continue
            if (g.length() < 2) continue
            val la = DoubleArray(g.length()) { g.getJSONObject(it).getDouble("lat") }
            val lo = DoubleArray(g.length()) { g.getJSONObject(it).getDouble("lon") }
            out += OsmLift(kind, tags.optString("name").ifBlank { null }, la, lo)
        }
        return out
    }

    /** Ordnet jeder Fahrt den Lift zu, dessen Seillinie im Mittel am nächsten liegt (< 60 m). */
    fun match(p: List<TrackPoint>, rides: List<LiftRide>, lifts: List<OsmLift>) {
        for (r in rides) {
            if (r.kind == "Aufstieg zu Fuß") continue
            var best: OsmLift? = null; var bd = 60.0
            val step = max(1, (r.to - r.from) / 30)
            for (l in lifts) {
                var sum = 0.0; var k = 0; var i = r.from
                while (i <= r.to) { sum += dist(p[i].lat, p[i].lon, l); k++; i += step }
                val m = sum / k
                if (m < bd) { bd = m; best = l }
            }
            best?.let { r.kind = it.kind; r.name = it.name; r.fromOsm = true }
        }
    }

    private fun dist(lat: Double, lon: Double, l: OsmLift): Double {
        val kx = 111320.0 * cos(Math.toRadians(lat)); val ky = 110540.0
        var best = Double.MAX_VALUE
        for (i in 0 until l.lat.size - 1) {
            val ax = (l.lon[i] - lon) * kx; val ay = (l.lat[i] - lat) * ky
            val bx = (l.lon[i + 1] - lon) * kx; val by = (l.lat[i + 1] - lat) * ky
            val dx = bx - ax; val dy = by - ay; val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val x = ax + t * dx; val y = ay + t * dy
            best = min(best, sqrt(x * x + y * y))
        }
        return best
    }
}

/** Dauerhafter Speicher der heruntergeladenen Liftdaten – funktioniert danach auch offline. */
object LiftCache {
    private var loadedCount = -1
    private var lifts: List<OsmLift> = emptyList()

    private fun dir(ctx: android.content.Context) = java.io.File(ctx.filesDir, "lifts").apply { mkdirs() }

    private fun boxOf(f: java.io.File): DoubleArray? =
        f.name.removeSuffix(".json").split('_').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 4 }?.toDoubleArray()

    @Synchronized fun covered(ctx: android.content.Context, b: DoubleArray): Boolean =
        dir(ctx).listFiles()?.any { f -> boxOf(f)?.let { c -> b[0] >= c[0] && b[1] >= c[1] && b[2] <= c[2] && b[3] <= c[3] } == true } == true

    @Synchronized fun all(ctx: android.content.Context): List<OsmLift> {
        val files = dir(ctx).listFiles()?.filter { it.name.endsWith(".json") } ?: emptyList()
        if (files.size != loadedCount) {
            val seen = HashSet<String>()
            lifts = files.flatMap { runCatching { Lifts.parse(it.readText()) }.getOrDefault(emptyList()) }
                .filter { seen.add(it.kind + it.name + it.lat[0] + it.lon[0]) }
            loadedCount = files.size
        }
        return lifts
    }

    /** Lädt die Lifte rund um box (mit Rand) herunter, falls noch nicht gespeichert. Blockiert – nicht im UI-Thread aufrufen. */
    fun fetch(ctx: android.content.Context, box: DoubleArray, margin: Double = 0.04) {
        if (covered(ctx, box)) return
        val big = doubleArrayOf(box[0] - margin, box[1] - margin, box[2] + margin, box[3] + margin)
        val txt = Lifts.download(big)
        Lifts.parse(txt)  // prüfen, ob gültig
        java.io.File(dir(ctx), String.format(Locale.US, "%.4f_%.4f_%.4f_%.4f.json", big[0], big[1], big[2], big[3])).writeText(txt)
    }
}
