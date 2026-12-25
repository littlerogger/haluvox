package com.littlerogger.lensphoto

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import com.littlerogger.lensphoto.data.Darkroom
import com.littlerogger.lensphoto.data.Exporter
import com.littlerogger.lensphoto.data.Gallery
import com.littlerogger.lensphoto.data.Guide
import com.littlerogger.lensphoto.data.Library
import com.littlerogger.lensphoto.data.Projects
import com.littlerogger.lensphoto.data.Settings
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.render.GlRenderer
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.ThumbLab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

/** Peças únicas do app, divididas pelas telas. */
class Haluvox : Application() {
    val renderer by lazy { GlRenderer() }
    val library by lazy { Library(this) }
    val darkroom by lazy { Darkroom(this, renderer, library) }
    val exporter by lazy { Exporter(this, darkroom) }
    val projects by lazy { Projects(this) }
    val settings by lazy { Settings(this) }
    val gallery by lazy { Gallery(this) }
    val guide by lazy { Guide.load(this, library.catalog) }

    /** Exemplos do guia, com a última foto editada ou, sem nenhuma, uma foto que vem no app. */
    val guideThumbs by lazy { ThumbLab(renderer, library) }
    val guideLarge by lazy { ThumbLab(renderer, library, side = 900, square = false) }

    suspend fun prepareGuide() {
        val last = projects.list.value.firstOrNull()
        val photo = withContext(Dispatchers.IO) {
            try {
                last?.let { Photos.decode(projects.photo(it.id), 900) } ?: assets.open("sample.webp").use(BitmapFactory::decodeStream)
            } catch (e: IOException) {
                Log.w("Haluvox", "guia", e)
                assets.open("sample.webp").use(BitmapFactory::decodeStream)
            }
        } ?: return
        guideThumbs.show(photo)
        guideLarge.show(photo)
    }

    /** Guarda a edição de um negativo e refaz a miniatura dele. */
    suspend fun keep(id: String, edit: EditState, draft: Boolean, output: Uri? = null) {
        val thumb = try {
            withContext(Dispatchers.Default) { darkroom.develop(projects.photo(id), edit, 640) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Haluvox", "miniatura", e)
            null
        }
        projects.save(id, edit, library.nameOf(edit.look, edit.style), draft, output, thumb)
    }

    private val notes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Avisos curtos, mostrados em qualquer tela. */
    val messages: SharedFlow<String> = notes

    fun say(text: String) { notes.tryEmit(text) }

    /** Registra a falha e devolve o que dizer à pessoa. */
    fun explain(e: Exception, fallback: String): String {
        Log.e("Haluvox", fallback, e)
        return when (e) {
            is FileNotFoundException -> "Arquivo não encontrado"
            is SecurityException -> "Sem permissão para acessar este arquivo"
            is IOException -> if ((e.cause as? ErrnoException)?.errno == OsConstants.ENOSPC) "Falta espaço no celular" else e.message ?: fallback
            is IllegalArgumentException -> e.message ?: fallback
            else -> fallback
        }
    }
}
