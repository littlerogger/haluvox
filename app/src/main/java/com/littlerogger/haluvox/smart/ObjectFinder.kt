package com.littlerogger.haluvox.smart

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.littlerogger.haluvox.model.Silhouette
import com.littlerogger.haluvox.render.Photos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Acha o objeto inteiro a partir de um toque. Ler a foto demora um pouco; depois, cada toque é quase imediato. */
class ObjectFinder(private val engine: Engine) {
    private var read: Pair<Bitmap, List<FloatArray>>? = null

    /** O objeto sob [points] (pares x,y de 0 a 1), ou null se não há nada destacado ali. */
    suspend fun find(photo: Bitmap, points: List<Float>): Silhouette? = withContext(Dispatchers.Default) {
        val features = read?.takeIf { it.first === photo }?.second ?: look(photo).also { read = photo to it }
        val answer = engine.run(Brain.TOUCH, listOf(canvas(points)) + features)[0]
        val w: Int; val h: Int
        max(photo.width, photo.height).let { long -> w = (photo.width * KEPT / long.toFloat()).roundToInt().coerceAtLeast(1); h = (photo.height * KEPT / long.toFloat()).roundToInt().coerceAtLeast(1) }
        val fine = PersonFinder.resize(answer, SIDE, SIDE, w, h)
        val bits = BooleanArray(w * h) { fine[it] > 0.5f }
        Silhouette.of(bits, w, h).takeIf { it.area > SPECK }
    }

    fun forget() { read = null }

    private suspend fun look(photo: Bitmap): List<FloatArray> {
        val small = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(photo, null, Rect(0, 0, SIDE, SIDE), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val pixels = Photos.pixels(small)
        small.recycle()
        return engine.run(Brain.LOOK, listOf(FloatArray(pixels.size * 3) { (pixels[it / 3] shr (16 - 8 * (it % 3)) and 0xFF) / 255f }))
    }

    internal companion object {
        const val SIDE = 768
        private const val KEPT = 640       // lado maior da silhueta guardada
        private const val SPECK = 0.00005f

        /** Como o modelo recebe o dedo: um pontinho de raio 2 na primeira camada, e uma linha de pontinhos num risco. */
        fun canvas(points: List<Float>): FloatArray {
            val out = FloatArray(SIDE * SIDE * 3)
            fun dot(cx: Int, cy: Int) { for (y in -2..2) for (x in -2..2) if (x * x + y * y <= 4 && cx + x in 0 until SIDE && cy + y in 0 until SIDE) out[((cy + y) * SIDE + cx + x) * 3] = 1f }
            var px = 0f; var py = 0f
            for (i in points.indices step 2) {
                val x = points[i] * SIDE; val y = points[i + 1] * SIDE
                val n = if (i == 0) 1 else max(1, max(kotlin.math.abs(x - px), kotlin.math.abs(y - py)).roundToInt())
                for (s in 1..n) { val t = s / n.toFloat(); dot((if (i == 0) x else px + (x - px) * t).roundToInt(), (if (i == 0) y else py + (y - py) * t).roundToInt()) }
                px = x; py = y
            }
            return out
        }
    }
}
