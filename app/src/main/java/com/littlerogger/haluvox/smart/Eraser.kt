package com.littlerogger.haluvox.smart

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.littlerogger.haluvox.model.Silhouette
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.render.Backing
import com.littlerogger.haluvox.render.Healer
import com.littlerogger.haluvox.render.Photos
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Apaga objetos: a IA imagina o fundo, e a textura vem da própria foto. Edições antigas seguem com a cópia de retalhos. */
class Eraser(private val context: Context, private val engine: Engine) {
    private val shelf = File(context.cacheDir, "fundos")

    /**
     * Apaga os [strokes] em sequência. [guide] é a foto em resolução de trabalho, usada para decidir; [photo] é a que muda.
     * Os fundos ficam guardados por [name] (o negativo) e pelo que já tinha sido apagado, para não pensar duas vezes.
     * [together] diz que os [strokes] são estragos de uma mesma foto: ao refazer um, a IA sabe que os outros também não valem.
     * [onSimple] avisa que a IA não pôde trabalhar e valeu a cópia de retalhos.
     */
    suspend fun erase(photo: Bitmap, guide: Bitmap, strokes: List<Stroke>, name: String, before: List<Stroke> = emptyList(), together: Boolean = false, onSimple: () -> Unit = {}): Bitmap = withContext(Dispatchers.Default) {
        if (strokes.isEmpty()) return@withContext photo
        val small = guide.copy(Bitmap.Config.ARGB_8888, true)
        val large = if (photo === guide) null else photo.copy(Bitmap.Config.ARGB_8888, true)
        val past = ArrayList(before)
        for ((n, s) in strokes.withIndex()) {
            past += s
            val others = if (together) strokes.drop(n + 1).mapNotNull { it.shape } else emptyList()
            val backing = if (s.rebuilt) backing(small, s, others, key(name, past)) else null
            if (backing != null) {
                paint(small, backing, s, 1f)
                large?.let { paint(it, backing, s, max(it.width, it.height) / max(small.width, small.height).toFloat()) }
            } else {
                if (s.rebuilt) onSimple()
                Healer.patch(small, large, s)
            }
        }
        if (large == null) small else large.also { small.recycle() }
    }

    /** Null quando não há o que reconstruir ou o aparelho não tem memória para a IA. */
    private suspend fun backing(photo: Bitmap, s: Stroke, others: List<Silhouette>, key: String): Backing? {
        val hole = cover(s, photo.width, photo.height, Rect(0, 0, photo.width, photo.height), GROW * max(photo.width, photo.height), 0f)
        val box = bounds(hole, photo.width, photo.height) ?: return null
        // Um quadrado com o dobro do buraco: a IA precisa ver o que há em volta.
        val shorter = min(photo.width, photo.height)
        val side = (max(box.width(), box.height()) * 2).coerceIn(min(256, shorter), shorter)
        val x0 = (box.centerX() - side / 2).coerceIn(0, photo.width - side); val y0 = (box.centerY() - side / 2).coerceIn(0, photo.height - side)
        val size = Backing.SIZE
        val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val steps = Bitmap.createBitmap(photo, x0, y0, side, side).let { cut -> if (side >= 2 * size) Bitmap.createScaledBitmap(cut, side / 2, side / 2, true) else cut }
        Canvas(square).drawBitmap(steps, null, Rect(0, 0, size, size), SMOOTH)
        val seen = Photos.pixels(square)
        val void = if (others.isEmpty()) null else BooleanArray(size * size).also { v ->
            for (o in others) {
                val bits = o.toBits(); val k = o.w / photo.width.toFloat()
                for (i in v.indices) {
                    val x = ((x0 + (i % size + 0.5f) * side / size) * k).toInt().coerceIn(0, o.w - 1); val y = ((y0 + (i / size + 0.5f) * side / size) * k).toInt().coerceIn(0, o.h - 1)
                    if (bits[y * o.w + x]) v[i] = true
                }
            }
        }
        val gap = BooleanArray(size * size) { i ->
            val x = x0 + (i % size + 0.5f) * side / size; val y = y0 + (i / size + 0.5f) * side / size
            hole[y.toInt().coerceAtMost(photo.height - 1) * photo.width + x.toInt().coerceAtMost(photo.width - 1)].toInt() and 0xFF > 40 || void?.get(i) == true
        }
        if (gap.none { it } || gap.count { it } > gap.size * FULL) return null
        val fill = remembered(key) ?: (if (engine.fits(Brain.REBUILD)) imagine(seen, gap) else null)?.also { remember(key, it) } ?: return null
        return Backing.of(x0, y0, side, seen, fill, gap)
    }

    /** O que a IA põe no lugar de [gap]. */
    private suspend fun imagine(photo: IntArray, gap: BooleanArray): IntArray? {
        val n = photo.size
        val image = FloatArray(n * 3) { i -> (photo[i % n] shr (16 - 8 * (i / n)) and 0xFF) / 255f }
        val mask = FloatArray(n) { if (gap[it]) 1f else 0f }
        val out = try {
            engine.run(Brain.REBUILD, listOf(image, mask)) { answer -> matches(answer[0], image, gap) }[0]
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Haluvox", "apagador", e)
            return null
        } catch (e: OutOfMemoryError) {
            Log.w("Haluvox", "apagador", e)
            return null
        }
        return IntArray(n) { i -> var p = 0xFF; for (ch in 0..2) p = p shl 8 or (out[ch * n + i] * 255f + 0.5f).toInt().coerceIn(0, 255); p }
    }

    private fun paint(photo: Bitmap, b: Backing, s: Stroke, k: Float) {
        val area = Rect(floor(b.x0 * k).toInt().coerceAtLeast(0), floor(b.y0 * k).toInt().coerceAtLeast(0), ceil((b.x0 + b.side) * k).toInt().coerceAtMost(photo.width), ceil((b.y0 + b.side) * k).toInt().coerceAtMost(photo.height))
        val w = area.width(); val h = area.height()
        val cover = cover(s, photo.width, photo.height, area, GROW * max(photo.width, photo.height), max(1f, SOFT * max(photo.width, photo.height)))
        val pixels = IntArray(w * h).also { photo.getPixels(it, 0, w, area.left, area.top, w, h) }
        b.paint(pixels, w, h, area.left, area.top, k) { (cover[it].toInt() and 0xFF) / 255f }
        photo.setPixels(pixels, 0, w, area.left, area.top, w, h)
    }

    // region Fundos já imaginados

    private fun key(name: String, past: List<Stroke>) = MessageDigest.getInstance("SHA-256").digest((name + past.joinToString { it.toJson().toString() }).toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun remembered(key: String): IntArray? = File(shelf, key).takeIf { it.length() == Backing.SIZE * Backing.SIZE * 4L }?.let { file ->
        try { ByteBuffer.wrap(file.readBytes()).asIntBuffer().let { b -> IntArray(b.remaining()).also(b::get) }.also { file.setLastModified(System.currentTimeMillis()) } } catch (_: IOException) { null }
    }

    private fun remember(key: String, fill: IntArray) = try {
        shelf.mkdirs()
        // Os mais esquecidos dão lugar aos novos.
        shelf.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT - 1)?.forEach { it.delete() }
        File(shelf, key).writeBytes(ByteBuffer.allocate(fill.size * 4).apply { asIntBuffer().put(fill) }.array())
    } catch (e: IOException) {
        Log.w("Haluvox", "fundo não guardado", e) // só custa refazer
        Unit
    }

    // endregion

    companion object {
        private const val FULL = 0.85f          // um buraco maior que isto não tem em volta de onde tirar o fundo
        private const val GROW = 0.006f         // folga em volta do objeto, em fração do lado maior: pega a borda e o brilho dela
        private const val SOFT = 0.0012f
        private const val KEPT = 40
        private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        /** Fora do buraco a IA devolve a foto quase igual. Se não devolveu, a conta saiu errada. */
        internal fun matches(answer: FloatArray, image: FloatArray, gap: BooleanArray): Boolean {
            var off = 0.0
            var n = 0
            for (i in image.indices) if (!gap[i % gap.size]) { off += abs(answer[i].coerceIn(0f, 1f) - image[i]); n++ }
            return n > 0 && off / n < 0.06
        }

        /**
         * Quanto cada ponto de [area] está coberto, de 0 a 255, numa foto [w] x [h]. [grow] engorda e [blur] amacia a borda,
         * os dois em pontos dessa foto.
         */
        internal fun cover(s: Stroke, w: Int, h: Int, area: Rect, grow: Float, blur: Float): ByteArray {
            val alpha = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ALPHA_8)
            val canvas = Canvas(alpha).apply { translate(-area.left.toFloat(), -area.top.toFloat()) }
            val shape = s.shape
            if (shape == null) canvas.drawPath(Healer.strokePath(s, w.toFloat(), h.toFloat()), Healer.brush(2 * s.radius * max(w, h) + grow / 2).apply { if (blur > 0) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) })
            else {
                val wide = swollen(shape, grow * shape.w / w)
                val bits = Bitmap.createBitmap(shape.w, shape.h, Bitmap.Config.ALPHA_8)
                val row = bits.rowBytes
                bits.copyPixelsFromBuffer(ByteBuffer.wrap(ByteArray(row * shape.h) { i -> if (i % row < shape.w && wide[i / row * shape.w + i % row]) -1 else 0 }))
                canvas.drawBitmap(bits, Matrix().apply { setScale(w / shape.w.toFloat(), h / shape.h.toFloat()) }, SMOOTH)
                bits.recycle()
            }
            val row = alpha.rowBytes
            val raw = ByteBuffer.allocate(row * alpha.height).also { alpha.copyPixelsToBuffer(it) }.array()
            alpha.recycle()
            return if (row == area.width()) raw else ByteArray(area.width() * area.height()) { i -> raw[i / area.width() * row + i % area.width()] }
        }

        /** A silhueta com [r] pontos a mais em volta. */
        internal fun swollen(shape: Silhouette, r: Float): BooleanArray {
            val w = shape.w; val h = shape.h
            var bits = shape.toBits()
            // Alternar vizinhança em cruz e em quadrado dá um contorno quase redondo.
            repeat(max(1, r.roundToInt())) { n ->
                val now = bits
                bits = BooleanArray(w * h) { i ->
                    val x = i % w; val y = i / w
                    now[i] || x > 0 && now[i - 1] || x < w - 1 && now[i + 1] || y > 0 && now[i - w] || y < h - 1 && now[i + w] ||
                        n % 2 == 1 && (x > 0 && y > 0 && now[i - w - 1] || x < w - 1 && y > 0 && now[i - w + 1] || x > 0 && y < h - 1 && now[i + w - 1] || x < w - 1 && y < h - 1 && now[i + w + 1])
                }
            }
            return bits
        }

        private fun bounds(cover: ByteArray, w: Int, h: Int): Rect? {
            var l = w; var t = h; var r = -1; var b = -1
            for (y in 0 until h) for (x in 0 until w) if (cover[y * w + x].toInt() and 0xFF > 40) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
            return if (r < 0) null else Rect(l, t, r + 1, b + 1)
        }
    }
}
