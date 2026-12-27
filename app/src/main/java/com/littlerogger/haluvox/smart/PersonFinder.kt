package com.littlerogger.haluvox.smart

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.shrinkTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Quem está na foto, em tons de cinza: [mask] separa a pessoa do fundo e [skin] diz onde pode haver pele, inclusive nos rostos ao longe. */
class People(val mask: Bitmap?, val skin: Bitmap?) {
    companion object { val NOBODY = People(null, null) }
}

/** Separa pessoas do fundo com o modelo do ML Kit embutido no APK, sem internet. */
class PersonFinder {
    private val segmenter by lazy {
        Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build())
    }

    /** A máscara da pessoa e a da pele. O recorte da pessoa só enxerga quem está perto; os rostos completam. */
    suspend fun people(photo: Bitmap): People {
        val image = photo.shrinkTo(SIDE).copy(Bitmap.Config.ARGB_8888, false)
        val mask = find(image)
        val faces = try {
            Faces.client.process(InputImage.fromBitmap(image, 0)).await().map { Rect(it.boundingBox) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("PersonFinder", "rostos", e)
            emptyList()
        }
        val apart = faces.filter { f -> mask == null || Color.red(mask.getPixel(f.centerX().coerceIn(0, mask.width - 1), f.centerY().coerceIn(0, mask.height - 1))) < 150 }
        return People(mask, if (apart.isEmpty()) mask else withFaces(mask, apart, image.width, image.height))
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

        /** Um oval macio em cada rosto, com folga para testa, orelhas e pescoço; o resto quem separa é a cor. */
        fun withFaces(mask: Bitmap?, faces: List<Rect>, w: Int, h: Int): Bitmap {
            val out = mask?.copy(Bitmap.Config.ARGB_8888, true) ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            val canvas = Canvas(out)
            for (f in faces) {
                val r = f.width() * 0.85f
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(0f, 0f, r, intArrayOf(Color.WHITE, Color.WHITE, 0x00FFFFFF), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP) }
                canvas.save()
                canvas.translate(f.exactCenterX(), f.exactCenterY() + f.height() * 0.08f)
                canvas.scale(1f, 1.25f * f.height() / f.width().coerceAtLeast(1))
                canvas.drawCircle(0f, 0f, r, paint)
                canvas.restore()
            }
            return out
        }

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
