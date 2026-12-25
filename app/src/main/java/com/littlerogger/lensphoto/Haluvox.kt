package com.littlerogger.lensphoto

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import com.littlerogger.lensphoto.data.Darkroom
import com.littlerogger.lensphoto.data.Envelope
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
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Peças únicas do app, divididas pelas telas. */
class Haluvox : Application() {
    val renderer by lazy { GlRenderer() }
    val library by lazy { Library(this) }
    val darkroom by lazy { Darkroom(this, renderer, library) }
    val exporter by lazy { Exporter(this, darkroom) }
    val projects by lazy { Projects(this) }
    val settings by lazy { Settings(this) }
    val gallery by lazy { Gallery(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val envelope by lazy { Envelope(this, projects, library) }
    private var moving: Job? = null

    /** Andamento do envelope de negativos (0 a 1); null quando não há nenhum em curso. Continua se a pessoa sair da tela. */
    val envelopeProgress = MutableStateFlow<Float?>(null)

    fun packNegatives(to: Uri) = envelopeTask("Não foi possível guardar os negativos") {
        val count = envelope.pack(to) { envelopeProgress.value = it }
        say(if (count == 1) "1 negativo guardado no envelope" else "$count negativos guardados no envelope")
    }

    fun unpackNegatives(from: Uri) = envelopeTask("Não foi possível abrir o envelope") {
        val r = envelope.unpack(from) { envelopeProgress.value = it }
        val came = if (r.added == 1) "1 negativo voltou" else "${r.added} negativos voltaram"
        say(if (r.known == 0) came else if (r.added == 0) "Todos os negativos já estavam aqui" else "$came, ${r.known} já estavam aqui")
    }

    fun stopEnvelope() { moving?.cancel() }

    private fun envelopeTask(failure: String, block: suspend () -> Unit) {
        if (moving?.isActive == true) return
        envelopeProgress.value = 0f
        moving = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(explain(e, failure))
            } finally {
                envelopeProgress.value = null
            }
        }
    }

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
