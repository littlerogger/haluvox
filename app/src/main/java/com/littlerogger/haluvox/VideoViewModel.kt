package com.littlerogger.haluvox

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.littlerogger.haluvox.data.LibraryState
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.shrinkTo
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.Clip
import com.littlerogger.haluvox.render.OpticalPrinter
import com.littlerogger.haluvox.render.Rhythm
import com.littlerogger.haluvox.render.Sound
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.smart.PhotoStats
import com.littlerogger.haluvox.smart.Recommender
import com.littlerogger.haluvox.smart.SceneDetector
import com.littlerogger.haluvox.smart.Suggestion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** O pedaço escolhido do vídeo, em milissegundos. */
data class Cut(val start: Long, val end: Long) {
    val length get() = end - start

    /** Leva o começo para [to], sem encostar no fim nem passar do máximo. */
    fun startAt(to: Long) = to.coerceIn((end - LONGEST).coerceAtLeast(0), (end - SHORTEST).coerceAtLeast(0)).let { copy(start = it) }
    fun endAt(to: Long, total: Long) = to.coerceIn((start + SHORTEST).coerceAtMost(total), (start + LONGEST).coerceAtMost(total)).let { copy(end = it) }

    /** O mesmo tamanho, em outro lugar do vídeo. */
    fun moved(to: Long, total: Long) = to.coerceIn(0, (total - length).coerceAtLeast(0)).let { Cut(it, it + length) }

    companion object {
        const val SHORTEST = 500L
        const val LONGEST = 3 * 60_000L
        /** O pedaço que já vem escolhido: um vídeo longo raramente interessa inteiro. */
        fun first(total: Long) = Cut(0, total.coerceAtMost(30_000))
    }
}

data class VideoUi(
    val clip: Clip? = null,
    val opening: Boolean = false,
    /** Quadros da linha do tempo, na ordem; os que faltam ainda estão sendo lidos. */
    val strip: List<Bitmap> = emptyList(),
    val cut: Cut = Cut(0, 0),
    val style: Look = Look(),
    val rhythm: Rhythm = Rhythm.FILMED,
    val sound: Boolean = true,
    /** Lado maior do vídeo pronto. */
    val side: Int = 1920,
    val chance: Chance = Chance(),
    val suggestions: List<Suggestion> = emptyList(),
    val running: Boolean = false,
    val progress: Float = 0f,
    val done: Uri? = null,
    val error: String? = null,
)

/** Um vídeo da galeria passado para filme. */
class VideoViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val core = app as Haluvox
    private val printer = OpticalPrinter(app)
    private val detector by lazy { SceneDetector() }
    private val recommender by lazy { Recommender(core.library.catalog) }
    val catalog: FilmCatalog get() = core.library.catalog
    val library: StateFlow<LibraryState> = core.library.state
    val thumbs = ThumbLab(core.renderer, core.library)
    val ui = MutableStateFlow(VideoUi())
    private var reading: Job? = null
    private var printing: Job? = null

    init {
        // O sistema fechou o app em segundo plano: tenta voltar ao mesmo vídeo.
        saved.get<String>("video")?.let { open(Uri.parse(it)) }
    }

    fun open(uri: Uri) {
        close()
        saved["video"] = uri.toString()
        ui.value = VideoUi(opening = true, chance = Chance.random())
        reading = viewModelScope.launch {
            try {
                val clip = withContext(Dispatchers.IO) { Clip.open(core, uri) }
                ui.update { it.copy(clip = clip, opening = false, cut = Cut.first(clip.millis), side = if (maxOf(clip.width, clip.height) > 1280) 1920 else 1280) }
                look(clip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                broken(e)
            }
        }
    }

    /** Este aparelho não abre o vídeo: avisa e devolve a tela anterior. */
    fun broken(e: Exception?) {
        core.say(if (e != null) core.explain(e, tr(R.string.video_unreadable)) else tr(R.string.video_unreadable))
        close()
    }

    /** Quadros para a linha do tempo e para as miniaturas dos filmes; sem eles, a edição continua possível. */
    private suspend fun look(clip: Clip) = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(core, clip.uri)
            fun frame(millis: Long, side: Int): Bitmap? {
                val scale = side / maxOf(clip.width, clip.height).toFloat()
                val raw = if (Build.VERSION.SDK_INT >= 27)
                    reader.getScaledFrameAtTime(millis * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (clip.width * scale).toInt().coerceAtLeast(1), (clip.height * scale).toInt().coerceAtLeast(1))
                else reader.getFrameAtTime(millis * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                return raw?.shrinkTo(side)?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
            }
            // Os primeiros instantes costumam ser escuros ou tremidos.
            frame((clip.millis / 4).coerceAtMost(2_000), 640)?.let { scene ->
                thumbs.show(scene)
                val stats = PhotoStats.of(Photos.pixels(scene.shrinkTo(128)))
                ui.update { it.copy(suggestions = recommender.suggest(stats, emptyMap(), taste = core.taste)) }
                for (i in 0 until FRAMES) {
                    ensureActive()
                    val still = frame(clip.millis * (2 * i + 1) / (2 * FRAMES), 160) ?: break
                    ui.update { it.copy(strip = it.strip + still) }
                }
                val found = detector.detect(scene)
                ui.update { it.copy(suggestions = recommender.suggest(stats, found, taste = core.taste)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            core.explain(e, "quadros do vídeo")
        } finally {
            reader.release()
        }
    }

    fun change(block: (VideoUi) -> VideoUi) = ui.update { if (it.running) it else block(it).copy(done = null, error = null) }

    /** Moldura e data são de foto: no vídeo entra só o filme. */
    fun style(style: Look) = change { it.copy(style = style.copy(frame = FrameStyle.NONE, dateStamp = false)) }

    fun filmOf(lut: String?) = core.library.filmOf(lut)

    suspend fun stock(look: Look): Stock = withContext(Dispatchers.IO) { core.library.stock(look) }

    fun save(onReady: ((Uri) -> Unit)? = null) {
        val state = ui.value
        val clip = state.clip ?: return
        if (state.running) return
        ui.update { it.copy(running = true, progress = 0f, done = null, error = null) }
        printing = viewModelScope.launch {
            try {
                val stock = stock(state.style)
                val job = OpticalPrinter.Job(clip, state.cut.start, state.cut.end, state.style, state.chance, state.rhythm, state.sound, state.side)
                val uri = core.exporter.movie(share = onReady != null) { file -> printer.print(job, stock, file) { p -> ui.update { it.copy(progress = p) } } }
                core.learn(state.style)
                ui.update { it.copy(done = uri.takeIf { onReady == null }) }
                if (onReady != null) onReady(uri) else if (state.sound && clip.sound == Sound.UNKNOWN) core.say(tr(R.string.video_mute))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val why = core.explain(e, tr(R.string.video_undeveloped))
                ui.update { it.copy(error = why) }
            } finally {
                ui.update { it.copy(running = false) }
            }
        }
    }

    fun cancel() { printing?.cancel() }

    fun close() {
        reading?.cancel()
        printing?.cancel()
        saved.remove<String>("video")
        ui.value = VideoUi()
        viewModelScope.launch { thumbs.clear() }
    }

    private companion object { const val FRAMES = 9 }
}
