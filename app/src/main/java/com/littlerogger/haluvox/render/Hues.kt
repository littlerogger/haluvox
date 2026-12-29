package com.littlerogger.haluvox.render

import java.util.stream.IntStream
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * As cores que a IA imaginou para uma foto em preto e branco: os canais a e b do Lab, em [SIDE] x [SIDE] pontos. A claridade
 * continua sendo a da foto, então nenhum detalhe muda.
 */
class Hues(private val a: ByteArray, private val b: ByteArray) {
    init { require(a.size == SIDE * SIDE && b.size == a.size) }

    /** Os dois canais em sequência, para guardar. */
    val bytes get() = a + b

    /** Pinta [pixels], uma faixa que começa na linha [top] de uma foto [w] x [h]. [amount] vai da cor que havia (0) à imaginada (1). */
    fun apply(pixels: IntArray, w: Int, h: Int, top: Int, amount: Float) {
        IntStream.range(0, pixels.size / w).parallel().forEach { row ->
            val v = ((row + top + 0.5f) * SIDE / h - 0.5f).coerceIn(0f, SIDE - 1f)
            val iy = min(v.toInt(), SIDE - 2); val fy = v - iy
            for (x in 0 until w) {
                val i = row * w + x
                val p = pixels[i]
                val r = LINEAR[p shr 16 and 0xFF]; val g = LINEAR[p shr 8 and 0xFF]; val bl = LINEAR[p and 0xFF]
                val fX = f((0.412453f * r + 0.357580f * g + 0.180423f * bl) / WX); val fY = f(0.212671f * r + 0.715160f * g + 0.072169f * bl); val fZ = f((0.019334f * r + 0.119193f * g + 0.950227f * bl) / WZ)
                val u = ((x + 0.5f) * SIDE / w - 0.5f).coerceIn(0f, SIDE - 1f)
                val ix = min(u.toInt(), SIDE - 2); val fx = u - ix
                val na = at(a, ix, iy, fx, fy); val nb = at(b, ix, iy, fx, fy)
                val oa = 500 * (fX - fY); val ob = 200 * (fY - fZ)
                val ca = oa + (na - oa) * amount; val cb = ob + (nb - ob) * amount
                val y = back(fY); val xx = back(fY + ca / 500) * WX; val z = back(fY - cb / 200) * WZ
                pixels[i] = (0xFF shl 24) or
                    (shown(3.240479f * xx - 1.537150f * y - 0.498535f * z) shl 16) or
                    (shown(-0.969256f * xx + 1.875991f * y + 0.041556f * z) shl 8) or
                    shown(0.055648f * xx - 0.204043f * y + 1.057311f * z)
            }
        }
    }

    private fun at(m: ByteArray, ix: Int, iy: Int, fx: Float, fy: Float): Float {
        val i = iy * SIDE + ix
        return (m[i] * (1 - fx) + m[i + 1] * fx) * (1 - fy) + (m[i + SIDE] * (1 - fx) + m[i + SIDE + 1] * fx) * fy
    }

    companion object {
        const val SIDE = 320
        private const val CALM = 95f // acima disto a cor é tinta, não luz: a IA às vezes exagera num fundo liso
        private const val WX = 0.950456f
        private const val WZ = 1.088754f
        private val LINEAR = FloatArray(256) { light(it / 255f) }
        private val SHOWN = IntArray(4097) { val c = it / 4096f; ((if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f) * 255f + 0.5f).toInt().coerceIn(0, 255) }

        /** Da foto colorida que a IA devolve (três canais, de 0 a 1) fica só a cor, com os exageros amansados. */
        fun of(answer: FloatArray): Hues {
            val n = SIDE * SIDE
            val a = ByteArray(n); val b = ByteArray(n)
            for (i in 0 until n) {
                val r = light(answer[i]); val g = light(answer[n + i]); val bl = light(answer[2 * n + i])
                val fY = f(0.212671f * r + 0.715160f * g + 0.072169f * bl)
                val x = 500 * (f((0.412453f * r + 0.357580f * g + 0.180423f * bl) / WX) - fY); val y = 200 * (fY - f((0.019334f * r + 0.119193f * g + 0.950227f * bl) / WZ))
                val k = 1 / sqrt(1 + (x * x + y * y) / (CALM * CALM))
                a[i] = Math.round(x * k).toByte(); b[i] = Math.round(y * k).toByte()
            }
            return Hues(a, b)
        }

        fun of(bytes: ByteArray) = Hues(bytes.copyOfRange(0, SIDE * SIDE), bytes.copyOfRange(SIDE * SIDE, 2 * SIDE * SIDE))

        /** A foto como a IA quer ver: só a claridade, em cinza, nos três canais. */
        fun grey(pixels: IntArray): FloatArray {
            val n = pixels.size
            val one = FloatArray(n) { i -> val p = pixels[i]; val y = 0.212671f * LINEAR[p shr 16 and 0xFF] + 0.715160f * LINEAR[p shr 8 and 0xFF] + 0.072169f * LINEAR[p and 0xFF]; if (y <= 0.0031308f) y * 12.92f else 1.055f * y.pow(1 / 2.4f) - 0.055f }
            return FloatArray(n * 3) { one[it % n] }
        }

        /** Do número que vai na tela para luz. */
        private fun light(c: Float) = if (c <= 0.04045f) max(0f, c) / 12.92f else ((min(1f, c) + 0.055f) / 1.055f).pow(2.4f)

        private fun f(t: Float) = if (t > 0.008856f) cbrt(t) else 7.787f * t + 16f / 116f
        private fun back(t: Float) = if (t > 0.206893f) t * t * t else (t - 16f / 116f) / 7.787f

        /** De luz para o número que vai na tela; nas sombras a tabela seria grossa demais. */
        private fun shown(c: Float): Int {
            if (c <= 0f) return 0
            if (c < 0.02f) return ((if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f) * 255f + 0.5f).toInt()
            return SHOWN[(max(0f, min(1f, c)) * 4096f + 0.5f).toInt()]
        }
    }
}
