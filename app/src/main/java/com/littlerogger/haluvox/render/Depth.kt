package com.littlerogger.haluvox.render

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** A distância de cada ponto da foto, de 0 (o mais longe) a 1 (o mais perto). Como na óptica, conta o inverso dos metros. */
class Depth(val w: Int, val h: Int, val near: FloatArray) {
    init { require(near.size == w * h) }

    /** A distância em ([x], [y]), de 0 a 1 da foto: o meio de uma vizinhança, para um toque na beirada não pegar o fundo. */
    fun at(x: Float, y: Float): Float {
        val r = max(1, max(w, h) / 160)
        val cx = (x * w).toInt().coerceIn(0, w - 1); val cy = (y * h).toInt().coerceIn(0, h - 1)
        val around = ArrayList<Float>()
        for (v in max(0, cy - r)..min(h - 1, cy + r)) for (u in max(0, cx - r)..min(w - 1, cx + r)) around += near[v * w + u]
        around.sort()
        return around[around.size / 2]
    }

    /** Onde focar quando a pessoa ainda não tocou: a distância mais comum no meio da foto, com preferência pelo que está perto. */
    fun subject(): Float {
        val bins = FloatArray(BINS)
        for (y in 0 until h step 2) for (x in 0 until w step 2) {
            val u = (x / w.toFloat() - 0.5f) / 0.28f; val v = (y / h.toFloat() - 0.5f) / 0.32f
            val d = near[y * w + x]
            bins[(d * BINS).toInt().coerceIn(0, BINS - 1)] += exp(-(u * u + v * v) / 2) * (0.15f + d)
        }
        fun soft(i: Int) = bins[i] * 0.5f + (if (i > 0) bins[i - 1] else 0f) * 0.25f + (if (i < BINS - 1) bins[i + 1] else 0f) * 0.25f
        return ((0 until BINS).maxByOrNull(::soft)!! + 0.5f) / BINS
    }

    companion object {
        private const val BINS = 40

        /** Põe os números crus da IA entre 0 e 1, sem deixar um ponto perdido mandar na escala. */
        fun of(raw: FloatArray, w: Int, h: Int): Depth {
            val sorted = raw.copyOf().also { it.sort() }
            val low = sorted[sorted.size / 100]; val span = max(1e-6f, sorted[sorted.size - 1 - sorted.size / 100] - low)
            return Depth(w, h, FloatArray(raw.size) { ((raw[it] - low) / span).coerceIn(0f, 1f) })
        }

        /**
         * Leva [rough] ao tamanho [w] x [h] da foto, com as bordas da distância encostando nas bordas do que se vê ([luma], de
         * 0 a 1): é o filtro guiado. Sem isso o desfoque deixaria uma aura em volta de cabelos e folhas.
         */
        fun refine(rough: Depth, luma: FloatArray, w: Int, h: Int): Depth {
            val d = FloatArray(w * h)
            for (y in 0 until h) {
                val v = ((y + 0.5f) * rough.h / h - 0.5f).coerceIn(0f, rough.h - 1f); val iy = min(v.toInt(), max(0, rough.h - 2)); val fy = v - iy
                for (x in 0 until w) {
                    val u = ((x + 0.5f) * rough.w / w - 0.5f).coerceIn(0f, rough.w - 1f); val ix = min(u.toInt(), max(0, rough.w - 2)); val fx = u - ix
                    val i = iy * rough.w + ix; val r = min(1, rough.w - 1); val b = if (rough.h > 1) rough.w else 0
                    d[y * w + x] = (rough.near[i] * (1 - fx) + rough.near[i + r] * fx) * (1 - fy) + (rough.near[i + b] * (1 - fx) + rough.near[i + b + r] * fx) * fy
                }
            }
            val r = max(2, max(w, h) / 85)
            val mg = mean(luma, w, h, r); val md = mean(d, w, h, r)
            val gd = mean(FloatArray(w * h) { luma[it] * d[it] }, w, h, r); val gg = mean(FloatArray(w * h) { luma[it] * luma[it] }, w, h, r)
            val a = FloatArray(w * h) { (gd[it] - mg[it] * md[it]) / (gg[it] - mg[it] * mg[it] + 2e-4f) }
            val ma = mean(a, w, h, r); val mb = mean(FloatArray(w * h) { md[it] - a[it] * mg[it] }, w, h, r)
            return Depth(w, h, FloatArray(w * h) { (ma[it] * luma[it] + mb[it]).coerceIn(0f, 1f) })
        }

        /** Média num quadrado de raio [r]; na beirada conta só o que existe. */
        internal fun mean(v: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            fun line(from: FloatArray, to: FloatArray, start: Int, step: Int, n: Int) {
                var sum = 0.0
                for (i in 0..min(r, n - 1)) sum += from[start + i * step]
                for (i in 0 until n) {
                    to[start + i * step] = (sum / (min(n - 1, i + r) - max(0, i - r) + 1)).toFloat()
                    if (i + r + 1 < n) sum += from[start + (i + r + 1) * step]
                    if (i - r >= 0) sum -= from[start + (i - r) * step]
                }
            }
            val a = FloatArray(v.size); val b = FloatArray(v.size)
            for (y in 0 until h) line(v, a, y * w, 1, w)
            for (x in 0 until w) line(a, b, x, w, h)
            return b
        }
    }
}
