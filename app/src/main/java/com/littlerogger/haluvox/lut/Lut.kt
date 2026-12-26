package com.littlerogger.haluvox.lut

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import java.nio.ByteBuffer

/** Cubo de cor 33x33x33 em RGB de 8 bits, com vermelho variando mais rápido, depois verde, depois azul. */
class Lut(val data: ByteArray, val mono: Boolean = false) {
    init { require(data.size == BYTES) { "LUT com ${data.size} bytes" } }

    fun buffer(): ByteBuffer = ByteBuffer.allocateDirect(BYTES).put(data).apply { position(0) }

    /** Cor em qualquer ponto do cubo, por interpolação; entrada e saída em 0..1. */
    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val top = SIZE - 1
        val x = r.coerceIn(0f, 1f) * top; val y = g.coerceIn(0f, 1f) * top; val z = b.coerceIn(0f, 1f) * top
        val x0 = x.toInt().coerceAtMost(top - 1); val y0 = y.toInt().coerceAtMost(top - 1); val z0 = z.toInt().coerceAtMost(top - 1)
        val fx = x - x0; val fy = y - y0; val fz = z - z0
        out[0] = 0f; out[1] = 0f; out[2] = 0f
        for (k in 0..7) {
            val dx = k and 1; val dy = (k shr 1) and 1; val dz = k shr 2
            val w = (if (dx == 1) fx else 1 - fx) * (if (dy == 1) fy else 1 - fy) * (if (dz == 1) fz else 1 - fz)
            if (w == 0f) continue
            val i = (((z0 + dz) * SIZE + y0 + dy) * SIZE + x0 + dx) * 3
            for (c in 0..2) out[c] += w * (data[i + c].toInt() and 0xFF) / 255f
        }
    }

    /**
     * Formato de arquivo: imagem 1089x33 com as 33 fatias de azul lado a lado.
     * [argb] e o retorno são pixels linha a linha.
     */
    fun toStrip(): IntArray {
        val out = IntArray(SIZE * SIZE * SIZE)
        forEachCell { r, g, b, i ->
            out[g * SIZE * SIZE + b * SIZE + r] = (0xFF shl 24) or
                ((data[i].toInt() and 0xFF) shl 16) or ((data[i + 1].toInt() and 0xFF) shl 8) or (data[i + 2].toInt() and 0xFF)
        }
        return out
    }

    companion object {
        const val SIZE = 33
        const val BYTES = SIZE * SIZE * SIZE * 3

        private inline fun forEachCell(block: (r: Int, g: Int, b: Int, index: Int) -> Unit) {
            var i = 0
            for (b in 0 until SIZE) for (g in 0 until SIZE) for (r in 0 until SIZE) { block(r, g, b, i); i += 3 }
        }

        /** Monta um LUT avaliando [f] em cada ponto da grade; entrada e saída em 0..1. */
        fun build(mono: Boolean = false, f: (r: Float, g: Float, b: Float, out: FloatArray) -> Unit): Lut {
            val data = ByteArray(BYTES)
            val out = FloatArray(3)
            val top = (SIZE - 1).toFloat()
            forEachCell { r, g, b, i ->
                f(r / top, g / top, b / top, out)
                for (c in 0..2) data[i + c] = (out[c].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
            }
            return Lut(data, mono)
        }

        val IDENTITY: Lut by lazy { build { r, g, b, out -> out[0] = r; out[1] = g; out[2] = b } }

        fun fromStrip(argb: IntArray, mono: Boolean): Lut {
            require(argb.size == SIZE * SIZE * SIZE)
            val data = ByteArray(BYTES)
            forEachCell { r, g, b, i ->
                val p = argb[g * SIZE * SIZE + b * SIZE + r]
                data[i] = (p shr 16).toByte(); data[i + 1] = (p shr 8).toByte(); data[i + 2] = p.toByte()
            }
            return Lut(data, mono)
        }
    }
}

/** Cubo de tamanho qualquer em ponto flutuante, usado ao importar arquivos de terceiros. */
class FloatCube(private val size: Int, private val rgb: FloatArray) {
    init { require(size >= 2 && rgb.size == size * size * size * 3) { "tamanho de cubo inválido" } }

    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val top = size - 1
        val x = r.coerceIn(0f, 1f) * top; val y = g.coerceIn(0f, 1f) * top; val z = b.coerceIn(0f, 1f) * top
        val x0 = x.toInt().coerceAtMost(top - 1); val y0 = y.toInt().coerceAtMost(top - 1); val z0 = z.toInt().coerceAtMost(top - 1)
        val fx = x - x0; val fy = y - y0; val fz = z - z0
        out.fill(0f)
        for (k in 0..7) {
            val dx = k and 1; val dy = (k shr 1) and 1; val dz = k shr 2
            val w = (if (dx == 1) fx else 1 - fx) * (if (dy == 1) fy else 1 - fy) * (if (dz == 1) fz else 1 - fz)
            val i = (((z0 + dz) * size + y0 + dy) * size + x0 + dx) * 3
            for (c in 0..2) out[c] += w * rgb[i + c]
        }
    }

    fun toLut(): Lut {
        var spread = 0f
        val lut = Lut.build { r, g, b, out ->
            sample(r, g, b, out)
            spread = maxOf(spread, maxOf(out[0], out[1], out[2]) - minOf(out[0], out[1], out[2]))
        }
        return if (spread < 0.03f) Lut(lut.data, mono = true) else lut
    }

    companion object {
        private const val MAX_SIZE = 144

        /** Lê o formato Adobe/IRIDAS .cube (3D ou 1D). Lança [IllegalArgumentException] se o arquivo não servir. */
        fun parseCube(lines: Sequence<String>): FloatCube {
            var size = 0
            var oneD = false
            val lo = floatArrayOf(0f, 0f, 0f)
            val hi = floatArrayOf(1f, 1f, 1f)
            var values = FloatArray(0)
            var count = 0
            for (raw in lines) {
                val line = raw.substringBefore('#').trim().removePrefix("\uFEFF")
                if (line.isEmpty()) continue
                val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
                when (parts[0].uppercase()) {
                    "TITLE" -> Unit
                    "LUT_3D_SIZE", "LUT_1D_SIZE" -> {
                        oneD = parts[0].uppercase() == "LUT_1D_SIZE"
                        size = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        require(size in 2..(if (oneD) 65536 else MAX_SIZE)) { tr(R.string.cube_size) }
                        values = FloatArray((if (oneD) size else size * size * size) * 3)
                    }
                    "DOMAIN_MIN" -> for (c in 0..2) lo[c] = number(parts, c + 1)
                    "DOMAIN_MAX" -> for (c in 0..2) hi[c] = number(parts, c + 1)
                    "LUT_3D_INPUT_RANGE", "LUT_1D_INPUT_RANGE" -> { lo.fill(number(parts, 1)); hi.fill(number(parts, 2)) }
                    else -> {
                        if (parts[0].toFloatOrNull() == null) continue // palavra-chave desconhecida
                        require(parts.size >= 3 && count + 3 <= values.size) { tr(R.string.cube_unexpected) }
                        for (c in 0..2) values[count++] = number(parts, c)
                    }
                }
            }
            require(size > 0 && count == values.size) { tr(R.string.cube_incomplete) }
            for (c in 0..2) require(hi[c] > lo[c]) { tr(R.string.cube_domain) }
            val source = if (oneD) expand(size, values) else FloatCube(size, values)
            if (lo.all { it == 0f } && hi.all { it == 1f }) return source
            // Domínio fora de 0..1: reamostra para a faixa que o app usa.
            val n = Lut.SIZE
            val out = FloatArray(n * n * n * 3)
            val px = FloatArray(3)
            for (i in 0 until n * n * n) {
                val r = (i % n) / (n - 1f); val g = (i / n % n) / (n - 1f); val b = (i / (n * n)) / (n - 1f)
                source.sample((r - lo[0]) / (hi[0] - lo[0]), (g - lo[1]) / (hi[1] - lo[1]), (b - lo[2]) / (hi[2] - lo[2]), px)
                px.copyInto(out, i * 3)
            }
            return FloatCube(n, out)
        }

        private fun number(parts: List<String>, i: Int): Float {
            val v = parts.getOrNull(i)?.toFloatOrNull()
            require(v != null && v.isFinite()) { tr(R.string.cube_number) }
            return v
        }

        private fun expand(size: Int, curve: FloatArray): FloatCube {
            val n = Lut.SIZE
            fun at(v: Float, c: Int): Float {
                val x = v * (size - 1); val i = x.toInt().coerceAtMost(size - 2)
                return curve[i * 3 + c] + (curve[(i + 1) * 3 + c] - curve[i * 3 + c]) * (x - i)
            }
            val out = FloatArray(n * n * n * 3)
            for (i in 0 until n * n * n) {
                out[i * 3] = at((i % n) / (n - 1f), 0)
                out[i * 3 + 1] = at((i / n % n) / (n - 1f), 1)
                out[i * 3 + 2] = at((i / (n * n)) / (n - 1f), 2)
            }
            return FloatCube(n, out)
        }

        /** HaldCLUT: imagem quadrada cujo número de pixels é um cubo perfeito. Devolve null se não for um. */
        fun haldSize(width: Int, height: Int): Int? {
            if (width != height) return null
            return (2..MAX_SIZE).firstOrNull { it.toLong() * it * it == width.toLong() * height }
        }

        fun fromHald(argb: IntArray, size: Int): FloatCube {
            val out = FloatArray(size * size * size * 3)
            for (i in 0 until size * size * size) {
                out[i * 3] = ((argb[i] shr 16) and 0xFF) / 255f
                out[i * 3 + 1] = ((argb[i] shr 8) and 0xFF) / 255f
                out[i * 3 + 2] = (argb[i] and 0xFF) / 255f
            }
            return FloatCube(size, out)
        }
    }
}
