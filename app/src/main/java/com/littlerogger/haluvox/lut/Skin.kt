package com.littlerogger.haluvox.lut

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pele protegida. O filme continua mandando na luz, no contraste e no tom geral da foto; na pele, só a cor que se afasta
 * demais da original é trazida de volta. O matiz da pele é quase o mesmo em todo mundo: o que muda de uma pessoa para outra
 * é a luz, e nela ninguém mexe. As contas são feitas em Oklab, onde a mesma distância parece igual aos olhos em qualquer cor.
 */
object Skin {
    /** Quanto da cor da cena o filme mantém ([color], 1 = tudo) e o tom que ele dá aos cinzas. */
    class Character(val color: Float, val tintA: Float, val tintB: Float) {
        /** Filme que quase não tem cor, ou que pinta a foto inteira de uma só: uma pele natural ficaria deslocada. */
        val reach get() = smooth(0.3f, 0.6f, color) * (1 - smooth(0.07f, 0.13f, hypot(tintA, tintB)))
    }

    /** Cores do cubo que podem ser pele: posição, quanto parecem pele e a cor em Oklab. */
    private class Cells(val at: IntArray, val lab: FloatArray, val weight: FloatArray)

    /** O desvio de cor que ainda parece do filme, e não um defeito. */
    private const val ROOM = 0.018f
    /** Parte do tom geral do filme que a pele acompanha: ela está na mesma luz que o resto. */
    private const val SHARE = 0.6f

    private val linear = FloatArray(256) { i -> (i / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) } }
    private val plain by lazy { cells(Lut.IDENTITY) }

    /** Cores de matiz e luz variados, para medir o filme. */
    private val wheel: List<FloatArray> by lazy {
        listOf(0.4f, 0.6f, 0.8f).flatMap { l -> List(8) { h -> FloatArray(3).also { val a = h * Math.PI.toFloat() / 4; toRgb(l, CHROMA * cos(a), CHROMA * sin(a), it) } } }
    }
    private const val CHROMA = 0.07f

    fun character(film: Lut): Character {
        val out = FloatArray(3)
        val lab = FloatArray(3)
        var color = 0f
        for (ring in wheel.chunked(8)) {
            val seen = ring.map { c -> film.sample(c[0], c[1], c[2], out); toLab(out[0], out[1], out[2], lab); lab[1] to lab[2] }
            val a = seen.map { it.first }.average().toFloat(); val b = seen.map { it.second }.average().toFloat()
            color += seen.map { hypot(it.first - a, it.second - b) }.average().toFloat() / CHROMA / 3
        }
        var a = 0f; var b = 0f
        for (v in GRAYS) { film.sample(v, v, v, out); toLab(out[0], out[1], out[2], lab); a += lab[1] / GRAYS.size; b += lab[2] / GRAYS.size }
        return Character(color, a, b)
    }

    /**
     * O filme [film] como ele fica na pele, ou null se não há o que proteger (preto e branco, sépia). [before] é a cor antes do
     * filme, quando a pessoa mexeu em curvas ou cores: o que ela escolheu não é desvio.
     */
    fun guard(film: Lut, before: Lut? = null): Lut? {
        if (film.mono) return null
        val character = character(film)
        val reach = character.reach
        if (reach <= 0f) return null
        val cells = if (before == null) plain else cells(before)
        val data = film.data.copyOf()
        val lab = FloatArray(3)
        val rgb = FloatArray(3)
        val keep = character.color.coerceIn(0.6f, 1f)
        val tint = character.tintA * character.tintA + character.tintB * character.tintB
        for (k in cells.at.indices) {
            val i = cells.at[k]
            toLab(data[i], data[i + 1], data[i + 2], lab)
            // A mesma pele com mais ou menos luz: a cor cresce e diminui junto com a claridade.
            val scale = lab[0] / max(cells.lab[k * 3], 0.05f)
            val ownA = cells.lab[k * 3 + 1] * scale; val ownB = cells.lab[k * 3 + 2] * scale
            // O filme desbota e tinge a foto toda, mas às vezes poupa a pele: ela só acompanha até onde ele de fato a levou.
            val color = ((lab[1] * ownA + lab[2] * ownB) / max(ownA * ownA + ownB * ownB, 1e-6f)).coerceIn(keep, 1f)
            val share = (((lab[1] - ownA * color) * character.tintA + (lab[2] - ownB * color) * character.tintB) / max(tint, 1e-6f)).coerceIn(0f, SHARE)
            val a = ownA * color + character.tintA * share
            val b = ownB * color + character.tintB * share
            val da = lab[1] - a; val db = lab[2] - b
            val held = 1 / (1 + hypot(da, db) / ROOM)
            val w = cells.weight[k] * reach
            toRgb(lab[0], lab[1] + (a + da * held - lab[1]) * w, lab[2] + (b + db * held - lab[2]) * w, rgb)
            for (c in 0..2) data[i + c] = (rgb[c] * 255f + 0.5f).toInt().toByte()
        }
        return Lut(data)
    }

    private fun cells(colors: Lut): Cells {
        val n = colors.data.size / 3
        val at = IntArray(n); val lab = FloatArray(n * 3); val weight = FloatArray(n)
        val c = FloatArray(3)
        var count = 0
        for (i in 0 until n) {
            toLab(colors.data[i * 3], colors.data[i * 3 + 1], colors.data[i * 3 + 2], c)
            val w = likeness(c[0], c[1], c[2])
            if (w < 0.004f) continue
            at[count] = i * 3; weight[count] = w
            c.copyInto(lab, count * 3)
            count++
        }
        return Cells(at.copyOf(count), lab.copyOf(count * 3), weight.copyOf(count))
    }

    /** O quanto uma cor pode ser pele, da mais clara à mais escura. O preto fica de fora: ali o matiz é puro acaso. */
    internal fun likeness(l: Float, a: Float, b: Float): Float {
        val hue = Math.toDegrees(atan2(b, a).toDouble()).toFloat()
        val rich = hypot(a, b) / max(l, 0.05f)
        return smooth(0f, 25f, hue) * (1 - smooth(85f, 110f, hue)) * smooth(0.008f, 0.028f, rich) * (1 - smooth(0.26f, 0.36f, rich)) * smooth(0.16f, 0.28f, l)
    }

    private val GRAYS = floatArrayOf(0.45f, 0.65f, 0.85f)

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    private fun toLab(r: Byte, g: Byte, b: Byte, out: FloatArray) = fromLinear(linear[r.toInt() and 0xFF], linear[g.toInt() and 0xFF], linear[b.toInt() and 0xFF], out)

    internal fun toLab(r: Float, g: Float, b: Float, out: FloatArray) {
        fun open(v: Float): Float { val t = v.coerceIn(0f, 1f) * 255f; val i = t.toInt().coerceAtMost(254); return linear[i] + (linear[i + 1] - linear[i]) * (t - i) }
        fromLinear(open(r), open(g), open(b), out)
    }

    private fun fromLinear(r: Float, g: Float, b: Float, out: FloatArray) {
        val l = cbrt(0.41222147f * r + 0.53633254f * g + 0.051445993f * b)
        val m = cbrt(0.2119035f * r + 0.6806995f * g + 0.10739696f * b)
        val s = cbrt(0.08830246f * r + 0.28171884f * g + 0.6299787f * b)
        out[0] = 0.21045426f * l + 0.7936178f * m - 0.004072047f * s
        out[1] = 1.9779985f * l - 2.4285922f * m + 0.4505937f * s
        out[2] = 0.025904037f * l + 0.78277177f * m - 0.80867577f * s
    }

    internal fun toRgb(l: Float, a: Float, b: Float, out: FloatArray) {
        fun cube(v: Float) = v * v * v
        val x = cube(l + 0.39633778f * a + 0.21580376f * b)
        val y = cube(l - 0.105561346f * a - 0.06385417f * b)
        val z = cube(l - 0.08948418f * a - 1.2914856f * b)
        fun close(v: Float) = (if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f).coerceIn(0f, 1f)
        out[0] = close(4.0767417f * x - 3.3077116f * y + 0.23096994f * z)
        out[1] = close(-1.268438f * x + 2.6097574f * y - 0.34131938f * z)
        out[2] = close(-0.0041960863f * x - 0.7034186f * y + 1.7076147f * z)
    }
}
