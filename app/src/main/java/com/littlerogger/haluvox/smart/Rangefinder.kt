package com.littlerogger.haluvox.smart

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.littlerogger.haluvox.render.Depth
import com.littlerogger.haluvox.render.Photos
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** O telêmetro do app: mede, por uma foto só, o que está perto e o que está longe. */
class Rangefinder(context: Context, private val engine: Engine) {
    private val shelf = File(context.cacheDir, "distancias")
    private var last: Pair<String, Depth>? = null

    /** A distância de cada ponto de [guide], a foto de trabalho. [name] identifica o negativo e o que já foi feito nele. */
    suspend fun measure(guide: Bitmap, name: String): Depth = withContext(Dispatchers.Default) {
        last?.let { (key, depth) -> if (key == name && depth.w == guide.width && depth.h == guide.height) return@withContext depth }
        val file = File(shelf, MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(16).joinToString("") { "%02x".format(it) })
        val rough = read(file) ?: ask(guide).also { write(file, it) }
        val pixels = Photos.pixels(guide)
        val luma = FloatArray(pixels.size) { val p = pixels[it]; ((p shr 16 and 0xFF) * 0.299f + (p shr 8 and 0xFF) * 0.587f + (p and 0xFF) * 0.114f) / 255f }
        Depth.refine(rough, luma, guide.width, guide.height).also { last = name to it }
    }

    private suspend fun ask(guide: Bitmap): Depth {
        val soft = if (guide.width >= 2 * WIDE && guide.height >= 2 * HIGH) Bitmap.createScaledBitmap(guide, guide.width / 2, guide.height / 2, true) else guide
        val square = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888)
        Canvas(square).drawBitmap(soft, null, Rect(0, 0, WIDE, HIGH), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val pixels = Photos.pixels(square); val n = pixels.size
        val image = FloatArray(n * 3) { i -> val c = i / n; ((pixels[i % n] shr (16 - 8 * c) and 0xFF) / 255f - MEAN[c]) / SPREAD[c] }
        return Depth.of(engine.run(Brain.DISTANCE, listOf(image))[0], WIDE, HIGH)
    }

    private fun read(file: File): Depth? = try {
        if (file.length() != WIDE * HIGH * 2L) null
        else ByteBuffer.wrap(file.readBytes()).asShortBuffer().let { b -> Depth(WIDE, HIGH, FloatArray(WIDE * HIGH) { (b[it].toInt() and 0xFFFF) / 65535f }) }.also { file.setLastModified(System.currentTimeMillis()) }
    } catch (_: IOException) { null }

    private fun write(file: File, depth: Depth) = try {
        shelf.mkdirs()
        shelf.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT - 1)?.forEach { it.delete() }
        file.writeBytes(ByteBuffer.allocate(depth.near.size * 2).apply { depth.near.forEach { putShort((it * 65535f + 0.5f).toInt().toShort()) } }.array())
    } catch (e: IOException) {
        Log.w("Haluvox", "distância não guardada", e) // só custa medir de novo
        Unit
    }

    companion object {
        const val WIDE = 686
        const val HIGH = 518
        private const val KEPT = 30
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val SPREAD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
