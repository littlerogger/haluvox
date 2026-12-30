package com.littlerogger.haluvox

import android.app.Application
import android.content.res.Configuration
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
import com.littlerogger.haluvox.data.PaintBox
import com.littlerogger.haluvox.data.Projects
import com.littlerogger.haluvox.data.Settings
import com.littlerogger.haluvox.data.Updates
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.GlRenderer
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.smart.Engine
import com.littlerogger.haluvox.smart.Eraser
import com.littlerogger.haluvox.smart.Painter
import com.littlerogger.haluvox.smart.Rangefinder
import com.littlerogger.haluvox.smart.Restorer
import com.littlerogger.haluvox.smart.Taste
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Locale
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
    override fun onCreate() {
        super.onCreate()
        Words.open(this)
    }

    /** O idioma do celular mudou com o app aberto. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Words.open(this)
    }

    val renderer by lazy { GlRenderer() }
    val library by lazy { Library(this) }
    val engine by lazy { Engine(this) }
    val eraser by lazy { Eraser(this, engine) }
    val restorer by lazy { Restorer(this, engine, eraser) }
    val painter by lazy { Painter(this, engine) }
    val rangefinder by lazy { Rangefinder(this, engine) }
    val paintBox by lazy { PaintBox(this) }
    val darkroom by lazy { Darkroom(this, renderer, library, engine, eraser, restorer, painter, rangefinder) }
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

    fun packNegatives(to: Uri) = envelopeTask(tr(R.string.pack_failed)) {
        val count = envelope.pack(to) { envelopeProgress.value = it }
        say(many(R.plurals.packed, count))
    }

    fun unpackNegatives(from: Uri) = envelopeTask(tr(R.string.unpack_failed)) {
        val r = envelope.unpack(from) { envelopeProgress.value = it }
        val came = many(R.plurals.came_back, r.added)
        say(if (r.known == 0) came else if (r.added == 0) tr(R.string.all_known) else tr(R.string.came_and_known, came, r.known))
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

    /** O guia no idioma do app; relido só quando ele muda. */
    val guide: Guide get() = guideRead?.takeIf { it.first == Words.locale }?.second ?: Guide.load(library.catalog).also { guideRead = Words.locale to it }
    private var guideRead: Pair<Locale, Guide>? = null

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

    /** O gosto da pessoa, se ela deixa o app aprender. */
    val taste: Taste get() = if (settings.state.value.taste) library.taste else Taste()

    /** Uma foto, um vídeo ou uma leva deles foi salvo com [look]: só o que chega ao fim diz do que a pessoa gosta. */
    fun learn(look: Look, style: Look = look) { if (settings.state.value.taste) library.learn(look, style) }

    private fun nameOf(edit: EditState) = library.nameOf(edit.look, edit.style, Words::stored)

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
            is FileNotFoundException -> tr(R.string.file_missing)
            is SecurityException -> tr(R.string.no_permission_file)
            is IOException -> if ((e.cause as? ErrnoException)?.errno == OsConstants.ENOSPC) tr(R.string.phone_full) else e.message ?: fallback
            is IllegalArgumentException -> e.message ?: fallback
            else -> fallback
        }
    }
}
