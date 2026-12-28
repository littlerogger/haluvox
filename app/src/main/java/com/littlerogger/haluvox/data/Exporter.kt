package com.littlerogger.haluvox.data

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.render.Frames
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.shrinkTo
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Aplica a edição na foto original em alta resolução e entrega o arquivo na galeria ou para compartilhar. */
class Exporter(private val context: Context, private val darkroom: Darkroom) {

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

    /** Uma exportação por vez: elas dividem a pasta temporária e a memória de uma foto inteira. */
    private val turn = Mutex()

    /** Largura e altura do arquivo final, sem decodificar a foto. */
    suspend fun plannedSize(photo: File, edit: EditState, options: ExportOptions): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val (w0, h0) = Photos.size(photo)
        // O que é aumentado é o que sobra do corte, e isso já cabe: quem limita é só o tamanho com que a foto é aberta.
        val fit = minOf(1f, maxSide / maxOf(w0, h0).toFloat()) * options.enlarge
        val (w1, h1) = edit.geometry.base(w0, h0)
        val turned = edit.geometry.quarterTurns % 2 != 0
        val w = (if (turned) h1 else w1) * fit * edit.geometry.crop.width
        val h = (if (turned) w1 else h1) * fit * edit.geometry.crop.height
        val (fw, fh) = Frames.size(w.roundToInt(), h.roundToInt(), edit.look.frame)
        val shrink = minOf(1f, options.resolution.limit / maxOf(fw, fh).toFloat())
        (fw * shrink).roundToInt() to (fh * shrink).roundToInt()
    }

    /** Até quantas vezes vale a pena aumentar esta foto: 1 se ela já é grande ou se o aparelho não aguentaria o resultado. */
    suspend fun roomToGrow(photo: File, edit: EditState): Int = withContext(Dispatchers.IO) {
        val (w, h) = Photos.size(photo)
        val (fw, fh) = Photos.outputSize(w, h, edit.geometry)
        val side = maxOf(fw, fh)
        if (side > SMALL) 1 else if (side * 4 <= maxSide) 4 else if (side * 2 <= maxSide) 2 else 1
    }

    private suspend fun develop(photo: File, edit: EditState, options: ExportOptions, onProgress: (Float) -> Unit): Bitmap {
        var limit = neededSide(withContext(Dispatchers.IO) { Photos.size(photo) }, edit.geometry, options.resolution.limit).coerceAtMost(maxSide)
        while (true) {
            try {
                return darkroom.develop(photo, edit, limit, options.enlarge, onProgress).shrinkTo(options.resolution.limit)
            } catch (e: OutOfMemoryError) {
                if (limit <= 2000) throw IOException(tr(R.string.low_memory), e)
                limit /= 2
            }
        }
    }

    private suspend fun export(photo: File, edit: EditState, options: ExportOptions, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val bitmap = develop(photo, edit, options, onProgress)
        val file = write(bitmap, options)
        bitmap.recycle()
        onProgress(0.93f)
        if (options.exif) copyExif(photo, file)
        file
    }

    private fun temp(extension: String): File {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        // Quem recebeu uma foto compartilhada pode demorar a abri-la: só saem as antigas.
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { it.name.startsWith(PREFIX) && now - it.lastModified() !in 0..KEPT }?.forEach { it.delete() }
        return File(dir, stamp(extension))
    }

    private fun stamp(extension: String) = PREFIX + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")) + "." + extension

    private fun write(bitmap: Bitmap, options: ExportOptions): File {
        val out = temp(options.format.extension)
        out.outputStream().use {
            if (!bitmap.compress(options.format.codec(), options.quality, it)) throw IOException(tr(R.string.image_unwritten))
        }
        return out
    }

    suspend fun saveToGallery(photo: File, edit: EditState, options: ExportOptions = ExportOptions(), onProgress: (Float) -> Unit = {}): Uri = turn.withLock {
        moved(export(photo, edit, options, onProgress), options.format.mime).also { onProgress(1f) }
    }

    /** Espera a exportação em curso, se houver. */
    suspend fun settle() = turn.withLock { }

    /** Uma imagem já montada (ex.: colagem). [dpi] diz às impressoras em que tamanho ela deve sair no papel. */
    suspend fun saveToGallery(bitmap: Bitmap, options: ExportOptions = ExportOptions(), dpi: Int? = null): Uri =
        turn.withLock { withContext(Dispatchers.IO) { moved(write(bitmap, options).sized(dpi), options.format.mime) } }

    suspend fun saveMovie(photo: File, edit: EditState, motion: Motion, onProgress: (Float) -> Unit): Uri = turn.withLock {
        val file = withContext(Dispatchers.IO) { temp("mp4") }
        try { darkroom.movie(photo, edit, motion, file, onProgress) } catch (e: Exception) { file.delete(); throw e }
        moved(file, "video/mp4")
    }

    /** Um vídeo montado por [make]: vai para a galeria ou, com [share], fica pronto para outro app. */
    suspend fun movie(share: Boolean, make: suspend (File) -> Unit): Uri = turn.withLock {
        val file = withContext(Dispatchers.IO) { temp("mp4") }
        try { make(file) } catch (e: Exception) { file.delete(); throw e }
        if (share) provide(file) else moved(file, "video/mp4")
    }

    /** Leva o arquivo temporário para a galeria; aqui não sobra cópia. */
    private suspend fun moved(file: File, mime: String): Uri = try { store(file, mime) } finally { file.delete() }

    /** Vídeo gravado pela câmera. */
    suspend fun saveMovie(file: File): Uri = store(file, "video/mp4", stamp("mp4"))

    private suspend fun store(file: File, mime: String, name: String = file.name): Uri = withContext(Dispatchers.IO) {
        val movie = mime.startsWith("video")
        val folder = if (movie) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$ALBUM")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val table = if (movie) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(table, values) ?: throw IOException(tr(R.string.gallery_unavailable))
            try {
                (resolver.openOutputStream(uri) ?: throw IOException(tr(R.string.gallery_unavailable))).use { out -> file.inputStream().use { it.copyTo(out) } }
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(folder), ALBUM).apply { mkdirs() }
            val target = file.copyTo(File(dir, name), overwrite = true)
            suspendCancellableCoroutine { cont ->
                MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime)) { _, uri -> cont.resume(uri ?: provide(target)) } // nem todo aparelho responde com um endereço
            }
        }
    }

    suspend fun shareable(photo: File, edit: EditState, options: ExportOptions = ExportOptions(), onProgress: (Float) -> Unit = {}): Uri =
        turn.withLock { provide(export(photo, edit, options, onProgress)) }

    suspend fun shareable(bitmap: Bitmap, options: ExportOptions = ExportOptions(), dpi: Int? = null): Uri =
        turn.withLock { withContext(Dispatchers.IO) { provide(write(bitmap, options).sized(dpi)) } }

    private fun File.sized(dpi: Int?): File = apply {
        if (dpi != null) ExifInterface(path).run {
            setAttribute(ExifInterface.TAG_X_RESOLUTION, "$dpi/1")
            setAttribute(ExifInterface.TAG_Y_RESOLUTION, "$dpi/1")
            setAttribute(ExifInterface.TAG_RESOLUTION_UNIT, "2") // polegadas
            saveAttributes()
        }
    }

    private fun provide(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** Copia data e câmera. A localização fica de fora de propósito, por privacidade. */
    private fun copyExif(from: File, to: File) {
        try {
            val source = ExifInterface(from.path)
            val target = ExifInterface(to.path)
            for (tag in TAGS) source.getAttribute(tag)?.let { target.setAttribute(tag, it) }
            target.setAttribute(ExifInterface.TAG_SOFTWARE, "Haluvox")
            target.saveAttributes()
        } catch (_: IOException) {
            // Metadados são opcionais; a foto já está salva.
        }
    }

    companion object {
        const val ALBUM = "Haluvox"
        private const val SMALL = 2000
        private const val PREFIX = "Haluvox_"
        /** Por quanto tempo uma foto compartilhada continua disponível. */
        private const val KEPT = 60 * 60 * 1000L

        /** Lado maior com que a foto de tamanho [size] precisa ser aberta para o corte sair com [wanted] pixels no lado maior dele. */
        internal fun neededSide(size: Pair<Int, Int>, geometry: Geometry, wanted: Int): Int {
            val (w0, h0) = size
            val (w, h) = geometry.base(w0, h0)
            val turned = geometry.quarterTurns % 2 != 0
            val kept = maxOf((if (turned) h else w) * geometry.crop.width, (if (turned) w else h) * geometry.crop.height)
            return ceil(wanted.toDouble() * maxOf(w0, h0) / kept).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
        }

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
        } ?: day(photo.lastModified())

        /** A mesma data, para uma foto que ainda está na galeria. */
        fun photoDate(context: Context, uri: Uri): LocalDate = try {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) }
                ?.let { LocalDate.parse(it.take(10), DateTimeFormatter.ofPattern("yyyy:MM:dd")) }
        } catch (_: Exception) {
            null
        } ?: day(taken(context, uri) ?: 0)

        private fun day(millis: Long) = if (millis <= 0) LocalDate.now() else Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

        /** Quando a foto foi feita ou recebida, segundo quem a entregou. */
        internal fun taken(context: Context, uri: Uri): Long? = try {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                fun read(column: String, unit: Long) = c.getColumnIndex(column).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) * unit }?.takeIf { it > 0 }
                if (c.moveToFirst()) read("datetaken", 1) ?: read(DocumentsContract.Document.COLUMN_LAST_MODIFIED, 1) ?: read(MediaStore.MediaColumns.DATE_MODIFIED, 1000) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
