package com.littlerogger.lensphoto.lut

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Copia a paleta de uma foto de referência. Trabalha em OKLab: a luminosidade segue o histograma da referência
 * e as cores de sombras, meios-tons e realces são aproximadas separadamente. O resultado vira um LUT comum.
 */
object StyleTransfer {
    private const val BINS = 64
    private const val ZONES = 3

    fun build(photo: IntArray, reference: IntArray): Lut {
        val a = Stats(photo)
        val b = Stats(reference)
        val curve = matchCurve(a.histogram, b.histogram)
        return Lut.build { r, g, bl, out ->
            val lab = toLab(r, g, bl)
            val l = lab[0].coerceIn(0f, 1f)
            // 70% do casamento de histograma: aproxima o clima sem destruir o contraste da foto.
            val x = l * (BINS - 1)
            val i = x.toInt().coerceAtMost(BINS - 2)
            val matched = curve[i] + (curve[i + 1] - curve[i]) * (x - i)
            val newL = l + (matched - l) * 0.7f
            val c = FloatArray(2)
            var total = 0f
            for (z in 0 until ZONES) {
                val w = zoneWeight(l, z)
                total += w
                for (k in 0..1) {
                    val gain = (b.deviation[k] / a.deviation[k]).coerceIn(0.4f, 1.8f)
                    val shift = (b.mean[z][k] - a.mean[z][k] * gain).coerceIn(-0.10f, 0.10f)
                    c[k] += w * (lab[k + 1] * gain + shift * 0.85f)
                }
            }
            fromLab(newL, c[0] / total, c[1] / total, out)
        }
    }

    private fun zoneWeight(l: Float, zone: Int): Float {
        val d = (l - (0.25f + 0.27f * zone)) / 0.18f
        return kotlin.math.exp(-0.5f * d * d) + 1e-4f
    }

    private class Stats(pixels: IntArray) {
        val histogram = FloatArray(BINS)
        val mean = Array(ZONES) { FloatArray(2) }
        val deviation = FloatArray(2)

        init {
            val weights = FloatArray(ZONES)
            val global = FloatArray(2)
            val labs = pixels.map { p ->
                toLab(((p shr 16) and 0xFF) / 255f, ((p shr 8) and 0xFF) / 255f, (p and 0xFF) / 255f)
            }
            for (lab in labs) {
                histogram[(lab[0].coerceIn(0f, 1f) * (BINS - 1) + 0.5f).toInt()] += 1f / labs.size
                for (k in 0..1) global[k] += lab[k + 1] / labs.size
            }
            for (lab in labs) {
                for (k in 0..1) deviation[k] += (lab[k + 1] - global[k]).pow(2) / labs.size
                for (z in 0 until ZONES) {
                    val w = zoneWeight(lab[0], z)
                    weights[z] += w
                    for (k in 0..1) mean[z][k] += w * lab[k + 1]
                }
            }
            for (k in 0..1) deviation[k] = sqrt(deviation[k]) + 0.008f
            for (z in 0 until ZONES) for (k in 0..1) mean[z][k] = mean[z][k] / weights[z]
        }
    }

    private fun matchCurve(from: FloatArray, to: FloatArray): FloatArray {
        val curve = FloatArray(BINS)
        var cdfFrom = 0f
        var j = 0
        var cdfTo = to[0]
        for (i in 0 until BINS) {
            val target = cdfFrom + from[i] / 2
            cdfFrom += from[i]
            while (j < BINS - 1 && cdfTo < target) cdfTo += to[++j]
            curve[i] = j / (BINS - 1f)
        }
        // Suaviza e limita a inclinação para não criar degraus nem posterização.
        repeat(6) {
            val copy = curve.copyOf()
            for (i in 0 until BINS) {
                curve[i] = (copy[maxOf(0, i - 1)] + 2 * copy[i] + copy[minOf(BINS - 1, i + 1)]) / 4
            }
        }
        for (i in 1 until BINS) {
            val step = 1f / (BINS - 1)
            curve[i] = curve[i].coerceIn(curve[i - 1] + 0.25f * step, curve[i - 1] + 2.5f * step)
        }
        return curve
    }

    private fun linear(v: Float) = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    private fun gamma(v: Float) = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f

    internal fun toLab(sr: Float, sg: Float, sb: Float): FloatArray {
        val r = linear(sr); val g = linear(sg); val b = linear(sb)
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        return floatArrayOf(
            0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
        )
    }

    internal fun fromLab(lightness: Float, a: Float, b: Float, out: FloatArray) {
        val l = (lightness + 0.3963377774f * a + 0.2158037573f * b).pow3()
        val m = (lightness - 0.1055613458f * a - 0.0638541728f * b).pow3()
        val s = (lightness - 0.0894841775f * a - 1.2914855480f * b).pow3()
        out[0] = gamma((4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s).coerceIn(0f, 1f))
        out[1] = gamma((-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s).coerceIn(0f, 1f))
        out[2] = gamma((-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s).coerceIn(0f, 1f))
    }

    private fun Float.pow3() = this * this * this
}
