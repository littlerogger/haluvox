package com.littlerogger.haluvox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Lens
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Mark
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.render.Frames
import com.littlerogger.haluvox.render.GlRenderer
import com.littlerogger.haluvox.render.LightMap
import com.littlerogger.haluvox.render.Marks
import com.littlerogger.haluvox.render.MovieWriter
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Source
import com.littlerogger.haluvox.render.Tick
import com.littlerogger.haluvox.render.shrinkTo
import com.littlerogger.haluvox.smart.Engine
import com.littlerogger.haluvox.smart.Enlarger
import com.littlerogger.haluvox.smart.Eraser
import com.littlerogger.haluvox.smart.Painter
import com.littlerogger.haluvox.smart.Rangefinder
import com.littlerogger.haluvox.smart.Restorer
import com.littlerogger.haluvox.smart.People
import com.littlerogger.haluvox.smart.PersonFinder
import com.littlerogger.haluvox.tr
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
enum class Motion(private val word: Int, private val about: Int, val seconds: Int) {
    SUBTLE(R.string.motion_subtle, R.string.motion_subtle_about, 4),
    HOME_MOVIE(R.string.motion_home, R.string.motion_home_about, 4),
    TRAY(R.string.motion_tray, R.string.motion_tray_about, 7);

    val label get() = tr(word)
    val detail get() = tr(about)
}

/** Da foto original à imagem pronta: restaurar, apagar, enquadrar, revelar, emoldurar e carimbar, nessa ordem. */
class Darkroom(context: Context, val renderer: GlRenderer, private val library: Library, private val engine: Engine = Engine(context), private val eraser: Eraser = Eraser(context, engine), private val restorer: Restorer = Restorer(context, engine, eraser), private val painter: Painter = Painter(context, engine), private val rangefinder: Rangefinder = Rangefinder(context, engine)) {
    private val enlarger = Enlarger(engine)
    private val finder = PersonFinder()
    val marks = Marks(context)

    /** Últimas máscaras calculadas; achar a pessoa é a parte mais lenta. */
    private var masked: Pair<String, People>? = null
    private val masking = Mutex()

    /** Quem está na foto [photo]; [preview] é a versão de trabalho, já em pé. */
    suspend fun people(photo: File, preview: suspend () -> Bitmap): People = masking.withLock {
        masked?.let { (path, people) -> if (path == photo.path) return people }
        val people = withContext(Dispatchers.Default) { finder.people(preview()) }
        masked = photo.path to people
        people
    }

    /** O mesmo, para uma foto que ainda não é um negativo. */
    suspend fun people(picture: Bitmap): People = masking.withLock { withContext(Dispatchers.Default) { finder.people(picture) } }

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

    /** [photo] com o fundo desfocado pela distância, medida em [guide], a foto de trabalho antes de apagar e colorir. */
    suspend fun focus(photo: Bitmap, guide: Bitmap, lens: Lens, name: String): Bitmap {
        val depth = rangefinder.measure(guide, name)
        return renderer.lens(photo, depth, if (lens.x != null && lens.y != null) depth.at(lens.x, lens.y) else depth.subject(), lens.open)
    }

    /** Foto apagada, enquadrada e aumentada [enlarge] vezes, com a máscara no mesmo enquadramento. */
    private suspend fun prepare(photo: File, edit: EditState, limit: Int, enlarge: Int = 1, onProgress: (Float) -> Unit): Source {
        var base = Photos.decode(photo, limit)
        onProgress(0.12f)
        val looks = edit.look.seeksPeople
        val old = edit.restored
        val guide = if (edit.erased.isEmpty() && old == null && edit.lens == null && !looks) null else Photos.decode(photo, PREVIEW)
        if (guide != null) {
            fun next(b: Bitmap) { if (b !== base) { base.recycle(); base = b } }
            var work: Bitmap = guide
            if (old?.mend == true) restorer.mend(base, guide, photo.path).let { (large, small) -> next(large); work = small }
            if (edit.erased.isNotEmpty()) next(eraser.erase(base, work, edit.erased, edit.negative(photo.path)))
            if (old != null && old.color > 0f) next(restorer.tint(base, guide, photo.path, old.color))
            if (old != null && old.paint > 0f) next(painter.paint(base, work, edit.negative(photo.path), old.paint))
            edit.lens?.let { next(focus(base, work, it, edit.negative(photo.path))) }
            if (work !== guide && work !== base) work.recycle()
        }
        val people = if (looks) people(photo) { guide!! } else People.NOBODY
        if (guide !== base) guide?.recycle()
        var framed = Photos.transform(base, edit.geometry)
        if (framed !== base) base.recycle()
        // Depois do corte, para não aumentar o que vai fora, e antes do filme, porque o grão tem de nascer no tamanho final.
        if (enlarge > 1) { val small = framed; framed = enlarger.enlarge(small, enlarge) { onProgress(0.12f + 0.08f * it) }; small.recycle() }
        onProgress(0.2f)
        val mask = people.mask?.let { Photos.transform(it, edit.geometry) }
        return Source(framed, mask, if (people.skin === people.mask) mask else people.skin?.let { Photos.transform(it, edit.geometry) })
    }

    suspend fun develop(photo: File, edit: EditState, limit: Int, enlarge: Int = 1, onReport: (Float) -> Unit = {}): Bitmap {
        // Aumentar é de longe a parte mais demorada: a barra anda de acordo.
        val onProgress = if (enlarge == 1) onReport else { p: Float -> onReport(if (p < 0.12f) p else if (p < 0.2f) 0.12f + (p - 0.12f) * 9 else 0.84f + (p - 0.2f) * 0.2f) }
        val source = prepare(photo, edit, limit, enlarge, onProgress)
        val rendered = try {
            renderer.render(source, edit.look, library.stock(edit.look, source.skin != null), Tick(edit.chance), light(photo, edit)) { onProgress(0.2f + 0.55f * it) }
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
        val source = prepare(photo, edit, MOVIE_SIDE) {}
        val stock: Stock = library.stock(look, source.skin != null)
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
