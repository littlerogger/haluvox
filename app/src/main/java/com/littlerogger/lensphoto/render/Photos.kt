package com.littlerogger.lensphoto.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import com.littlerogger.lensphoto.model.Crop
import com.littlerogger.lensphoto.model.Geometry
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
        if (options.outWidth <= 0) throw IOException("Formato de imagem não suportado")
        var sample = 1
        while (max(options.outWidth, options.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }) ?: throw IOException("Não foi possível abrir a imagem")
        val fitted = raw.shrinkTo(maxSide)
        if (fitted !== raw) raw.recycle()
        val oriented = orient(fitted, orientation(file))
        if (oriented !== fitted) fitted.recycle()
        return oriented
    }

    /** Largura / altura da foto em pé, sem decodificá-la. */
    fun ratio(file: File): Float {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0) throw IOException("Formato de imagem não suportado")
        val ratio = options.outWidth / options.outHeight.toFloat()
        return if (orientation(file) >= ExifInterface.ORIENTATION_TRANSPOSE) 1 / ratio else ratio
    }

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
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    /** Gira, espelha, endireita (ampliando o suficiente para não sobrar canto vazio) e recorta. */
    fun transform(bmp: Bitmap, geometry: Geometry): Bitmap {
        if (geometry == Geometry()) return bmp
        val turned = geometry.quarterTurns % 2 != 0
        val w = if (turned) bmp.height else bmp.width
        val h = if (turned) bmp.width else bmp.height
        val crop = geometry.crop
        val outW = max(1, (crop.width * w).roundToInt())
        val outH = max(1, (crop.height * h).roundToInt())
        val angle = Math.toRadians(geometry.straighten.toDouble())
        val ratio = max(w / h.toFloat(), h / w.toFloat())
        val zoom = (cos(angle) + abs(sin(angle)) * ratio).toFloat()
        val m = Matrix().apply {
            postTranslate(-bmp.width / 2f, -bmp.height / 2f)
            postRotate(90f * geometry.quarterTurns)
            if (geometry.flip) postScale(-1f, 1f)
            postRotate(geometry.straighten)
            postScale(zoom, zoom)
            postTranslate(w / 2f - crop.left * w, h / 2f - crop.top * h)
        }
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun uncropped(geometry: Geometry) = geometry.copy(crop = Crop.FULL)

    fun pixels(bmp: Bitmap): IntArray =
        IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
}
