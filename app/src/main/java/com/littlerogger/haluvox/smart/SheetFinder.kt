package com.littlerogger.haluvox.smart

import android.graphics.Bitmap
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.shrinkTo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Acha uma foto de papel fotografada em cima de uma mesa. Procura as linhas retas mais fortes da imagem e escolhe as quatro
 * que melhor fecham uma folha. Sem IA: a borda do papel é reta, e isso basta.
 */
object SheetFinder {
    /** Os cantos em 0..1, no sentido do relógio a partir do alto à esquerda, e o quanto dá para confiar neles, de 0 a 1. */
    class Sheet(val corners: List<Float>, val trust: Float)

    private const val SIDE = 360
    private const val ANGLES = 180
    private const val LINES = 26

    fun find(photo: Bitmap): Sheet? {
        val small = photo.shrinkTo(SIDE)
        return find(Photos.pixels(small), small.width, small.height).also { if (small !== photo) small.recycle() }
    }

    /** A reta a·x + b·y = rho; [flat] é mais deitada que em pé. */
    private class Line(val a: Float, val b: Float, val rho: Float) { val flat get() = abs(b) > abs(a) }

    internal fun find(pixels: IntArray, w: Int, h: Int): Sheet? {
        val (gx, gy, force) = edges(pixels, w, h)
        val lines = lines(gx, gy, force, w, h)
        val across = lines.filter { it.flat }; val down = lines.filter { !it.flat }
        var best: List<Float>? = null
        var top = 0f; var trust = 0f
        for (i in across.indices) for (j in i + 1 until across.size) for (k in down.indices) for (l in k + 1 until down.size) {
            val (upper, lower) = listOf(across[i], across[j]).sortedBy { it.at(w / 2f) }
            val (left, right) = listOf(down[k], down[l]).sortedBy { it.beside(h / 2f) }
            val c = listOf(cross(upper, left), cross(upper, right), cross(lower, right), cross(lower, left)).map { it ?: return@map null }
            if (c.any { it == null }) continue
            val q = c.map { it!! }
            if (q.any { (x, y) -> x < -w * OUT || x > w * (1 + OUT) || y < -h * OUT || y > h * (1 + OUT) }) continue
            val area = area(q) / (w * h)
            if (area < 0.12f || !square(q)) continue
            // De cada lado, quanto da linha tem mesmo uma borda embaixo. O pior lado manda: três bordas boas não fazem uma folha.
            val sides = (0..3).map { support(q[it], q[(it + 1) % 4], gx, gy, force, w, h) }
            val score = sides.average().toFloat() * 0.45f + sides.min() * 0.55f
            // Entre a borda do papel e a da imagem impressa nele, vale a de fora.
            val worth = score * (0.75f + 0.25f * min(1f, area * 1.4f))
            if (worth > top) { top = worth; trust = score; best = q.flatMap { (x, y) -> listOf((x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f)) } }
        }
        return best?.let { Sheet(it, trust) }
    }

    /** Força e direção das bordas, no canal de cor em que cada uma aparece mais. */
    private fun edges(pixels: IntArray, w: Int, h: Int): Triple<FloatArray, FloatArray, FloatArray> {
        val gx = FloatArray(w * h); val gy = FloatArray(w * h); val force = FloatArray(w * h)
        for (ch in 0..2) {
            val v = blur(FloatArray(w * h) { (pixels[it] shr (16 - 8 * ch) and 0xFF).toFloat() }, w, h)
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                val dx = v[i - w + 1] + 2 * v[i + 1] + v[i + w + 1] - v[i - w - 1] - 2 * v[i - 1] - v[i + w - 1]
                val dy = v[i + w - 1] + 2 * v[i + w] + v[i + w + 1] - v[i - w - 1] - 2 * v[i - w] - v[i - w + 1]
                val f = hypot(dx, dy)
                if (f > force[i]) { force[i] = f; gx[i] = dx; gy[i] = dy }
            }
        }
        // Só a crista de cada borda conta.
        val thin = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val step = if (abs(gx[i]) > abs(gy[i])) 1 else w
            if (force[i] >= force[i - step] && force[i] > force[i + step]) thin[i] = force[i]
        }
        // Contraste local: numa mesa escura e numa clara a borda vale o mesmo, até certo ponto.
        val strong = thin.filter { it > 0 }.sorted().let { if (it.isEmpty()) 1f else it[(it.size * 0.92f).toInt().coerceAtMost(it.size - 1)] }.coerceIn(20f, 70f)
        for (i in thin.indices) { thin[i] = min(1f, thin[i] / strong).let { if (it < 0.18f) 0f else it }; val n = hypot(gx[i], gy[i]); if (n > 0) { gx[i] /= n; gy[i] /= n } }
        return Triple(gx, gy, thin)
    }

    private fun blur(v: FloatArray, w: Int, h: Int): FloatArray {
        val a = FloatArray(v.size); val b = FloatArray(v.size)
        val k = floatArrayOf(1f, 4f, 6f, 4f, 1f)
        for (y in 0 until h) for (x in 0 until w) { var s = 0f; for (d in -2..2) s += k[d + 2] * v[y * w + (x + d).coerceIn(0, w - 1)]; a[y * w + x] = s / 16 }
        for (y in 0 until h) for (x in 0 until w) { var s = 0f; for (d in -2..2) s += k[d + 2] * a[(y + d).coerceIn(0, h - 1) * w + x]; b[y * w + x] = s / 16 }
        return b
    }

    /** Transformada de Hough: cada ponto de borda vota nas retas que passam por ele com a inclinação dele. */
    private fun lines(gx: FloatArray, gy: FloatArray, force: FloatArray, w: Int, h: Int): List<Line> {
        val reach = hypot(w.toFloat(), h.toFloat()).roundToInt() + 1
        val votes = Array(ANGLES) { FloatArray(2 * reach + 1) }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (force[i] == 0f) continue
            val lean = (atan2(gy[i], gx[i]) * ANGLES / PI).roundToInt()
            for (d in -6..6) {
                val t = (lean + d).mod(ANGLES)
                val r = (x * cos(t * PI / ANGLES) + y * sin(t * PI / ANGLES)).roundToInt() + reach
                val vote = force[i] * (1f - abs(d) * 0.1f)
                votes[t][r] += vote
                // Uma borda nunca cai certinha num ponto e num grau inteiros.
                if (r > 0) votes[t][r - 1] += vote / 2
                if (r < 2 * reach) votes[t][r + 1] += vote / 2
            }
        }
        val out = ArrayList<Line>()
        // As mais fortes de cada direção, sem repetir a mesma borda.
        for (flat in listOf(true, false)) {
            val found = ArrayList<Line>()
            val left = Array(ANGLES) { t -> if ((t in 45..135) == flat) votes[t].copyOf() else FloatArray(0) }
            while (found.size < LINES) {
                var bt = -1; var br = 0; var bv = min(w, h) * 0.11f
                for (t in left.indices) for (r in left[t].indices) if (left[t][r] > bv) { bv = left[t][r]; bt = t; br = r }
                if (bt < 0) break
                found += fit(cos(bt * PI / ANGLES).toFloat(), sin(bt * PI / ANGLES).toFloat(), (br - reach).toFloat(), gx, gy, force, w, h)
                for (dt in -5..5) {
                    val t = (bt + dt).mod(ANGLES)
                    if (left[t].isEmpty()) continue
                    // Ao passar de 180 graus a mesma reta aparece do outro lado do centro.
                    val at = if (bt + dt in 0 until ANGLES) br else 2 * reach - br
                    for (r in at - 5..at + 5) if (r in left[t].indices) left[t][r] = 0f
                }
            }
            out += found
        }
        return out
    }

    /** Encosta a reta nos pontos de borda que estão perto dela e apontam para o mesmo lado. */
    private fun fit(a: Float, b: Float, rho: Float, gx: FloatArray, gy: FloatArray, force: FloatArray, w: Int, h: Int): Line {
        var line = Line(a, b, rho)
        for (near in listOf(3.5f, 2f)) {
            var n = 0f; var mx = 0f; var my = 0f; var xx = 0f; var xy = 0f; var yy = 0f
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val f = force[i]
                if (f == 0f || abs(line.a * x + line.b * y - line.rho) > near || abs(gx[i] * line.a + gy[i] * line.b) < 0.9f) continue
                n += f; mx += f * x; my += f * y; xx += f * x * x; xy += f * x * y; yy += f * y * y
            }
            if (n < 8f) return line
            mx /= n; my /= n
            // A direção em que os pontos mais se espalham é a da reta.
            val lean = 0.5f * atan2(2 * (xy / n - mx * my), (xx / n - mx * mx) - (yy / n - my * my))
            val na = -sin(lean); val nb = cos(lean)
            if (abs(na * a + nb * b) < 0.98f) return line
            line = Line(na, nb, na * mx + nb * my)
        }
        return line
    }

    private fun Line.at(x: Float) = if (abs(b) < 1e-4f) Float.MAX_VALUE else (rho - a * x) / b
    private fun Line.beside(y: Float) = if (abs(a) < 1e-4f) Float.MAX_VALUE else (rho - b * y) / a

    private fun cross(p: Line, q: Line): Pair<Float, Float>? {
        val d = p.a * q.b - q.a * p.b
        return if (abs(d) < 0.25f) null else (p.rho * q.b - q.rho * p.b) / d to (p.a * q.rho - q.a * p.rho) / d
    }

    private fun area(q: List<Pair<Float, Float>>) = abs((0..3).sumOf { i -> val (x, y) = q[i]; val (u, v) = q[(i + 1) % 4]; (x * v - u * y).toDouble() }.toFloat()) / 2

    /** Cantos entre 55 e 125 graus e lados opostos parecidos: o que uma folha vista de cima, meio de lado, pode ter. */
    private fun square(q: List<Pair<Float, Float>>): Boolean {
        val sides = (0..3).map { i -> val (x, y) = q[i]; val (u, v) = q[(i + 1) % 4]; u - x to v - y }
        val long = sides.map { (x, y) -> hypot(x, y) }
        if (long.min() < 12f || max(long[0], long[2]) / min(long[0], long[2]) > 1.8f || max(long[1], long[3]) / min(long[1], long[3]) > 1.8f) return false
        return (0..3).all { i -> val (x, y) = sides[i]; val (u, v) = sides[(i + 1) % 4]; abs(x * u + y * v) / (long[i] * long[(i + 1) % 4]) < 0.57f }
    }

    private fun support(p: Pair<Float, Float>, q: Pair<Float, Float>, gx: FloatArray, gy: FloatArray, force: FloatArray, w: Int, h: Int): Float {
        val dx = q.first - p.first; val dy = q.second - p.second
        val n = max(8, hypot(dx, dy).roundToInt())
        val nx = -dy / n; val ny = dx / n
        var sum = 0f; var seen = 0
        for (s in 0..n) {
            val x = p.first + dx * s / n; val y = p.second + dy * s / n
            if (x < 2 || y < 2 || x > w - 3 || y > h - 3) continue
            seen++
            var best = 0f
            for (d in -2..2) {
                val i = (y + ny * d).roundToInt().coerceIn(0, h - 1) * w + (x + nx * d).roundToInt().coerceIn(0, w - 1)
                if (force[i] > 0 && abs(gx[i] * nx + gy[i] * ny) > 0.9f) best = max(best, force[i])
            }
            sum += best
        }
        // Um lado quase todo para fora da imagem não prova nada.
        return if (seen < n * 0.5f) 0f else sum / seen
    }

    private const val OUT = 0.04f
}
