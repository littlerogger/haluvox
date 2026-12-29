package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

object Photos {
    /** Decodifica em sRGB, já na orientação certa, com o lado maior limitado a [maxSide]. */
    fun decode(file: File, maxSide: Int): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0) throw IOException(tr(R.string.image_unsupported))
        var sample = 1
        while (max(options.outWidth, options.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }) ?: throw IOException(tr(R.string.image_failed))
        val fitted = raw.shrinkTo(maxSide)
        if (fitted !== raw) raw.recycle()
        val oriented = orient(fitted, orientation(file))
        if (oriented !== fitted) fitted.recycle()
        return oriented
    }

    /** Largura e altura da foto em pé, sem decodificá-la. */
    fun size(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0) throw IOException(tr(R.string.image_unsupported))
        return if (orientation(file) >= ExifInterface.ORIENTATION_TRANSPOSE) options.outHeight to options.outWidth else options.outWidth to options.outHeight
    }

    fun ratio(file: File): Float = size(file).let { (w, h) -> w / h.toFloat() }

    private fun orientation(file: File): Int = try {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun orient(bmp: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        // Giros de 90° só trocam os pontos de lugar: suavizar não muda nada e demora muito mais.
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, false)
    }

    /** Tamanho da foto de [width] x [height] depois de girar e recortar. */
    fun outputSize(width: Int, height: Int, geometry: Geometry): Pair<Int, Int> {
        val (w, h) = geometry.base(width, height)
        val turned = geometry.quarterTurns % 2 != 0
        return max(1, (geometry.crop.width * if (turned) h else w).roundToInt()) to max(1, (geometry.crop.height * if (turned) w else h).roundToInt())
    }

    /** Leva um ponto da foto original (em pixels) ao ponto correspondente depois da geometria. */
    fun matrix(width: Int, height: Int, geometry: Geometry): Matrix {
        val (flatW, flatH) = geometry.base(width, height)
        val turned = geometry.quarterTurns % 2 != 0
        val w = if (turned) flatH else flatW
        val h = if (turned) flatW else flatH
        val angle = Math.toRadians(geometry.straighten.toDouble())
        val ratio = max(w / h.toFloat(), h / w.toFloat())
        val zoom = (cos(angle) + abs(sin(angle)) * ratio).toFloat()
        return Matrix().apply {
            // Primeiro a folha: os quatro cantos dela viram os de um retângulo.
            geometry.sheet?.let { s ->
                val from = FloatArray(8) { i -> s[i] * if (i % 2 == 0) width else height }
                setPolyToPoly(from, 0, floatArrayOf(0f, 0f, flatW.toFloat(), 0f, flatW.toFloat(), flatH.toFloat(), 0f, flatH.toFloat()), 0, 4)
            }
            postTranslate(-flatW / 2f, -flatH / 2f)
            postRotate(90f * geometry.quarterTurns)
            if (geometry.flip) postScale(-1f, 1f)
            postRotate(geometry.straighten)
            postScale(zoom, zoom)
            postTranslate(w / 2f - geometry.crop.left * w, h / 2f - geometry.crop.top * h)
        }
    }

    /** Gira, espelha, endireita (ampliando o suficiente para não sobrar canto vazio) e recorta. */
    fun transform(bmp: Bitmap, geometry: Geometry): Bitmap {
        if (geometry == Geometry()) return bmp
        val (w, h) = outputSize(bmp.width, bmp.height, geometry)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bmp, matrix(bmp.width, bmp.height, geometry), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun uncropped(geometry: Geometry) = geometry.copy(crop = Crop.FULL)

    /** [photo] reduzida a [w] x [h], pela metade de cada vez: de uma vez só, os riscos finos sumiriam ou viriam serrilhados. */
    fun smaller(photo: Bitmap, w: Int, h: Int): Bitmap {
        var now = photo
        while (now.width >= 2 * w && now.height >= 2 * h) now = Bitmap.createScaledBitmap(now, now.width / 2, now.height / 2, true)
        return if (now.width == w && now.height == h) now else Bitmap.createScaledBitmap(now, w, h, true)
    }

    /** A foto inteira espremida num quadrado de [side] pontos, sem serrilhado: é como as IAs a veem. */
    fun square(photo: Bitmap, side: Int): Bitmap {
        val soft = if (minOf(photo.width, photo.height) >= 2 * side) Bitmap.createScaledBitmap(photo, photo.width / 2, photo.height / 2, true) else photo
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(soft, null, Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
    }

    fun pixels(bmp: Bitmap): IntArray =
        IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
}
