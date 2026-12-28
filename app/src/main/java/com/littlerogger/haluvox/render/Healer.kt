package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.littlerogger.haluvox.model.Silhouette
import com.littlerogger.haluvox.model.Stroke
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Apaga objetos preenchendo a área com pedaços parecidos do resto da foto (PatchMatch em várias escalas).
 * A busca roda numa cópia pequena da vizinhança; o que se aplica na foto são os deslocamentos encontrados,
 * então a exportação em alta resolução copia textura de verdade e fica igual ao preview.
 */
object Healer {
    /** De onde copiar cada pixel: deslocamentos em uma região [x0],[y0] de [w]x[h], numa foto de lado maior [side]. */
    class Fill(val side: Int, val x0: Int, val y0: Int, val w: Int, val h: Int, val hole: BooleanArray, val dx: IntArray, val dy: IntArray)

    private const val WORK = 230   // lado maior da região na busca
    private const val R = 3        // raio do retalho (7x7)

    /** Apaga um traço em [small], a foto em resolução de trabalho, e do mesmo jeito em [large], se houver. */
    fun patch(small: Bitmap, large: Bitmap?, s: Stroke) {
        val stroke = if (s.shape == null) s else outline(s.shape)
        val fill = solve(small, stroke) ?: return
        apply(small, fill, stroke)
        large?.let { apply(it, fill, stroke) }
    }

    /** Uma silhueta como uma passada de dedo em zigue-zague, para os aparelhos sem memória para a IA. */
    private fun outline(shape: Silhouette): Stroke {
        val bits = shape.toBits()
        val step = max(2, max(shape.w, shape.h) / 90)
        val points = ArrayList<Float>()
        for ((n, y) in (step / 2 until shape.h step step).withIndex()) {
            val row = (0 until shape.w).filter { bits[y * shape.w + it] }
            if (row.isEmpty()) continue
            val ends = listOf(row.first(), row.last()).let { if (n % 2 == 0) it else it.reversed() }
            for (x in ends) { points += x / shape.w.toFloat(); points += y / shape.h.toFloat() }
        }
        return Stroke(points.ifEmpty { listOf(0f, 0f) }, 1.2f * step / max(shape.w, shape.h))
    }

    fun solve(photo: Bitmap, stroke: Stroke): Fill? {
        val pw = photo.width
        val ph = photo.height
        val long = max(pw, ph)
        val r = stroke.radius * long
        val xs = stroke.points.filterIndexed { i, _ -> i % 2 == 0 }.map { it * pw }
        val ys = stroke.points.filterIndexed { i, _ -> i % 2 == 1 }.map { it * ph }
        if (xs.isEmpty()) return null
        val left = xs.min() - r; val right = xs.max() + r
        val top = ys.min() - r; val bottom = ys.max() + r
        // Vizinhança com fartura de textura para copiar
        val pad = max(max(right - left, bottom - top) * 1.1f, long * 0.07f)
        val rx0 = max(0f, left - pad); val ry0 = max(0f, top - pad)
        val rx1 = min(pw.toFloat(), right + pad); val ry1 = min(ph.toFloat(), bottom + pad)
        val scale = min(1f, WORK / max(rx1 - rx0, ry1 - ry0))
        val side = max(1, (long * scale).toInt())
        val exact = side / long.toFloat()
        val x0 = floor(rx0 * exact).toInt(); val y0 = floor(ry0 * exact).toInt()
        val w = min(ceil(rx1 * exact).toInt(), (pw * exact).toInt()) - x0
        val h = min(ceil(ry1 * exact).toInt(), (ph * exact).toInt()) - y0
        if (w < 4 * R || h < 4 * R) return null

        // Reduz por metades, para a cópia pequena não ficar serrilhada
        var twice = 1
        while (exact * twice < 0.5f) twice *= 2
        var work = Bitmap.createBitmap(w * twice, h * twice, Bitmap.Config.ARGB_8888)
        Canvas(work).apply { scale(twice.toFloat(), twice.toFloat()); translate(-x0.toFloat(), -y0.toFloat()); scale(exact, exact) }
            .drawBitmap(photo, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        while (work.width > w) work = Bitmap.createScaledBitmap(work, work.width / 2, work.height / 2, true)
        val hole = mask(w, h, stroke, exact * pw, exact * ph, side, x0, y0, grow = 1.5f)
        if (hole.none { it } || hole.count { it } > w * h * 0.7f) return null
        val (dx, dy) = PatchMatch(Photos.pixels(work), hole, w, h).run()
        work.recycle()
        return Fill(side, x0, y0, w, h, hole, dx, dy)
    }

    internal fun strokePath(s: Stroke, w: Float, h: Float) = Path().apply {
        moveTo(s.points[0] * w, s.points[1] * h)
        if (s.points.size == 2) lineTo(s.points[0] * w + 0.1f, s.points[1] * h)
        for (i in 2 until s.points.size step 2) lineTo(s.points[i] * w, s.points[i + 1] * h)
    }

    internal fun brush(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = width; color = Color.WHITE
    }

    private fun mask(w: Int, h: Int, s: Stroke, fullW: Float, fullH: Float, side: Int, x0: Int, y0: Int, grow: Float): BooleanArray {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { translate(-x0.toFloat(), -y0.toFloat()) }.drawPath(strokePath(s, fullW, fullH), brush(2 * s.radius * side + 2 * grow))
        return Photos.pixels(bitmap).map { it ushr 24 > 20 }.toBooleanArray().also { bitmap.recycle() }
    }

    /** Copia os pedaços para dentro do traço, com borda suave. Funciona em qualquer tamanho da mesma foto. */
    private fun apply(photo: Bitmap, f: Fill, s: Stroke) {
        val k = max(photo.width, photo.height) / f.side.toFloat()
        val left = max(0, floor(f.x0 * k).toInt()); val top = max(0, floor(f.y0 * k).toInt())
        val w = min(photo.width, ceil((f.x0 + f.w) * k).toInt()) - left
        val h = min(photo.height, ceil((f.y0 + f.h) * k).toInt()) - top
        val alpha = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val feather = max(1f, 1.2f * k)
        Canvas(alpha).apply { translate(-left.toFloat(), -top.toFloat()) }.drawPath(
            strokePath(s, photo.width.toFloat(), photo.height.toFloat()),
            brush(2 * s.radius * max(photo.width, photo.height)).apply { maskFilter = android.graphics.BlurMaskFilter(feather, android.graphics.BlurMaskFilter.Blur.NORMAL) },
        )
        val cover = java.nio.ByteBuffer.allocate(alpha.rowBytes * h).also { alpha.copyPixelsToBuffer(it) }.array()
        val stride = alpha.rowBytes
        val from = IntArray(w * h).also { photo.getPixels(it, 0, w, left, top, w, h) }
        val to = from.copyOf()
        fun source(x: Int, y: Int) = from[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]
        for (y in 0 until h) for (x in 0 until w) {
            val a = (cover[y * stride + x].toInt() and 0xFF) / 255f
            if (a == 0f) continue
            // Média dos quatro deslocamentos vizinhos: esconde a emenda entre retalhos de origens diferentes.
            val gx = (x + left + 0.5f) / k - f.x0 - 0.5f; val gy = (y + top + 0.5f) / k - f.y0 - 0.5f
            val ix = floor(gx).toInt(); val iy = floor(gy).toInt()
            var r = 0f; var g = 0f; var b = 0f; var total = 0f
            for (n in 0..3) {
                val cx = (ix + (n and 1)).coerceIn(0, f.w - 1); val cy = (iy + (n shr 1)).coerceIn(0, f.h - 1)
                val c = cy * f.w + cx
                if (!f.hole[c]) continue
                val weight = (1f - kotlin.math.abs(gx - ix - (n and 1))) * (1f - kotlin.math.abs(gy - iy - (n shr 1))) + 1e-4f
                val p = source(x + (f.dx[c] * k).toInt(), y + (f.dy[c] * k).toInt())
                r += weight * (p shr 16 and 0xFF); g += weight * (p shr 8 and 0xFF); b += weight * (p and 0xFF); total += weight
            }
            if (total == 0f) continue
            val old = from[y * w + x]
            fun mix(o: Int, v: Float) = (o + (v / total - o) * a + 0.5f).toInt().coerceIn(0, 255)
            to[y * w + x] = (0xFF shl 24) or (mix(old shr 16 and 0xFF, r) shl 16) or (mix(old shr 8 and 0xFF, g) shl 8) or mix(old and 0xFF, b)
        }
        photo.setPixels(to, 0, w, left, top, w, h)
        alpha.recycle()
    }

    /** Busca, para cada retalho que toca o buraco, o retalho mais parecido fora dele, do grosso para o fino. */
    internal class PatchMatch(private val pixels: IntArray, private val hole: BooleanArray, private val w: Int, private val h: Int) {
        private class Level(val w: Int, val h: Int, val c: FloatArray, val hole: BooleanArray)

        private val random = Random(5)

        fun run(): Pair<IntArray, IntArray> {
            val levels = ArrayList<Level>()
            levels += Level(w, h, FloatArray(w * h * 3) { (pixels[it / 3] shr (16 - 8 * (it % 3)) and 0xFF).toFloat() }, hole.copyOf())
            while (min(levels.last().w, levels.last().h) > 8 * R && levels.last().hole.any { it } && thickness(levels.last()) > R) levels += half(levels.last())
            var dx = IntArray(0); var dy = IntArray(0)
            var previous: Level? = null
            for (l in levels.asReversed()) {
                val ok = usable(l)
                val valid = l.hole.indices.filter { ok[it] }.toIntArray()
                if (valid.isEmpty()) continue
                val old = previous
                val ndx = IntArray(l.w * l.h); val ndy = IntArray(l.w * l.h)
                for (y in 0 until l.h) for (x in 0 until l.w) {
                    val i = y * l.w + x
                    if (!near(l, x, y)) continue
                    if (old != null) {
                        val j = min(y / 2, old.h - 1) * old.w + min(x / 2, old.w - 1)
                        ndx[i] = dx[j] * 2; ndy[i] = dy[j] * 2
                    }
                    if (old == null || !fits(l, ok, x + ndx[i], y + ndy[i])) pick(l, valid, x, y, ndx, ndy, i)
                }
                if (old == null) seed(l)
                else vote(l, ndx, ndy)
                repeat(if (l === levels[0]) 3 else 6) {
                    search(l, ok, valid, ndx, ndy)
                    vote(l, ndx, ndy)
                }
                dx = ndx; dy = ndy
                previous = l
            }
            return dx to dy
        }

        /** O buraco já está preenchido em [pixels]: só procura, para cada ponto dele, o lugar da foto de verdade que mais se parece. */
        fun alike(): Pair<IntArray, IntArray>? {
            val l = Level(w, h, FloatArray(w * h * 3) { (pixels[it / 3] shr (16 - 8 * (it % 3)) and 0xFF).toFloat() }, hole)
            val ok = usable(l)
            val valid = l.hole.indices.filter { ok[it] }.toIntArray()
            if (valid.isEmpty()) return null
            val dx = IntArray(w * h); val dy = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) if (near(l, x, y)) pick(l, valid, x, y, dx, dy, y * w + x)
            repeat(4) { search(l, ok, valid, dx, dy) }
            return dx to dy
        }

        private fun thickness(l: Level): Int { // quantas erosões o buraco aguenta
            var current = l.hole
            var n = 0
            while (current.any { it } && n < 64) {
                val next = BooleanArray(current.size) { i ->
                    val x = i % l.w; val y = i / l.w
                    current[i] && (x == 0 || current[i - 1]) && (x == l.w - 1 || current[i + 1]) && (y == 0 || current[i - l.w]) && (y == l.h - 1 || current[i + l.w])
                }
                current = next; n++
            }
            return n
        }

        private fun half(l: Level): Level {
            val w = (l.w + 1) / 2; val h = (l.h + 1) / 2
            val c = FloatArray(w * h * 3); val hole = BooleanArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var n = 0
                val o = (y * w + x) * 3
                for (k in 0..3) {
                    val i = min(2 * y + (k shr 1), l.h - 1) * l.w + min(2 * x + (k and 1), l.w - 1)
                    if (l.hole[i]) continue
                    n++
                    for (ch in 0..2) c[o + ch] += l.c[i * 3 + ch]
                }
                if (n > 0) for (ch in 0..2) c[o + ch] /= n
                hole[y * w + x] = n == 0 || (0..3).any { k -> l.hole[min(2 * y + (k shr 1), l.h - 1) * l.w + min(2 * x + (k and 1), l.w - 1)] }
            }
            return Level(w, h, c, hole)
        }

        /** Centros de retalho inteiros e limpos: só deles se pode copiar. */
        private fun usable(l: Level) = BooleanArray(l.w * l.h) { i ->
            val x = i % l.w; val y = i / l.w
            if (x < R || y < R || x >= l.w - R || y >= l.h - R) false
            else (-R..R).all { v -> (-R..R).none { u -> l.hole[i + v * l.w + u] } }
        }

        private fun near(l: Level, x: Int, y: Int): Boolean {
            for (v in max(0, y - R)..min(l.h - 1, y + R)) for (u in max(0, x - R)..min(l.w - 1, x + R)) if (l.hole[v * l.w + u]) return true
            return false
        }

        private fun fits(l: Level, ok: BooleanArray, x: Int, y: Int) = x in 0 until l.w && y in 0 until l.h && ok[y * l.w + x]

        private fun pick(l: Level, valid: IntArray, x: Int, y: Int, dx: IntArray, dy: IntArray, i: Int) {
            val s = valid[random.nextInt(valid.size)]
            dx[i] = s % l.w - x; dy[i] = s / l.w - y
        }

        /** Primeira aproximação: de fora para dentro, cada pixel recebe a média dos vizinhos já conhecidos. */
        private fun seed(l: Level) {
            val known = BooleanArray(l.hole.size) { !l.hole[it] }
            var left = l.hole.count { it }
            while (left > 0) {
                val ready = ArrayList<Int>()
                for (i in l.hole.indices) if (!known[i]) {
                    val x = i % l.w; val y = i / l.w
                    var n = 0; var r = 0f; var g = 0f; var b = 0f
                    for (v in max(0, y - 1)..min(l.h - 1, y + 1)) for (u in max(0, x - 1)..min(l.w - 1, x + 1)) {
                        val j = v * l.w + u
                        if (known[j]) { n++; r += l.c[j * 3]; g += l.c[j * 3 + 1]; b += l.c[j * 3 + 2] }
                    }
                    if (n > 0) { l.c[i * 3] = r / n; l.c[i * 3 + 1] = g / n; l.c[i * 3 + 2] = b / n; ready += i }
                }
                if (ready.isEmpty()) return
                ready.forEach { known[it] = true }
                left -= ready.size
            }
        }

        private fun distance(l: Level, x: Int, y: Int, sx: Int, sy: Int, limit: Float): Float {
            var sum = 0f
            for (v in -R..R) {
                val ty = y + v
                if (ty < 0 || ty >= l.h) continue
                for (u in -R..R) {
                    val tx = x + u
                    if (tx < 0 || tx >= l.w) continue
                    val a = (ty * l.w + tx) * 3; val b = ((sy + v) * l.w + sx + u) * 3
                    val r = l.c[a] - l.c[b]; val g = l.c[a + 1] - l.c[b + 1]; val bl = l.c[a + 2] - l.c[b + 2]
                    sum += (r * r + g * g + bl * bl) * if (l.hole[ty * l.w + tx]) 1f else 2.5f // o que é foto de verdade manda mais
                }
                if (sum > limit) return sum
            }
            return sum
        }

        private fun search(l: Level, ok: BooleanArray, valid: IntArray, dx: IntArray, dy: IntArray) {
            for (pass in 0..1) {
                val step = if (pass == 0) 1 else -1
                val ys = if (pass == 0) 0 until l.h else (l.h - 1) downTo 0
                for (y in ys) for (x in if (pass == 0) 0 until l.w else (l.w - 1) downTo 0) {
                    if (!near(l, x, y)) continue
                    val i = y * l.w + x
                    var best = distance(l, x, y, x + dx[i], y + dy[i], Float.MAX_VALUE)
                    fun attempt(ox: Int, oy: Int) {
                        if (!fits(l, ok, x + ox, y + oy)) return
                        val d = distance(l, x, y, x + ox, y + oy, best)
                        if (d < best) { best = d; dx[i] = ox; dy[i] = oy }
                    }
                    if (x - step in 0 until l.w && near(l, x - step, y)) attempt(dx[i - step], dy[i - step])
                    if (y - step in 0 until l.h && near(l, x, y - step)) attempt(dx[i - step * l.w], dy[i - step * l.w])
                    var reach = max(l.w, l.h)
                    while (reach >= 1) {
                        attempt(dx[i] + random.nextInt(-reach, reach + 1), dy[i] + random.nextInt(-reach, reach + 1))
                        reach /= 2
                    }
                    val s = valid[random.nextInt(valid.size)]
                    attempt(s % l.w - x, s / l.w - y)
                }
            }
        }

        /** Cada pixel do buraco vira a média do que os retalhos em volta sugerem para ele. */
        private fun vote(l: Level, dx: IntArray, dy: IntArray) {
            val next = l.c.copyOf()
            for (y in 0 until l.h) for (x in 0 until l.w) {
                val i = y * l.w + x
                if (!l.hole[i]) continue
                var r = 0f; var g = 0f; var b = 0f; var total = 0f
                for (v in -R..R) for (u in -R..R) {
                    val px = x + u; val py = y + v
                    if (px < 0 || py < 0 || px >= l.w || py >= l.h) continue
                    val p = py * l.w + px
                    val sx = x + dx[p]; val sy = y + dy[p]
                    if (sx < 0 || sy < 0 || sx >= l.w || sy >= l.h) continue
                    val weight = 1f / (1 + u * u + v * v)
                    val s = (sy * l.w + sx) * 3
                    r += weight * l.c[s]; g += weight * l.c[s + 1]; b += weight * l.c[s + 2]; total += weight
                }
                if (total > 0) { next[i * 3] = r / total; next[i * 3 + 1] = g / total; next[i * 3 + 2] = b / total }
            }
            next.copyInto(l.c)
        }
    }
}
