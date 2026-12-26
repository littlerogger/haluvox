package com.littlerogger.haluvox.data

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class GalleryPhoto(val uri: Uri, val albumId: Long, val album: String, val addedAt: Long, val raw: Boolean) {
    val key: String get() = uri.toString()
}

data class Album(val id: Long, val name: String, val count: Int, val cover: Uri)

/** PARTIAL: a partir do Android 14 a pessoa pode liberar só algumas fotos. */
enum class GalleryAccess { NONE, PARTIAL, FULL }

/** Fotos do aparelho. */
class Gallery(private val context: Context) {
    private val thumbs = object : LruCache<Uri, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.byteCount
    }
    private val loader = Dispatchers.IO.limitedParallelism(4)

    fun access(): GalleryAccess {
        fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT < 33 -> if (has(Manifest.permission.READ_EXTERNAL_STORAGE)) GalleryAccess.FULL else GalleryAccess.NONE
            has(Manifest.permission.READ_MEDIA_IMAGES) -> GalleryAccess.FULL
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> GalleryAccess.PARTIAL
            else -> GalleryAccess.NONE
        }
    }

    suspend fun photos(): List<GalleryPhoto> = withContext(Dispatchers.IO) {
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.MIME_TYPE)
        val order = "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC"
        buildList {
            context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, null, null, order)?.use { c ->
                while (c.moveToNext()) {
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                    add(GalleryPhoto(uri, c.getLong(1), c.getString(2) ?: tr(R.string.other_album), c.getLong(3), c.getString(4).orEmpty().let { "dng" in it || "raw" in it }))
                }
            }
        }
    }

    /** Emite ao começar e sempre que alguma foto é criada, alterada ou apagada. Já está vigiando no primeiro aviso, para nada escapar entre a leitura e a vigia. */
    fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        trySend(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()

    fun cached(uri: Uri): Bitmap? = thumbs.get(uri)

    suspend fun thumb(uri: Uri): Bitmap? = thumbs.get(uri) ?: withContext(loader) {
        attempt {
            if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") context.contentResolver.loadThumbnail(uri, Size(THUMB, THUMB), null)
            else decode(uri, THUMB)
        }?.also { thumbs.put(uri, it) }
    }

    /** Foto para ver em tela cheia; null se o arquivo sumiu ou está corrompido. */
    suspend fun large(uri: Uri): Bitmap? = picture(uri, 2048)

    suspend fun picture(uri: Uri, side: Int): Bitmap? = withContext(Dispatchers.IO) { attempt { decode(uri, side) } }

    /**
     * Apaga as fotos. A partir do Android 11 elas vão para a lixeira do sistema por 30 dias.
     * Se o sistema precisar confirmar com a pessoa, devolve a tela dele; chame de novo depois do "sim".
     */
    suspend fun delete(uris: List<Uri>): IntentSender? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= 30) return@withContext MediaStore.createTrashRequest(resolver, uris, true).intentSender
        for (uri in uris) try {
            resolver.delete(uri, null, null)
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) return@withContext e.userAction.actionIntent.intentSender
            throw e
        }
        null
    }

    private inline fun attempt(load: () -> Bitmap): Bitmap? = try {
        load()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun decode(uri: Uri, side: Int): Bitmap {
        val temp = File.createTempFile("view", null, context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException(tr(R.string.file_unavailable))
            input.use { from -> temp.outputStream().use { from.copyTo(it) } }
            return Photos.decode(temp, side)
        } finally {
            temp.delete()
        }
    }

    companion object {
        private const val THUMB = 320

        fun albums(photos: List<GalleryPhoto>): List<Album> =
            photos.groupBy { it.albumId }.map { (id, list) -> Album(id, list.first().album, list.size, list.first().uri) }.sortedByDescending { it.count }

        val PERMISSIONS: Array<String> = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
