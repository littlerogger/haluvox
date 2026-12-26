package com.littlerogger.haluvox

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import com.littlerogger.haluvox.data.Darkroom
import com.littlerogger.haluvox.data.Envelope
import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.data.Gallery
import com.littlerogger.haluvox.data.Guide
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.data.Projects
import com.littlerogger.haluvox.data.Settings
import com.littlerogger.haluvox.data.Updates
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.render.GlRenderer
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.ThumbLab
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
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
    val updates by lazy { Updates(this) }
    /** O que precisa terminar mesmo que a pessoa feche a tela ou saia do app: guardar fotos, vídeos e edições. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val envelope by lazy { Envelope(this, projects, library) }
    private var moving: Job? = null
    private var opened = false

    /** Verdadeiro uma vez por vida do processo: voltar ao app que já estava aberto não repete a abertura. */
    fun firstOpening() = !opened.also { opened = true }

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

    /** Trabalho que não para se a tela fechar. Começa já, então vários pedidos seguidos ficam na ordem. */
    fun finish(failure: String, block: suspend () -> Unit): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            say(explain(e, failure))
        }
    }

    /** Espera terminar o que está sendo guardado: trocar de versão fecha o app. */
    suspend fun settle() {
        scope.coroutineContext.job.children.toList().joinAll()
        exporter.settle()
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

    private fun nameOf(edit: EditState) = library.nameOf(edit.look, edit.style)

    /** Só a edição, sem a miniatura: é rápido e pode ser feito a cada passo. */
    suspend fun note(id: String, edit: EditState, draft: Boolean) = projects.save(id, edit, nameOf(edit), draft)

    /** Guarda a edição de um negativo e depois refaz a miniatura dele, que é a parte demorada. */
    suspend fun keep(id: String, edit: EditState, draft: Boolean) {
        note(id, edit, draft)
        picture(id, edit)
    }

    /** O mesmo, para uma foto que acabou de sair para a galeria em [output]. */
    suspend fun deliver(id: String, edit: EditState, output: Uri) {
        if (projects.deliver(id, edit, nameOf(edit), output)) picture(id, edit)
    }

    suspend fun picture(id: String, edit: EditState) {
        val thumb = try {
            withContext(Dispatchers.Default) { darkroom.develop(projects.photo(id), edit, 640) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Haluvox", "miniatura", e)
            return
        }
        projects.picture(id, edit, thumb)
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
