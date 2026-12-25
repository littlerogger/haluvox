package com.littlerogger.lensphoto.smart

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.shrinkTo
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Separa pessoas do fundo com o modelo do ML Kit embutido no APK, sem internet. */
class PersonFinder {
    private val segmenter by lazy {
        Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build())
    }

    /** Máscara em tons de cinza (branco = pessoa); null se não houver ninguém na foto. */
    suspend fun find(photo: Bitmap): Bitmap? {
        val image = photo.shrinkTo(SIDE).copy(Bitmap.Config.ARGB_8888, false)
        val result = segmenter.process(InputImage.fromBitmap(image, 0)).await()
        val raw = result.buffer.apply { rewind(); order(ByteOrder.nativeOrder()) }.asFloatBuffer()
        val small = FloatArray(result.width * result.height).also { raw.get(it) }
        if (small.count { it > 0.6f } < small.size * 0.015f) return null

        // O modelo devolve uma máscara pequena; o filtro guiado encosta a borda dela no contorno da foto.
        val w = image.width; val h = image.height
        val mask = resize(small, result.width, result.height, w, h)
        val pixels = Photos.pixels(image)
        val light = FloatArray(w * h) { val p = pixels[it]; ((p shr 16 and 0xFF) * 0.3f + (p shr 8 and 0xFF) * 0.59f + (p and 0xFF) * 0.11f) / 255f }
        val fine = guided(light, mask, w, h, 7, 0.0008f)
        val out = IntArray(w * h) { val v = (fine[it].coerceIn(0f, 1f) * 255).toInt(); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
    }

    internal companion object {
        private const val SIDE = 640

        fun resize(from: FloatArray, fw: Int, fh: Int, w: Int, h: Int) = FloatArray(w * h) { i ->
            val x = ((i % w + 0.5f) * fw / w - 0.5f).coerceIn(0f, fw - 1f); val y = ((i / w + 0.5f) * fh / h - 0.5f).coerceIn(0f, fh - 1f)
            val x0 = x.toInt().coerceAtMost(maxOf(0, fw - 2)); val y0 = y.toInt().coerceAtMost(maxOf(0, fh - 2))
            val x1 = minOf(x0 + 1, fw - 1); val y1 = minOf(y0 + 1, fh - 1)
            val a = from[y0 * fw + x0] + (from[y0 * fw + x1] - from[y0 * fw + x0]) * (x - x0)
            val b = from[y1 * fw + x0] + (from[y1 * fw + x1] - from[y1 * fw + x0]) * (x - x0)
            a + (b - a) * (y - y0)
        }

        /** Filtro guiado (He et al.): suaviza [p] seguindo as bordas de [guide]. */
        fun guided(guide: FloatArray, p: FloatArray, w: Int, h: Int, r: Int, eps: Float): FloatArray {
            fun mean(v: FloatArray) = box(v, w, h, r)
            val mg = mean(guide); val mp = mean(p)
            val corr = mean(FloatArray(p.size) { guide[it] * p[it] }); val square = mean(FloatArray(p.size) { guide[it] * guide[it] })
            val a = FloatArray(p.size) { (corr[it] - mg[it] * mp[it]) / (square[it] - mg[it] * mg[it] + eps) }
            val b = FloatArray(p.size) { mp[it] - a[it] * mg[it] }
            val ma = mean(a); val mb = mean(b)
            return FloatArray(p.size) { ma[it] * guide[it] + mb[it] }
        }

        private fun box(v: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val across = FloatArray(v.size); val out = FloatArray(v.size)
            fun line(from: FloatArray, to: FloatArray, start: Int, step: Int, n: Int) {
                var sum = 0f; var count = 0
                for (i in 0 until minOf(r, n)) { sum += from[start + i * step]; count++ }
                for (i in 0 until n) {
                    if (i + r < n) { sum += from[start + (i + r) * step]; count++ }
                    if (i - r - 1 >= 0) { sum -= from[start + (i - r - 1) * step]; count-- }
                    to[start + i * step] = sum / count
                }
            }
            for (y in 0 until h) line(v, across, y * w, 1, w)
            for (x in 0 until w) line(across, out, x, w, h)
            return out
        }
    }
}
