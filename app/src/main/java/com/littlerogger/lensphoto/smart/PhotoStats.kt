package com.littlerogger.lensphoto.smart

import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Param
import com.littlerogger.lensphoto.model.Scene
import kotlin.math.abs
import kotlin.math.log2

/** Medidas de luz e cor da foto. Tudo em 0..1, exceto [warmth] e [tint] (negativo = azul/verde, positivo = amarelo/magenta). */
data class PhotoStats(
    val brightness: Float,
    val black: Float,
    val white: Float,
    val saturation: Float,
    val warmth: Float,
    val tint: Float,
    val greens: Float,
    val blues: Float,
    val oranges: Float,
    val darkShare: Float,
    val castWarmth: Float,
    val castTint: Float,
) {
    val lowKey get() = brightness < 0.28f

    /** Cenas que dá para inferir só pela cor; o detector de imagem complementa. */
    fun scenes(): Map<Scene, Float> = buildMap {
        if (brightness < 0.24f && darkShare > 0.5f) put(Scene.NIGHT, 0.6f)
        if (oranges > 0.35f && warmth > 0.18f && darkShare > 0.15f) put(Scene.SUNSET, 0.4f)
        if (greens > 0.35f) put(Scene.NATURE, 0.5f)
    }

    /** Correção automática discreta: aproxima da exposição média, abre contraste e tira parte da dominante de cor. */
    fun autoAdjust(look: Look): Look {
        val night = darkShare > 0.6f
        val target = if (night) 0.30f else 0.46f
        val stops = log2(linear(target) / linear(brightness.coerceIn(0.05f, 0.95f)))
        val exposure = (stops * 0.5f / 2f).coerceIn(-0.35f, 0.4f)
        val range = white - black
        return look
            .with(Param.EXPOSURE, round(exposure))
            .with(Param.CONTRAST, round(((0.85f - range) * 0.8f).coerceIn(0f, 0.35f)))
            .with(Param.HIGHLIGHTS, round(if (white > 0.96f) -0.25f else 0f))
            .with(Param.SHADOWS, round(if (black < 0.04f && darkShare > 0.25f) 0.2f else 0f))
            .with(Param.TEMPERATURE, round((-castWarmth * 1.3f).coerceIn(-0.3f, 0.3f)))
            .with(Param.TINT, round((-castTint * 1.3f).coerceIn(-0.2f, 0.2f)))
            .with(Param.VIBRANCE, round(((0.35f - saturation) * 0.8f).coerceIn(0f, 0.25f)))
    }

    /**
     * Aproxima esta foto da luz e da cor da foto-guia [other], somando a correção ao visual dela [look]. A diferença
     * é tirada só em parte: uma cena mais escura continua um pouco mais escura.
     */
    fun matching(other: PhotoStats, look: Look): Look {
        val stops = log2(linear(other.brightness.coerceIn(0.05f, 0.95f)) / linear(brightness.coerceIn(0.05f, 0.95f)))
        return look
            .with(Param.EXPOSURE, (look[Param.EXPOSURE] + round((stops * 0.6f / 2).coerceIn(-0.4f, 0.4f))).coerceIn(-1f, 1f))
            .with(Param.TEMPERATURE, (look[Param.TEMPERATURE] + round(((other.castWarmth - castWarmth) * 1.3f).coerceIn(-0.3f, 0.3f))).coerceIn(-1f, 1f))
            .with(Param.TINT, (look[Param.TINT] + round(((other.castTint - castTint) * 1.3f).coerceIn(-0.2f, 0.2f))).coerceIn(-1f, 1f))
    }

    private fun round(v: Float) = if (abs(v) < 0.02f) 0f else Math.round(v * 100) / 100f
    private fun linear(v: Float) = Math.pow(v.toDouble(), 2.2).toFloat()

    companion object {
        /** [pixels] em ARGB; uns 10 mil pontos já bastam. */
        fun of(pixels: IntArray): PhotoStats {
            val histogram = IntArray(256)
            var sum = 0f; var sat = 0f; var warm = 0f; var tint = 0f
            var greens = 0; var blues = 0; var oranges = 0
            var neutral = 0; var castW = 0f; var castT = 0f
            for (p in pixels) {
                val r = ((p shr 16) and 0xFF) / 255f
                val g = ((p shr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f
                val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val hi = maxOf(r, g, b); val lo = minOf(r, g, b); val d = hi - lo
                histogram[(y * 255).toInt().coerceIn(0, 255)]++
                sum += y
                sat += if (hi > 0f) d / hi else 0f
                warm += r - b
                tint += (r + b) / 2 - g
                // Só quase-neutros de tom médio indicam dominante; céu azul e pele não devem ser "corrigidos".
                if (d < 0.14f && y in 0.25f..0.92f) { neutral++; castW += r - b; castT += (r + b) / 2 - g }
                if (d > 0.12f) {
                    val hue = when (hi) {
                        r -> ((g - b) / d + 6) % 6
                        g -> (b - r) / d + 2
                        else -> (r - g) / d + 4
                    } * 60
                    when (hue) {
                        in 65f..170f -> greens++
                        in 180f..260f -> blues++
                        in 8f..52f -> oranges++
                    }
                }
            }
            val n = pixels.size.coerceAtLeast(1).toFloat()
            fun percentile(q: Float): Float {
                var acc = 0
                for (i in 0..255) { acc += histogram[i]; if (acc >= q * n) return i / 255f }
                return 1f
            }
            val dark = histogram.take(64).sum() / n
            val trusted = neutral > n * 0.05f
            return PhotoStats(
                brightness = sum / n, black = percentile(0.02f), white = percentile(0.98f), saturation = sat / n,
                warmth = warm / n, tint = tint / n, greens = greens / n, blues = blues / n, oranges = oranges / n,
                darkShare = dark,
                castWarmth = if (trusted) castW / neutral else 0f, castTint = if (trusted) castT / neutral else 0f,
            )
        }
    }
}
