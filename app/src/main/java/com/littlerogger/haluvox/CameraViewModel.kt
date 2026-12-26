package com.littlerogger.haluvox

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Scene
import com.littlerogger.haluvox.render.LiveRenderer
import com.littlerogger.haluvox.render.MovieWriter
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.render.shrinkTo
import com.littlerogger.haluvox.smart.PhotoStats
import com.littlerogger.haluvox.smart.Recommender
import com.littlerogger.haluvox.smart.SceneDetector
import com.littlerogger.haluvox.smart.Suggestion
import com.littlerogger.haluvox.ui.kit.Turn
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Proporção da foto na câmera, sempre lado maior / lado menor. */
enum class ShotRatio(val label: String, val value: Float) {
    FOUR_THREE("4:3", 4 / 3f), THREE_TWO("3:2", 3 / 2f), WIDE("16:9", 16 / 9f), SQUARE("1:1", 1f);

    fun crop(photoRatio: Float) = Crop.centered(if (photoRatio < 1) 1 / value else value, photoRatio)
}

/** Última captura: uma foto (com o negativo guardado em [project]) ou um vídeo. */
data class Shot(val project: String?, val movie: Uri?, val thumb: Bitmap?)

data class CameraUi(
    val style: Look = Look(),
    /** O acaso da próxima foto: o que aparece ao vivo é o que sai. */
    val chance: Chance = Chance.random(),
    val ratio: ShotRatio = ShotRatio.FOUR_THREE,
    /** Moldura e data da receita também entram na foto. */
    val extras: Boolean = true,
    val lastShot: Shot? = null,
    val developing: Int = 0,
    val suggestions: List<Suggestion> = emptyList(),
    val scenes: List<Scene> = emptyList(),
    val analyzing: Boolean = false,
)

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val core = app as Haluvox
    private val library = core.library
    private val detector = SceneDetector()
    private val recommender by lazy { Recommender(library.catalog) }
    private val folder = File(app.cacheDir, "shots")
    val ui = MutableStateFlow(CameraUi(style = library.cameraStyle))
    val thumbs = ThumbLab(core.renderer, library)

    fun style(style: Look) {
        ui.update { it.copy(style = style) }
        library.cameraStyle = style
    }

    /** Filme e vidro são escolhas separadas: trocar de filme preto e branco mantém o vidro na lente. */
    fun pick(look: Look) {
        val glass = ui.value.style.glass
        style(if (look.glass == Glass.NONE && library.filmOf(look.lut)?.mono == true) look.copy(glass = glass) else look)
    }

    private val cameraLooks by lazy { Cameras.all.map { it.look(library.catalog) } }

    /** Obturador entre câmeras, luz entre filmes, para o lado em que o novo está; nada quando só o vidro muda. */
    fun turn(old: Look, new: Look): Turn {
        fun camera(l: Look) = cameraLooks.indexOf(l.copy(glass = Glass.NONE))
        fun film(l: Look) = library.filmOf(l.lut)?.let { f -> library.catalog.films.indexOf(f).let { if (it < 0) library.catalog.films.size else it } } ?: -1
        val (from, to) = camera(old) to camera(new)
        return when {
            old.copy(glass = new.glass) == new -> Turn.NONE
            from != to -> Turn.SHUTTER
            else -> if (film(new) >= film(old)) Turn.FORWARD else Turn.BACK
        }
    }

    fun change(block: (CameraUi) -> CameraUi) = ui.update(block)

    suspend fun stock(look: Look): Stock = withContext(Dispatchers.IO) { library.stock(look) }

    /** Reconhece a cena à frente e sugere filmes; o primeiro já é aplicado. */
    fun suggest(frame: Bitmap) {
        if (ui.value.analyzing) return
        ui.update { it.copy(analyzing = true) }
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val stats = PhotoStats.of(Photos.pixels(frame.shrinkTo(128)))
                val found = detector.detect(frame)
                val suggestions = recommender.suggest(stats, found)
                ui.update { it.copy(suggestions = suggestions, scenes = (stats.scenes().keys + found.keys).toList()) }
                suggestions.firstOrNull { library.catalog.byId(it.id) != null }?.let { style(it.look) }
            } finally {
                ui.update { it.copy(analyzing = false) }
            }
        }
    }

    fun newFile(extension: String): File = File(folder.apply { mkdirs() }, "shot_${System.currentTimeMillis()}.$extension")

    /**
     * Guarda o negativo, revela e salva na galeria, sem travar a câmera: dá para continuar fotografando. O negativo vem
     * primeiro: se algo falhar depois, a foto está no início do app como rascunho.
     */
    fun develop(raw: File, taken: CameraUi) = background("Não foi possível revelar a foto") {
        val style = if (taken.extras) taken.style else taken.style.copy(frame = FrameStyle.NONE, dateStamp = false)
        val crop = withContext(Dispatchers.IO) { taken.ratio.crop(Photos.ratio(raw)) }
        val edit = EditState(style, Geometry(crop = crop), library.recipeOf(style), chance = taken.chance)
        val project = core.projects.take(raw)
        core.note(project, edit, draft = true)
        try {
            core.deliver(project, edit, core.exporter.saveToGallery(core.projects.photo(project), edit, core.settings.state.value.export))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            core.say(core.explain(e, "Não foi possível salvar na galeria") + ". A foto ficou no início do app, como rascunho.")
            core.picture(project, edit)
        }
        val thumb = core.projects.list.value.find { it.id == project }?.let { core.projects.thumb(it) }
        ui.update { it.copy(lastShot = Shot(project, null, thumb)) }
    }

    /** Para de gravar, fecha o arquivo do vídeo e o entrega à galeria. [live] é a câmera, se ela ainda desenha nele. */
    fun finish(movie: MovieWriter, live: LiveRenderer? = null) = background("O vídeo não pôde ser salvo") {
        val cover = live?.snapshot()
        val file = withContext(Dispatchers.IO) { live?.unrecord(movie.surface); movie.finish() }
        val uri = core.exporter.saveMovie(file)
        file.delete()
        ui.update { it.copy(lastShot = Shot(null, uri, cover)) }
        core.say("Vídeo salvo em Movies/Haluvox")
    }

    /** A tela fechou antes de a gravação começar para valer: solta o microfone e joga fora o arquivo. */
    fun discard(movie: MovieWriter, live: LiveRenderer) {
        core.finish("Não foi possível fechar a gravação") {
            withContext(Dispatchers.IO) {
                live.unrecord(movie.surface)
                try { movie.finish().delete() } catch (_: IOException) { } // sem nenhum quadro, não há o que guardar
            }
        }
    }

    private fun background(failure: String, block: suspend () -> Unit) {
        ui.update { it.copy(developing = it.developing + 1) }
        core.finish(failure) { try { block() } finally { ui.update { it.copy(developing = it.developing - 1) } } }
    }

    fun say(text: String) = core.say(text)
    fun report(e: Exception, text: String) = core.say(text).also { core.explain(e, text) }
}
