package com.littlerogger.lensphoto.render

import com.littlerogger.lensphoto.model.Geometry
import com.littlerogger.lensphoto.model.Light
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pontos de luz a somar em cada lugar da foto enquadrada, em baixa resolução: a borda da mão do laboratorista é sempre macia. */
class LightMap(val width: Int, val height: Int, val stops: FloatArray) {
    companion object {
        private const val SIDE = 256

        /** Null se não há luz nenhuma. [photoW] e [photoH] são da foto original em pé, em qualquer escala. */
        fun of(lights: List<Light>, photoW: Int, photoH: Int, geometry: Geometry): LightMap? {
            if (lights.isEmpty()) return null
            val (w, h) = Photos.outputSize(photoW, photoH, geometry)
            val scale = SIDE / max(w, h).toFloat()
            val matrix = Photos.matrix(photoW, photoH, geometry)
            val long = max(photoW, photoH)
            return build(lights, max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()), { matrix.mapRadius(it * long) * scale }) { p ->
                for (i in p.indices) p[i] *= if (i % 2 == 0) photoW else photoH
                matrix.mapPoints(p)
                for (i in p.indices) p[i] *= scale
            }
        }

        /** Pontos de luz já somados em um lugar da foto original. */
        fun at(lights: List<Light>, x: Float, y: Float, photoW: Int, photoH: Int): Float {
            val long = max(photoW, photoH).toFloat()
            var sum = 0f
            for (light in lights) for (i in 0 until light.dabs.size / 3) {
                val dx = (light.dabs[3 * i] - x) * photoW / long; val dy = (light.dabs[3 * i + 1] - y) * photoH / long
                val d = (dx * dx + dy * dy) / (light.radius * light.radius)
                if (d < 1) sum += light.dabs[3 * i + 2] * (1 - d) * (1 - d)
            }
            return sum.coerceIn(-Light.LIMIT, Light.LIMIT)
        }

        /** [place] leva pontos x, y da foto original para o mapa, e [size] faz o mesmo com o raio. */
        internal fun build(lights: List<Light>, w: Int, h: Int, size: (Float) -> Float, place: (FloatArray) -> Unit): LightMap {
            val out = FloatArray(w * h)
            for (light in lights) {
                val count = light.dabs.size / 3
                val at = FloatArray(count * 2) { light.dabs[it / 2 * 3 + it % 2] }
                place(at)
                val r = size(light.radius).coerceAtLeast(1.5f)
                for (i in 0 until count) {
                    val cx = at[2 * i] - 0.5f; val cy = at[2 * i + 1] - 0.5f; val stops = light.dabs[3 * i + 2]
                    for (y in max(0, (cy - r).toInt())..min(h - 1, (cy + r).toInt() + 1)) for (x in max(0, (cx - r).toInt())..min(w - 1, (cx + r).toInt() + 1)) {
                        val d = ((x - cx) * (x - cx) + (y - cy) * (y - cy)) / (r * r)
                        if (d < 1) out[y * w + x] += stops * (1 - d) * (1 - d)
                    }
                }
            }
            for (i in out.indices) out[i] = out[i].coerceIn(-Light.LIMIT, Light.LIMIT)
            return LightMap(w, h, out)
        }
    }
}
