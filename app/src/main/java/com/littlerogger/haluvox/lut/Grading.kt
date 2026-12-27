package com.littlerogger.haluvox.lut

import com.littlerogger.haluvox.model.Channel
import com.littlerogger.haluvox.model.Grade
import com.littlerogger.haluvox.model.Hue
import kotlin.math.abs
import kotlin.math.pow

/** Filme pronto para o shader. [back] é o filme do fundo, quando ele é diferente do da pessoa, e [skin] é ele na pele protegida. */
class Stock(val lut: Lut?, val strength: Float, val mono: Float, val back: Lut? = null, val skin: Lut? = null) {
    companion object {
        val NONE = Stock(null, 0f, 0f)

        /** Um filme só, sem curva nem mistura: usa o cubo original, sem recalcular nada. */
        fun plain(lut: Lut?, strength: Float, skin: Lut? = null) = if (lut == null) NONE else Stock(lut, strength, if (lut.mono) strength else 0f, skin = skin)
    }
}

/** Curvas, cores separadas e mistura de filmes viram um cubo só: não custam nada a mais por foto ou por quadro. */
object Grading {
    fun bake(grade: Grade, a: Lut?, b: Lut?, mix: Float, strength: Float): Lut {
        val curves = if (grade.curves.isEmpty()) null else Channel.entries.map { c -> grade.curves[c]?.let { curve -> FloatArray(256) { curve.at(it / 255f) } } }
        val bands = if (grade.bands.isEmpty()) null else Hue.entries.map { grade[it] }
        val weights = FloatArray(Hue.entries.size)
        val first = FloatArray(3)
        val second = FloatArray(3)
        return Lut.build { r, g, bl, out ->
            out[0] = r; out[1] = g; out[2] = bl
            if (bands != null) {
                val hsl = toHsl(out)
                Hue.weights(hsl[0], weights)
                var hue = 0f; var sat = 0f; var light = 0f
                for (i in weights.indices) if (weights[i] > 0f) {
                    hue += weights[i] * bands[i].hue; sat += weights[i] * bands[i].saturation; light += weights[i] * bands[i].light
                }
                val chroma = maxOf(r, g, bl) - minOf(r, g, bl)
                val colored = smooth(0.02f, 0.18f, chroma) // cinzas ficam como estão
                hsl[0] = (hsl[0] + hue * 35f * colored + 360f) % 360f
                hsl[1] = (hsl[1] * (1f + sat * colored * if (sat > 0) 0.9f else 1f)).coerceIn(0f, 1f)
                hsl[2] = hsl[2].pow(2f.pow(-light * 0.9f * colored))
                fromHsl(hsl, out)
            }
            if (curves != null) {
                curves[0]?.let { all -> for (k in 0..2) out[k] = look(all, out[k]) }
                for (k in 0..2) curves[k + 1]?.let { out[k] = look(it, out[k]) }
            }
            if (a != null || b != null) {
                val (x, y, z) = out
                a?.sample(x, y, z, first) ?: out.copyInto(first)
                if (b != null) {
                    b.sample(x, y, z, second)
                    for (k in 0..2) first[k] += (second[k] - first[k]) * mix
                }
                for (k in 0..2) out[k] += (first[k] - out[k]) * strength
            }
        }
    }

    private fun look(table: FloatArray, v: Float): Float {
        val t = v.coerceIn(0f, 1f) * 255f
        val i = t.toInt().coerceAtMost(254)
        return table[i] + (table[i + 1] - table[i]) * (t - i)
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun toHsl(c: FloatArray): FloatArray {
        val hi = maxOf(c[0], c[1], c[2])
        val lo = minOf(c[0], c[1], c[2])
        val d = hi - lo
        val l = (hi + lo) / 2
        if (d < 1e-5f) return floatArrayOf(0f, 0f, l)
        val h = when (hi) {
            c[0] -> ((c[1] - c[2]) / d + 6) % 6
            c[1] -> (c[2] - c[0]) / d + 2
            else -> (c[0] - c[1]) / d + 4
        } * 60f
        return floatArrayOf(h, (d / (1f - abs(2 * l - 1))).coerceIn(0f, 1f), l)
    }

    private fun fromHsl(hsl: FloatArray, out: FloatArray) {
        val (h, s, l) = hsl
        val c = (1f - abs(2 * l - 1)) * s
        val x = c * (1f - abs((h / 60f) % 2 - 1))
        val m = l - c / 2
        when ((h / 60f).toInt()) {
            0 -> { out[0] = c; out[1] = x; out[2] = 0f }
            1 -> { out[0] = x; out[1] = c; out[2] = 0f }
            2 -> { out[0] = 0f; out[1] = c; out[2] = x }
            3 -> { out[0] = 0f; out[1] = x; out[2] = c }
            4 -> { out[0] = x; out[1] = 0f; out[2] = c }
            else -> { out[0] = c; out[1] = 0f; out[2] = x }
        }
        for (k in 0..2) out[k] += m
    }
}
