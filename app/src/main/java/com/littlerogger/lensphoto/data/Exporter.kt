package com.littlerogger.lensphoto.data

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.littlerogger.lensphoto.lut.Lut
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.render.Frames
import com.littlerogger.lensphoto.render.GlRenderer
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class Exporter(private val context: Context, private val renderer: GlRenderer) {

    /** Limite do lado maior conforme a memória do aparelho; a edição usa até três cópias da foto ao mesmo tempo. */
    private val maxSide: Int by lazy {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        when {
            info.totalMem > 5_500_000_000 -> 8192
            info.totalMem > 2_800_000_000 -> 6000
            else -> 4096
        }
    }

    /** Aplica a edição na foto original em alta resolução e grava um JPEG temporário. */
    private suspend fun export(photo: File, edit: EditState, lut: Lut?): File = withContext(Dispatchers.IO) {
        var limit = maxSide
        while (true) {
            try {
                return@withContext exportAt(photo, edit, lut, limit)
            } catch (e: OutOfMemoryError) {
                if (limit <= 2000) throw IOException("Memória insuficiente para salvar esta foto", e)
                limit /= 2
            }
        }
        @Suppress("UNREACHABLE_CODE") error("inalcançável")
    }

    private suspend fun exportAt(photo: File, edit: EditState, lut: Lut?, limit: Int): File {
        val original = Photos.decode(photo, limit)
        val base = Photos.transform(original, edit.geometry)
        if (base !== original) original.recycle()
        val source = Source(base)
        val rendered = try {
            renderer.render(source, edit.look, lut)
        } finally {
            renderer.release(source)
        }
        base.recycle()
        val framed = Frames.apply(rendered, edit.look, photoDate(photo))
        if (framed !== rendered) rendered.recycle()
        val name = "LensPhoto_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"))
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.filter { it.name.startsWith("LensPhoto_") }?.forEach { it.delete() }
        val out = File(dir, "$name.jpg")
        out.outputStream().use {
            if (!framed.compress(Bitmap.CompressFormat.JPEG, 95, it)) throw IOException("Falha ao gravar o JPEG")
        }
        framed.recycle()
        copyExif(photo, out)
        return out
    }

    /** Uma exportação por vez: elas dividem a pasta temporária e a memória de uma foto inteira. */
    private val turn = Mutex()

    suspend fun saveToGallery(photo: File, edit: EditState, lut: Lut?): Uri = turn.withLock { store(photo, edit, lut) }

    private suspend fun store(photo: File, edit: EditState, lut: Lut?): Uri = withContext(Dispatchers.IO) {
        val file = export(photo, edit, lut)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LensPhoto")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Galeria indisponível")
            try {
                (resolver.openOutputStream(uri) ?: throw IOException("Galeria indisponível")).use { out -> file.inputStream().use { it.copyTo(out) } }
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LensPhoto").apply { mkdirs() }
            val target = file.copyTo(File(dir, file.name), overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf("image/jpeg"), null)
            Uri.fromFile(target)
        }
    }

    suspend fun shareable(photo: File, edit: EditState, lut: Lut?): Uri = turn.withLock {
        FileProvider.getUriForFile(context, "${context.packageName}.files", export(photo, edit, lut))
    }

    /** Copia data e câmera. A localização fica de fora de propósito, por privacidade. */
    private fun copyExif(from: File, to: File) {
        try {
            val source = ExifInterface(from.path)
            val target = ExifInterface(to.path)
            for (tag in TAGS) source.getAttribute(tag)?.let { target.setAttribute(tag, it) }
            target.setAttribute(ExifInterface.TAG_SOFTWARE, "LensPhoto")
            target.saveAttributes()
        } catch (_: IOException) {
            // Metadados são opcionais; a foto já está salva.
        }
    }

    companion object {
        private val TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
        )

        /** Data em que a foto foi tirada; hoje, se o arquivo não disser. */
        fun photoDate(photo: File): LocalDate = try {
            ExifInterface(photo.path).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?.let { LocalDate.parse(it.take(10), DateTimeFormatter.ofPattern("yyyy:MM:dd")) }
        } catch (_: Exception) {
            null
        } ?: LocalDate.now()
    }
}
