package com.littlerogger.haluvox.smart

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.render.Mending
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Recolor
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Restaura fotos antigas. A IA treinada para o Haluvox só responde duas coisas: onde está o estrago e como a cor desbotou.
 * Quem fecha os riscos é a própria foto em volta, e quem refaz os buracos é o apagador. O resto da foto não é redesenhado.
 */
class Restorer(context: Context, private val engine: Engine, private val eraser: Eraser) {
    /** O que a IA viu numa foto. */
    private class Study(val mending: Mending, val recolor: Recolor)

    private val shelf = File(context.cacheDir, "restauros")
    private var last: Pair<String, Study>? = null

    /**
     * Conserta riscos e buracos de [photo]. [guide] é a foto em resolução de trabalho, a que a IA vê; as duas voltam
     * consertadas, porque o apagador continua a partir da de trabalho. [name] identifica o negativo.
     */
    suspend fun mend(photo: Bitmap, guide: Bitmap, name: String, onSimple: () -> Unit = {}): Pair<Bitmap, Bitmap> = withContext(Dispatchers.Default) {
        val mending = study(guide, name).mending
        if (mending.isEmpty) return@withContext photo to guide
        val small = guide.copy(Bitmap.Config.ARGB_8888, true).also { close(it, mending) }
        val large = if (photo === guide) null else photo.copy(Bitmap.Config.ARGB_8888, true).also { close(it, mending) }
        if (mending.wide.isEmpty()) return@withContext (large ?: small) to small
        val strokes = mending.wide.map { Stroke(emptyList(), 0.03f, it, rebuilt = true) }
        val outSmall = eraser.erase(small, small, strokes, "$name#restauro", onSimple = onSimple)
        // Os fundos já foram imaginados na linha de cima: aqui só entram na foto grande.
        val outLarge = large?.let { eraser.erase(it, small, strokes, "$name#restauro") }
        (outLarge ?: outSmall) to outSmall
    }

    /** Devolve a cor a [photo], que pode já ter sido consertada e apagada. [guide] é a foto de trabalho como ela veio. */
    suspend fun tint(photo: Bitmap, guide: Bitmap, name: String, amount: Float): Bitmap = withContext(Dispatchers.Default) {
        val recolor = study(guide, name).recolor
        photo.copy(Bitmap.Config.ARGB_8888, true).also { recolor(it, recolor, amount) }
    }

    private suspend fun study(guide: Bitmap, name: String): Study {
        last?.let { (key, study) -> if (key == name) return study }
        val file = File(shelf, MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(16).joinToString("") { "%02x".format(it) })
        val study = read(file, guide.width, guide.height) ?: look(guide).also { (map, grid) -> write(file, map, grid) }.let { (map, grid) -> study(map, grid, guide.width, guide.height) }
        last = name to study
        return study
    }

    private fun study(map: ByteArray, grid: FloatArray, w: Int, h: Int) = Study(Mending.of(FloatArray(map.size) { (map[it].toInt() and 0xFF) / 255f }, w, h), Recolor(grid))

    /** Uma olhada na foto inteira, para a cor, e outra em cada pedaço, para os riscos finos. */
    private suspend fun look(guide: Bitmap): Pair<ByteArray, FloatArray> = withContext(Dispatchers.Default) {
        val whole = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
        val soft = if (min(guide.width, guide.height) >= 2 * TILE) Bitmap.createScaledBitmap(guide, guide.width / 2, guide.height / 2, true) else guide
        Canvas(whole).drawBitmap(soft, null, Rect(0, 0, TILE, TILE), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val grid = ask(Photos.pixels(whole))[1]
        val w = guide.width; val h = guide.height
        val pixels = Photos.pixels(guide)
        val sum = FloatArray(w * h); val weight = FloatArray(w * h)
        val fade = FloatArray(TILE) { i -> sin(PI * (i + 1) / (TILE + 1)).toFloat().let { it * it } }
        for (y0 in cuts(h)) for (x0 in cuts(w)) {
            ensureActive()
            val piece = IntArray(TILE * TILE) { i -> pixels[mirror(y0 + i / TILE, h) * w + mirror(x0 + i % TILE, w)] }
            val map = ask(piece)[0]
            for (y in 0 until min(TILE, h - y0)) for (x in 0 until min(TILE, w - x0)) {
                val i = (y0 + y) * w + x0 + x
                val k = fade[y] * fade[x] + 1e-3f
                sum[i] += map[y * TILE + x] * k; weight[i] += k
            }
        }
        ByteArray(w * h) { (sum[it] / weight[it] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte() } to grid
    }

    private suspend fun ask(pixels: IntArray): List<FloatArray> {
        val n = pixels.size
        val image = FloatArray(n * 3) { i -> (pixels[i % n] shr (16 - 8 * (i / n)) and 0xFF) / 255f }
        return engine.run(Brain.RESTORE, listOf(image)) { (map, grid) -> map.all { it in -0.01f..1.01f } && grid.all { abs(it) < 4f } }
    }

    // region Aplicar

    /** Fecha os riscos em pedaços, para uma foto de 12 megapixels não encher a memória. */
    private fun close(photo: Bitmap, mending: Mending) {
        val k = max(photo.width, photo.height) / max(mending.w, mending.h).toFloat()
        for (top in 0 until photo.height step STEP) for (left in 0 until photo.width step STEP) {
            val area = Rect(max(0, left - EDGE), max(0, top - EDGE), min(photo.width, left + STEP + EDGE), min(photo.height, top + STEP + EDGE))
            val w = area.width(); val h = area.height()
            fun marked(x: Int, y: Int) = mending.thin[min(((y + 0.5f) / k).toInt(), mending.h - 1) * mending.w + min(((x + 0.5f) / k).toInt(), mending.w - 1)]
            val hole = BooleanArray(w * h) { i -> marked(area.left + i % w, area.top + i / w) }
            if (hole.none { it }) continue
            val pixels = IntArray(w * h).also { photo.getPixels(it, 0, w, area.left, area.top, w, h) }
            Mending.close(pixels, w, h, hole, seed = top * 31 + left)
            // Só o miolo volta para a foto: a beirada é do pedaço vizinho.
            val r = min(photo.width, left + STEP); val b = min(photo.height, top + STEP)
            photo.setPixels(pixels, (top - area.top) * w + left - area.left, w, left, top, r - left, b - top)
        }
    }

    private fun recolor(photo: Bitmap, recolor: Recolor, amount: Float) {
        val w = photo.width
        for (top in 0 until photo.height step STEP) {
            val n = min(STEP, photo.height - top)
            val pixels = IntArray(w * n).also { photo.getPixels(it, 0, w, 0, top, w, n) }
            recolor.apply(pixels, w, photo.height, top, amount)
            photo.setPixels(pixels, 0, w, 0, top, w, n)
        }
    }

    // endregion

    // region O que já foi visto

    private fun read(file: File, w: Int, h: Int): Study? = try {
        if (file.length() != w.toLong() * h + Recolor.SIZE * 4) null
        else ByteBuffer.wrap(file.readBytes()).let { b ->
            val grid = FloatArray(Recolor.SIZE) { b.getFloat() }
            study(ByteArray(w * h).also { b.get(it) }, grid, w, h).also { file.setLastModified(System.currentTimeMillis()) }
        }
    } catch (_: IOException) { null }

    private fun write(file: File, map: ByteArray, grid: FloatArray) = try {
        shelf.mkdirs()
        shelf.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT - 1)?.forEach { it.delete() }
        file.writeBytes(ByteBuffer.allocate(grid.size * 4 + map.size).apply { grid.forEach { putFloat(it) }; put(map) }.array())
    } catch (e: IOException) {
        Log.w("Haluvox", "restauro não guardado", e) // só custa olhar de novo
        Unit
    }

    // endregion

    internal companion object {
        const val TILE = 512
        private const val OVERLAP = 96
        private const val STEP = 1024
        private const val EDGE = 48
        private const val KEPT = 12

        /** Onde começa cada pedaço de um lado de [n] pontos; o último encosta no fim. */
        fun cuts(n: Int): List<Int> = if (n <= TILE) listOf(0) else (0 until n step TILE - OVERLAP).map { min(it, n - TILE) }.distinct()

        /** Uma foto menor que o pedaço continua espelhada. */
        fun mirror(i: Int, n: Int): Int {
            if (i < n) return i
            if (n == 1) return 0
            val period = 2 * (n - 1)
            return (i % period).let { if (it < n) it else period - it }
        }
    }
}
