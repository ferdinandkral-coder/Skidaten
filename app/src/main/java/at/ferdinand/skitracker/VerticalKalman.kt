package at.ferdinand.skitracker

/**
 * Kalman-Filter für die Vertikalbewegung. Zustand: Höhe h, Vertikalgeschwindigkeit v, Accel-Bias b.
 * Vorhersage mit der vertikalen Beschleunigung (Accelerometer, auf Schwerkraftachse projiziert),
 * Korrektur mit der Barometer-Höhe (oder GPS-Höhe, falls kein Barometer).
 */
class VerticalKalman(private val qAcc: Double = 2.0, private val qBias: Double = 0.02) {
    var h = 0.0; var v = 0.0; var b = 0.0
    var initialized = false
    private val p = arrayOf(doubleArrayOf(100.0, 0.0, 0.0), doubleArrayOf(0.0, 10.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))

    fun predict(a: Double, dt: Double) {
        if (!initialized) return
        val ac = a - b
        h += v * dt + 0.5 * ac * dt * dt
        v += ac * dt
        val f = arrayOf(doubleArrayOf(1.0, dt, -0.5 * dt * dt), doubleArrayOf(0.0, 1.0, -dt), doubleArrayOf(0.0, 0.0, 1.0))
        val fp = Array(3) { i -> DoubleArray(3) { j -> (0..2).sumOf { k -> f[i][k] * p[k][j] } } }
        val g = doubleArrayOf(0.5 * dt * dt, dt, 0.0)
        for (i in 0..2) for (j in 0..2) p[i][j] = (0..2).sumOf { k -> fp[i][k] * f[j][k] } + g[i] * g[j] * qAcc
        p[2][2] += qBias * dt
    }

    fun update(z: Double, r: Double) {
        if (!initialized) { h = z; initialized = true; return }
        val s = p[0][0] + r
        val k = DoubleArray(3) { p[it][0] / s }
        val y = z - h
        h += k[0] * y; v += k[1] * y; b += k[2] * y
        val row0 = p[0].copyOf()
        for (i in 0..2) for (j in 0..2) p[i][j] -= k[i] * row0[j]
    }
}
