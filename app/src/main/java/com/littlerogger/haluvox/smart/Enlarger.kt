package com.littlerogger.haluvox.smart

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Aumenta uma foto pequena redesenhando os detalhes. A IA só vê pedaços de [TILE] pontos, então a foto vai em ladrilhos que se sobrepõem. */
class Enlarger(private val engine: Engine) {
    /** [photo] com [times] vezes o tamanho: 2 ou 4. */
    suspend fun enlarge(photo: Bitmap, times: Int, onProgress: (Float) -> Unit = {}): Bitmap = withContext(Dispatchers.Default) {
        require(times == 2 || times == NATIVE) { "$times" }
        val w = photo.width; val h = photo.height
        val across = (w + CORE - 1) / CORE; val down = (h + CORE - 1) / CORE
        val out = Bitmap.createBitmap(w * times, h * times, Bitmap.Config.ARGB_8888)
        val piece = IntArray(TILE * TILE)
        val image = FloatArray(TILE * TILE * 3)
        for (n in 0 until across * down) {
            ensureActive()
            val x0 = n % across * CORE; val y0 = n / across * CORE
            read(photo, x0 - EDGE, y0 - EDGE, piece)
            for (i in piece.indices) for (ch in 0..2) image[i * 3 + ch] = (piece[i] shr (16 - 8 * ch) and 0xFF) / 255f
            val big = engine.run(Brain.ENLARGE, listOf(image)) { answer -> matches(answer[0], image) }[0]
            val cw = min(CORE, w - x0); val chh = min(CORE, h - y0)
            out.setPixels(shrink(big, cw, chh, times), 0, cw * times, x0 * times, y0 * times, cw * times, chh * times)
            onProgress((n + 1f) / (across * down))
        }
        out
    }

    /** Um ladrilho com canto em [x0],[y0]; para fora da foto, a borda se repete. */
    private fun read(photo: Bitmap, x0: Int, y0: Int, out: IntArray) {
        val l = max(0, x0); val t = max(0, y0); val r = min(photo.width, x0 + TILE); val b = min(photo.height, y0 + TILE)
        val part = IntArray((r - l) * (b - t)).also { photo.getPixels(it, 0, r - l, l, t, r - l, b - t) }
        for (y in 0 until TILE) for (x in 0 until TILE) out[y * TILE + x] = part[((y0 + y).coerceIn(t, b - 1) - t) * (r - l) + (x0 + x).coerceIn(l, r - 1) - l]
    }

    internal companion object {
        const val TILE = 128
        const val NATIVE = 4
        private const val EDGE = 12
        const val CORE = TILE - 2 * EDGE

        /** O miolo de [cw] x [ch] pontos da resposta, de [NATIVE] vezes para [times] vezes. A resposta vem com as três cores em camadas separadas. */
        fun shrink(big: FloatArray, cw: Int, ch: Int, times: Int): IntArray {
            val side = TILE * NATIVE
            val step = NATIVE / times
            return IntArray(cw * times * ch * times) { i ->
                val x = EDGE * NATIVE + i % (cw * times) * step; val y = EDGE * NATIVE + i / (cw * times) * step
                var p = 0xFF
                for (c in 0..2) {
                    var sum = 0f
                    for (v in 0 until step) for (u in 0 until step) sum += big[(c * side + y + v) * side + x + u]
                    p = p shl 8 or (sum / (step * step) * 255f + 0.5f).toInt().coerceIn(0, 255)
                }
                p
            }
        }

        /** Vista de longe, a foto aumentada é a mesma foto. */
        fun matches(big: FloatArray, image: FloatArray): Boolean {
            val side = TILE * NATIVE
            var off = 0f
            for (i in 0 until TILE * TILE step 7) for (c in 0..2) {
                val x = i % TILE * NATIVE; val y = i / TILE * NATIVE
                var sum = 0f
                for (v in 0 until NATIVE) for (u in 0 until NATIVE) sum += big[(c * side + y + v) * side + x + u]
                off += abs(sum / (NATIVE * NATIVE) - image[i * 3 + c])
            }
            return off / (TILE * TILE / 7 * 3) < 0.08f
        }
    }
}
