package com.littlerogger.lensphoto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.littlerogger.lensphoto.lut.Stock
import com.littlerogger.lensphoto.model.BackdropMode
import com.littlerogger.lensphoto.model.Chance
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FrameStyle
import com.littlerogger.lensphoto.model.Geometry
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Mark
import com.littlerogger.lensphoto.model.Param
import com.littlerogger.lensphoto.render.Frames
import com.littlerogger.lensphoto.render.GlRenderer
import com.littlerogger.lensphoto.render.Healer
import com.littlerogger.lensphoto.render.LightMap
import com.littlerogger.lensphoto.render.Marks
import com.littlerogger.lensphoto.render.MovieWriter
import com.littlerogger.lensphoto.render.Photos
import com.littlerogger.lensphoto.render.Source
import com.littlerogger.lensphoto.render.Tick
import com.littlerogger.lensphoto.render.shrinkTo
import com.littlerogger.lensphoto.smart.PersonFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** [seconds] é a duração do vídeo. */
enum class Motion(val label: String, val detail: String, val seconds: Int) {
    SUBTLE("Sutil", "Só o grão e a luz respiram. Recomeça sem emenda.", 4),
    HOME_MOVIE("Caseiro", "Poeira, luz vazando e cintilação de projetor. Recomeça sem emenda.", 4),
    TRAY("Bandeja", "A foto surge no papel sob a luz vermelha do laboratório.", 7),
}

/** Da foto original à imagem pronta: apagar, enquadrar, revelar, emoldurar e carimbar, nessa ordem. */
class Darkroom(context: Context, val renderer: GlRenderer, private val library: Library) {
    private val finder = PersonFinder()
    val marks = Marks(context)

    /** Última máscara calculada; achar a pessoa é a parte mais lenta. */
    private var masked: Pair<String, Bitmap?>? = null
    private val masking = Mutex()

    /** Pessoa na foto [photo]; [preview] é a versão de trabalho, já em pé. Null se não houver ninguém. */
    suspend fun person(photo: File, preview: suspend () -> Bitmap): Bitmap? = masking.withLock {
        masked?.let { (path, mask) -> if (path == photo.path) return mask }
        val mask = withContext(Dispatchers.Default) { finder.find(preview()) }
        masked = photo.path to mask
        mask
    }

    /** O mesmo, para uma foto que ainda não é um negativo. */
    suspend fun person(picture: Bitmap): Bitmap? = masking.withLock { withContext(Dispatchers.Default) { finder.find(picture) } }

    /** Moldura, data e carimbos. [chance] decide o número do fotograma e a borda. */
    fun finish(rendered: Bitmap, look: Look, marks: List<Mark>, date: LocalDate, chance: Chance = Chance()): Bitmap {
        val framed = frame(rendered, look, date, chance)
        if (marks.isEmpty()) return framed
        val out = if (framed.isMutable) framed else framed.copy(Bitmap.Config.ARGB_8888, true)
        this.marks.draw(Canvas(out), marks, out.width.toFloat(), out.height.toFloat(), date)
        return out
    }

    fun frame(rendered: Bitmap, look: Look, date: LocalDate, chance: Chance): Bitmap {
        val film = library.filmOf(look.lut)
        // Nas edições de antes do acaso a borda continua como era.
        return if (chance.base == 0 || film == null || film.brand == Film.LAB || film.brand == Film.CUSTOM) Frames.apply(rendered, look, date, chance.base)
        else Frames.apply(rendered, look, date, chance.base, film.fullName.uppercase())
    }

    /** Foto apagada e enquadrada, com a máscara no mesmo enquadramento. */
    private suspend fun prepare(photo: File, edit: EditState, limit: Int, onProgress: (Float) -> Unit): Source {
        var base = Photos.decode(photo, limit)
        onProgress(0.12f)
        val guide = if (edit.erased.isEmpty() && edit.look.backdrop.mode == BackdropMode.NONE) null else Photos.decode(photo, PREVIEW)
        if (guide != null && edit.erased.isNotEmpty()) base = Healer.erase(base, guide, edit.erased).also { if (it !== base) base.recycle() }
        onProgress(0.2f)
        val mask = if (edit.look.backdrop.mode == BackdropMode.NONE) null else person(photo) { guide!! }
        if (guide !== base) guide?.recycle()
        val framed = Photos.transform(base, edit.geometry)
        if (framed !== base) base.recycle()
        return Source(framed, mask?.let { Photos.transform(it, edit.geometry) })
    }

    suspend fun develop(photo: File, edit: EditState, limit: Int, onProgress: (Float) -> Unit = {}): Bitmap {
        val source = prepare(photo, edit, limit, onProgress)
        val rendered = try {
            renderer.render(source, edit.look, library.stock(edit.look), Tick(edit.chance), light(photo, edit)) { onProgress(0.2f + 0.55f * it) }
        } finally {
            renderer.release(source)
        }
        source.bitmap.recycle()
        onProgress(0.75f)
        return finish(rendered, edit.look, edit.marks, Exporter.photoDate(photo), edit.chance).also { if (it !== rendered) rendered.recycle() }
    }

    private fun light(photo: File, edit: EditState): LightMap? {
        if (edit.lights.isEmpty()) return null
        val (w, h) = Photos.size(photo)
        return LightMap.of(edit.lights, w, h, edit.geometry)
    }

    /** A foto pronta surgindo no papel; termina com ela parada para dar tempo de olhar. */
    private suspend fun tray(photo: File, edit: EditState, target: File, onProgress: (Float) -> Unit) {
        val picture = develop(photo, edit, MOVIE_SIDE) { onProgress(it * 0.2f) }
        val (w, h) = MovieWriter.size(picture.width, picture.height, MOVIE_SIDE)
        val writer = MovieWriter(target, w, h, FPS)
        try {
            val count = Motion.TRAY.seconds * FPS
            renderer.tray(writer.surface, w, h, count, FPS, picture, edit.look.frame == FrameStyle.INSTANT) { i ->
                onProgress(0.2f + 0.8f * i / count)
                (i / (count * 0.8f)).coerceAtMost(1f)
            }
        } finally {
            writer.finish()
            picture.recycle()
        }
    }

    /** Vídeo curto da foto com grão, poeira e luz em movimento; o fim emenda no começo. */
    suspend fun movie(photo: File, edit: EditState, motion: Motion, target: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.Default) {
        if (motion == Motion.TRAY) return@withContext tray(photo, edit, target, onProgress)
        val light = light(photo, edit)
        var look = edit.look.with(Param.GRAIN, max(edit.look[Param.GRAIN], 0.3f))
        if (motion == Motion.HOME_MOVIE) look = look.with(Param.DUST, max(look[Param.DUST], 0.45f)).with(Param.LIGHT_LEAK, max(look[Param.LIGHT_LEAK], 0.4f))
        val stock: Stock = library.stock(look)
        val source = prepare(photo, edit, MOVIE_SIDE) {}
        val date = Exporter.photoDate(photo)
        try {
            val sample = Frames.size(source.bitmap.width, source.bitmap.height, look.frame)
            val (w, h) = MovieWriter.size(sample.first, sample.second, MOVIE_SIDE)
            val writer = MovieWriter(target, w, h, FPS)
            val random = Random(11)
            try {
                renderer.film(writer.surface, w, h, FRAMES, FPS) { i ->
                    onProgress(i / FRAMES.toFloat())
                    val a = 2 * PI * i / FRAMES
                    val home = motion == Motion.HOME_MOVIE
                    val flicker = (random.nextFloat() - 0.5f) * if (home) 0.045f else 0.016f
                    val tick = Tick(
                        edit.chance,
                        grain = 100 + i / 2 * 2, dust = if (home) 100 * (1 + i / 3) else 0,
                        driftX = (cos(a) * 0.35).toFloat(), driftY = (sin(a) * 0.35).toFloat(), leak = (0.8 + 0.2 * sin(a * 2)).toFloat(),
                    )
                    val rendered = renderer.render(source, look.with(Param.EXPOSURE, look[Param.EXPOSURE] + flicker), stock, tick, light)
                    finish(rendered, look, edit.marks, date, edit.chance).also { if (it !== rendered) rendered.recycle() }
                }
            } finally {
                writer.finish()
            }
        } finally {
            withContext(NonCancellable) { renderer.release(source) }
            source.bitmap.recycle()
        }
    }

    companion object {
        /** Lado maior da foto na tela de edição; também é a referência para apagar objetos. */
        const val PREVIEW = 1600
        private const val MOVIE_SIDE = 1280
        private const val FPS = 24
        private const val FRAMES = 4 * FPS

        /** Foto inteira na tela de corte: sem moldura e sem recorte. */
        fun uncropped(geometry: Geometry) = Photos.uncropped(geometry)
        fun preview(photo: File): Bitmap = Photos.decode(photo, PREVIEW)
        fun reduced(bitmap: Bitmap, side: Int): Bitmap = bitmap.shrinkTo(side)
    }
}
