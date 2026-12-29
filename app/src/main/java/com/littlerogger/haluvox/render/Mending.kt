package com.littlerogger.haluvox.render

import com.littlerogger.haluvox.model.Silhouette
import java.util.stream.IntStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * O estrago de uma foto antiga, separado pelo tamanho. [thin] são riscos, pontos e vincos, que se fecham com o que está
 * em volta; [wide] são os buracos em que falta imagem, e esses o apagador reconstrói.
 */
class Mending(val w: Int, val h: Int, val thin: BooleanArray, val wide: List<Silhouette>) {
    val isEmpty get() = wide.isEmpty() && thin.none { it }

    companion object {
        private const val MOST = 8      // quantos buracos o apagador reconstrói numa foto; o resto se fecha como risco
        private const val REACH = 0.6f  // o apagador vê um quadrado do lado menor da foto: um buraco maior que isto não caberia com folga

        /** Um buraco comprido, como uma borda inteira roída, vai para o apagador em partes de até [reach] pontos. */
        internal fun portions(piece: IntArray, w: Int, reach: Float): List<IntArray> {
            val x0 = piece.minOf { it % w }; val y0 = piece.minOf { it / w }
            val across = piece.maxOf { it % w } - x0 + 1; val down = piece.maxOf { it / w } - y0 + 1
            val nx = ceil(across / reach).toInt(); val ny = ceil(down / reach).toInt()
            if (nx * ny <= 1) return listOf(piece)
            return piece.groupBy { (it / w - y0) * ny / down * nx + (it % w - x0) * nx / across }.toSortedMap().values.map { it.toIntArray() }
        }

        /** [map] diz, de 0 a 1, o quanto cada ponto parece estragado. */
        fun of(map: FloatArray, w: Int, h: Int, cut: Float = 0.5f): Mending {
            // Uma folga em volta, que pega a borda macia do risco; numa foto pequena ela comeria o que está ao lado.
            val all = grow(BooleanArray(w * h) { map[it] > cut }, w, h, if (max(w, h) < 900) 1 else 2)
            // Um risco mais largo que o dobro disto já é um buraco: refeito aos poucos, ele ficaria borrado.
            val half = max(6, max(w, h) / 200)
            val near = grow(shrink(all, w, h, half), w, h, half + 2)
            val holes = pieces(BooleanArray(w * h) { all[it] && near[it] }, w, h).flatMap { portions(it, w, min(w, h) * REACH) }.sortedByDescending { it.size }
            val thin = all.copyOf()
            val wide = holes.take(MOST).map { p ->
                val bits = BooleanArray(w * h)
                for (i in p) { bits[i] = true; thin[i] = false }
                Silhouette.of(bits, w, h)
            }
            return Mending(w, h, thin, wide)
        }

        private const val DOUBT = 0.01f // na beirada, basta a IA desconfiar

        /**
         * Completa em [map] as bordas roídas: parte do que [bold] tem certeza de estar estragado, encostado na beirada da foto, e
         * segue até onde ele só desconfia. No meio da foto isso apagaria objetos, então ali nada muda.
         */
        fun edges(map: FloatArray, bold: FloatArray, w: Int, h: Int, cut: Float) {
            for (p in pieces(BooleanArray(w * h) { bold[it] > DOUBT }, w, h)) {
                if (p.none { bold[it] > cut } || p.none { it % w <= 1 || it % w >= w - 2 || it / w <= 1 || it / w >= h - 2 }) continue
                for (i in p) map[i] = 1f
            }
        }

        internal fun grow(bits: BooleanArray, w: Int, h: Int, r: Int) = spread(bits, w, h, r, true)
        internal fun shrink(bits: BooleanArray, w: Int, h: Int, r: Int) = spread(bits, w, h, r, false)

        /** Engorda (ou emagrece) por um quadrado de raio [r], primeiro nas linhas e depois nas colunas. */
        private fun spread(bits: BooleanArray, w: Int, h: Int, r: Int, on: Boolean): BooleanArray {
            fun line(from: BooleanArray, to: BooleanArray, start: Int, step: Int, n: Int) {
                var last = -r - 1
                for (i in 0 until n) { if (from[start + i * step] == on) last = i; if (i - last <= r) to[start + i * step] = on }
                last = n + r
                for (i in n - 1 downTo 0) { if (from[start + i * step] == on) last = i; if (last - i <= r) to[start + i * step] = on }
            }
            val a = BooleanArray(w * h) { !on }; val b = BooleanArray(w * h) { !on }
            for (y in 0 until h) line(bits, a, y * w, 1, w)
            for (x in 0 until w) line(a, b, x, w, h)
            return b
        }

        /** Pedaços ligados entre si. */
        internal fun pieces(bits: BooleanArray, w: Int, h: Int): List<IntArray> {
            val seen = BooleanArray(bits.size)
            val stack = IntArray(bits.size)
            val out = ArrayList<IntArray>()
            for (s in bits.indices) {
                if (!bits[s] || seen[s]) continue
                var top = 0; var n = 0
                val found = ArrayList<Int>()
                stack[top++] = s; seen[s] = true
                while (top > 0) {
                    val i = stack[--top]
                    found += i; n++
                    val x = i % w; val y = i / w
                    for (dy in -1..1) for (dx in -1..1) {
                        val u = x + dx; val v = y + dy
                        if (u !in 0 until w || v !in 0 until h) continue
                        val j = v * w + u
                        if (bits[j] && !seen[j]) { seen[j] = true; stack[top++] = j }
                    }
                }
                out += found.toIntArray()
            }
            return out
        }

        /**
         * Fecha os pontos marcados em [hole] com a média do que está em volta, do perto para o longe, e devolve o grão:
         * a diferença que os vizinhos têm da própria média.
         */
        fun close(pixels: IntArray, w: Int, h: Int, hole: BooleanArray, seed: Int = 5) {
            // Pirâmide: em cada andar a foto tem metade do tamanho e os buracos somem aos poucos.
            class Floor(val w: Int, val h: Int, val rgb: FloatArray, val sure: FloatArray)
            var floor = Floor(w, h, FloatArray(w * h * 3), FloatArray(w * h))
            for (i in hole.indices) if (!hole[i]) { floor.sure[i] = 1f; for (c in 0..2) floor.rgb[i * 3 + c] = (pixels[i] shr (16 - 8 * c) and 0xFF).toFloat() }
            val floors = arrayListOf(floor)
            // Até um ponto só: num buraco muito largo, parar antes deixaria o meio dele preto.
            while (max(floor.w, floor.h) > 1 && floor.sure.any { it < 1f }) {
                val nw = (floor.w + 1) / 2; val nh = (floor.h + 1) / 2
                val next = Floor(nw, nh, FloatArray(nw * nh * 3), FloatArray(nw * nh))
                for (y in 0 until nh) for (x in 0 until nw) {
                    var sum = 0f; val o = y * nw + x
                    for (k in 0..3) {
                        val i = min(2 * y + (k shr 1), floor.h - 1) * floor.w + min(2 * x + (k and 1), floor.w - 1)
                        val s = floor.sure[i]; sum += s
                        for (c in 0..2) next.rgb[o * 3 + c] += floor.rgb[i * 3 + c] * s
                    }
                    if (sum > 0) for (c in 0..2) next.rgb[o * 3 + c] /= sum
                    next.sure[o] = min(1f, sum)
                }
                floors += next; floor = next
            }
            if (floor.sure.all { it == 0f }) return // não há nada em volta de onde tirar
            for (n in floors.size - 2 downTo 0) {
                val f = floors[n]; val up = floors[n + 1]
                for (y in 0 until f.h) for (x in 0 until f.w) {
                    val i = y * f.w + x
                    val s = f.sure[i]
                    if (s >= 1f) continue
                    val u = ((x + 0.5f) / 2 - 0.5f).coerceIn(0f, up.w - 1f); val v = ((y + 0.5f) / 2 - 0.5f).coerceIn(0f, up.h - 1f)
                    val ix = min(u.toInt(), max(0, up.w - 2)); val iy = min(v.toInt(), max(0, up.h - 2))
                    val fx = u - ix; val fy = v - iy
                    val a = iy * up.w + ix; val b = min(ix + 1, up.w - 1) + iy * up.w; val d = ix + min(iy + 1, up.h - 1) * up.w; val e = min(ix + 1, up.w - 1) + min(iy + 1, up.h - 1) * up.w
                    for (c in 0..2) {
                        val far = (up.rgb[a * 3 + c] * (1 - fx) + up.rgb[b * 3 + c] * fx) * (1 - fy) + (up.rgb[d * 3 + c] * (1 - fx) + up.rgb[e * 3 + c] * fx) * fy
                        f.rgb[i * 3 + c] = f.rgb[i * 3 + c] * s + far * (1 - s)
                    }
                }
            }
            val random = java.util.Random(seed.toLong())
            for (i in hole.indices) {
                if (!hole[i]) continue
                val x = i % w; val y = i / w
                // Um vizinho são ao acaso, e o quanto ele foge da média dos que estão em volta dele.
                var grain = 0f
                for (t in 0 until 6) {
                    val u = x + random.nextInt(25) - 12; val v = y + random.nextInt(25) - 12
                    if (u !in 1 until w - 1 || v !in 1 until h - 1) continue
                    val j = v * w + u
                    if (hole[j] || hole[j - 1] || hole[j + 1] || hole[j - w] || hole[j + w]) continue
                    fun g(p: Int) = (pixels[p] shr 8 and 0xFF)
                    grain = (g(j) - (g(j - 1) + g(j + 1) + g(j - w) + g(j + w)) / 4f) * 0.9f
                    break
                }
                var p = 0xFF
                for (c in 0..2) p = p shl 8 or (floors[0].rgb[i * 3 + c] + grain + 0.5f).toInt().coerceIn(0, 255)
                pixels[i] = p
            }
        }
    }
}

/**
 * A cor que o tempo levou, como a IA a devolve: para cada lugar da foto ([CELLS] x [CELLS]) e cada claridade ([SLICES]), a
 * conta que leva a cor de hoje à de antes. É suave, então não cria nem apaga detalhe.
 */
class Recolor(private val grid: FloatArray) {
    init { require(grid.size == SIZE) { "${grid.size}" } }

    /** Aplica em [pixels], uma faixa que começa na linha [top] de uma foto [w] x [h]. [amount] vai de 0 a 1. */
    fun apply(pixels: IntArray, w: Int, h: Int, top: Int, amount: Float) {
        IntStream.range(0, pixels.size / w).parallel().forEach { row ->
            val k = FloatArray(12)
            val v = (row + top) / max(1f, h - 1f) * (CELLS - 1)
            val iy = min(v.toInt(), CELLS - 2); val fy = v - iy
            for (x in 0 until w) {
                val i = row * w + x
                val p = pixels[i]
                val r = (p shr 16 and 0xFF) / 255f; val g = (p shr 8 and 0xFF) / 255f; val b = (p and 0xFF) / 255f
                val u = x / max(1f, w - 1f) * (CELLS - 1)
                val ix = min(u.toInt(), CELLS - 2); val fx = u - ix
                val z = (r * 0.299f + g * 0.587f + b * 0.114f) * (SLICES - 1)
                val iz = min(z.toInt(), SLICES - 2); val fz = z - iz
                k.fill(0f)
                for (c in 0..7) {
                    val dx = c and 1; val dy = c shr 1 and 1; val dz = c shr 2
                    val weight = (if (dx == 0) 1 - fx else fx) * (if (dy == 0) 1 - fy else fy) * (if (dz == 0) 1 - fz else fz)
                    if (weight == 0f) continue
                    val at = ((iz + dz) * CELLS + iy + dy) * CELLS + ix + dx
                    for (n in 0..11) k[n] += weight * grid[n * SLICES * CELLS * CELLS + at]
                }
                var out = 0xFF
                for (ch in 0..2) {
                    val now = if (ch == 0) r else if (ch == 1) g else b
                    val add = k[4 * ch] * r + k[4 * ch + 1] * g + k[4 * ch + 2] * b + k[4 * ch + 3]
                    out = out shl 8 or ((now + add * amount) * 255f + 0.5f).toInt().coerceIn(0, 255)
                }
                pixels[i] = out
            }
        }
    }

    companion object {
        const val CELLS = 16
        const val SLICES = 8
        const val SIZE = 12 * SLICES * CELLS * CELLS
    }
}
