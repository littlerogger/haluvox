package com.littlerogger.haluvox.render

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * O fundo que a IA imaginou para um buraco, num quadrado de [side] pontos com canto em [x0],[y0], em pontos da foto de
 * trabalho. A IA responde sempre em [SIZE] pontos, pouco para uma foto grande: o grão e a textura que faltam vêm do
 * lugar mais parecido da própria foto.
 */
class Backing(val x0: Int, val y0: Int, val side: Int, val fill: IntArray, private val grid: Int, private val hole: BooleanArray, private val dx: IntArray, private val dy: IntArray) {

    /**
     * Cobre o buraco numa área [w] x [h] de [pixels], que começa em [left],[top] de uma foto [k] vezes maior que a de
     * trabalho. [cover] diz quanto cobrir em cada ponto, de 0 a 1.
     */
    fun paint(pixels: IntArray, w: Int, h: Int, left: Int, top: Int, k: Float, cover: (Int) -> Float) {
        val span = side * k
        val soft = shrink(pixels, w, h, left, top, k)
        val from = pixels.copyOf()
        val a = FloatArray(3); val b = FloatArray(3)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val amount = cover(i)
            if (amount <= 0f) continue
            // Onde este ponto cai no quadrado, de 0 a 1.
            val u = (x + left + 0.5f - x0 * k) / span; val v = (y + top + 0.5f - y0 * k) / span
            sample(fill, SIZE, u, v, a)
            val gx = floor(u * grid).toInt().coerceIn(0, grid - 1); val gy = floor(v * grid).toInt().coerceIn(0, grid - 1)
            val c = gy * grid + gx
            if (hole[c]) {
                val sx = x + (dx[c] * span / grid).toInt(); val sy = y + (dy[c] * span / grid).toInt()
                if (sx in 0 until w && sy in 0 until h) {
                    sample(soft, SIZE, (sx + left + 0.5f - x0 * k) / span, (sy + top + 0.5f - y0 * k) / span, b)
                    val p = from[sy * w + sx]
                    for (ch in 0..2) a[ch] += (p shr (16 - 8 * ch) and 0xFF) - b[ch]
                }
            }
            val old = from[i]
            var out = 0xFF
            for (ch in 0..2) { val o = old shr (16 - 8 * ch) and 0xFF; out = out shl 8 or (o + (a[ch] - o) * amount + 0.5f).toInt().coerceIn(0, 255) }
            pixels[i] = out
        }
    }

    /** O quadrado da foto com a mesma nitidez da resposta da IA: o que a foto tem a mais é a textura a copiar. */
    private fun shrink(pixels: IntArray, w: Int, h: Int, left: Int, top: Int, k: Float): IntArray {
        val sum = FloatArray(SIZE * SIZE * 3); val n = FloatArray(SIZE * SIZE)
        val step = SIZE / (side * k)
        for (y in 0 until h) {
            val v = ((y + top + 0.5f - y0 * k) * step).toInt()
            if (v !in 0 until SIZE) continue
            for (x in 0 until w) {
                val u = ((x + left + 0.5f - x0 * k) * step).toInt()
                if (u !in 0 until SIZE) continue
                val c = v * SIZE + u; val p = pixels[y * w + x]
                n[c]++
                for (ch in 0..2) sum[c * 3 + ch] += (p shr (16 - 8 * ch) and 0xFF).toFloat()
            }
        }
        val out = IntArray(SIZE * SIZE)
        for (c in out.indices) {
            if (n[c] > 0) { var p = 0xFF; for (ch in 0..2) p = p shl 8 or (sum[c * 3 + ch] / n[c] + 0.5f).toInt(); out[c] = p }
            else { // foto menor que a resposta: vale o ponto mais próximo
                val x = ((c % SIZE + 0.5f) / step + x0 * k - left).toInt().coerceIn(0, w - 1); val y = ((c / SIZE + 0.5f) / step + y0 * k - top).toInt().coerceIn(0, h - 1)
                out[c] = pixels[y * w + x]
            }
        }
        return out
    }

    companion object {
        const val SIZE = 512
        private const val GRID = 224

        /** Junta a resposta [fill] ao buraco [hole], os dois em [SIZE] x [SIZE]. [photo] é o que havia ali. */
        fun of(x0: Int, y0: Int, side: Int, photo: IntArray, fill: IntArray, hole: BooleanArray): Backing {
            val small = IntArray(GRID * GRID); val gap = BooleanArray(GRID * GRID)
            val rgb = FloatArray(3)
            for (c in small.indices) {
                val x = c % GRID; val y = c / GRID
                val left = x * SIZE / GRID; val right = min(SIZE, (x + 1) * SIZE / GRID + 1); val top = y * SIZE / GRID; val bottom = min(SIZE, (y + 1) * SIZE / GRID + 1)
                rgb.fill(0f)
                for (v in top until bottom) for (u in left until right) {
                    val i = v * SIZE + u
                    if (hole[i]) gap[c] = true
                    val p = if (hole[i]) fill[i] else photo[i]
                    for (ch in 0..2) rgb[ch] += (p shr (16 - 8 * ch) and 0xFF).toFloat()
                }
                val n = (right - left) * (bottom - top)
                var p = 0xFF
                for (ch in 0..2) p = p shl 8 or (rgb[ch] / n + 0.5f).toInt()
                small[c] = p
            }
            val (dx, dy) = Healer.PatchMatch(small, gap, GRID, GRID).alike() ?: (IntArray(GRID * GRID) to IntArray(GRID * GRID)).also { gap.fill(false) }
            return Backing(x0, y0, side, fill, GRID, gap, dx, dy)
        }

        /** Cor de [image] ([n] x [n]) em [u],[v] de 0 a 1, misturando os quatro pontos vizinhos. */
        private fun sample(image: IntArray, n: Int, u: Float, v: Float, out: FloatArray) {
            val x = (u * n - 0.5f).coerceIn(0f, n - 1f); val y = (v * n - 0.5f).coerceIn(0f, n - 1f)
            val ix = min(x.toInt(), max(0, n - 2)); val iy = min(y.toInt(), max(0, n - 2))
            val fx = x - ix; val fy = y - iy
            val a = image[iy * n + ix]; val b = image[iy * n + ix + 1]; val c = image[(iy + 1) * n + ix]; val d = image[(iy + 1) * n + ix + 1]
            for (ch in 0..2) {
                val s = 16 - 8 * ch
                val t = (a shr s and 0xFF) * (1 - fx) + (b shr s and 0xFF) * fx
                val l = (c shr s and 0xFF) * (1 - fx) + (d shr s and 0xFF) * fx
                out[ch] = t * (1 - fy) + l * fy
            }
        }
    }
}
