package com.littlerogger.haluvox.render

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES30.glDeleteTextures
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** O som de um vídeo: ele não tem, vai junto sem perder nada, ou está num formato que o MP4 não leva. */
enum class Sound { NONE, KEPT, UNKNOWN }

/** Um vídeo da galeria: [width] e [height] já são os de quem assiste, com ele em pé. */
class Clip(val uri: Uri, val width: Int, val height: Int, val millis: Long, val fps: Float, val transfer: Transfer, val sound: Sound) {
    val ratio get() = width / height.toFloat()

    companion object {
        /** Lê o que é preciso saber de [uri]. Lança [IOException] se ele não tiver imagem. */
        fun open(context: Context, uri: Uri): Clip = MediaExtractor().use(context, uri) { reader ->
            val video = reader.format("video/") ?: throw IOException(tr(R.string.video_unreadable))
            val audio = reader.format("audio/")
            val turned = video.number(MediaFormat.KEY_ROTATION, 0) % 180 != 0
            // Alguns vídeos guardam pixels que não são quadrados.
            val stretch = video.number("sar-width", 1).coerceAtLeast(1) / video.number("sar-height", 1).coerceAtLeast(1).toFloat()
            val w = (video.getInteger(MediaFormat.KEY_WIDTH) * stretch).roundToInt()
            val h = video.getInteger(MediaFormat.KEY_HEIGHT)
            val micros = if (video.containsKey(MediaFormat.KEY_DURATION)) video.getLong(MediaFormat.KEY_DURATION) else 0
            if (micros <= 0 || w <= 0 || h <= 0) throw IOException(tr(R.string.video_unreadable))
            Clip(
                uri, if (turned) h else w, if (turned) w else h, micros / 1000, rate(video), Transfer.of(video),
                when { audio == null -> Sound.NONE; audio.getString(MediaFormat.KEY_MIME) in COPIED -> Sound.KEPT; else -> Sound.UNKNOWN },
            )
        }

        private fun rate(video: MediaFormat): Float =
            if (!video.containsKey(MediaFormat.KEY_FRAME_RATE)) 30f
            else try { video.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() } catch (_: ClassCastException) { video.getFloat(MediaFormat.KEY_FRAME_RATE) }.takeIf { it in 1f..240f } ?: 30f

        /** Sons que cabem num MP4 do jeito que estão. É o que todo celular grava. */
        private val COPIED = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB)
    }
}

/** Como o vídeo anda: do jeito que foi filmado ou aos trancos de um projetor de Super 8. */
enum class Rhythm(private val word: Int) {
    FILMED(R.string.rhythm_filmed), PROJECTOR(R.string.rhythm_projector);

    val label get() = tr(word)

    /** O filme velho que passa no projetor sempre tem grão e poeira. */
    fun dress(look: Look): Look = if (this == FILMED) look else look.with(Param.GRAIN, max(look[Param.GRAIN], 0.3f)).with(Param.DUST, max(look[Param.DUST], 0.35f))

    /** O que muda no quadro [i]: o grão, sempre; no projetor, também a poeira e a luz que vaza. */
    internal fun tick(chance: Chance, i: Int): Tick =
        if (this == FILMED) Tick(chance, grain = 100 + i / 2 % 500 * 2)
        else Tick(chance, grain = 100 + i % 1000, dust = 100 * (1 + i / 3 % 300), driftX = 0.35f * sin(i * 0.12f), driftY = 0.35f * cos(i * 0.12f), leak = 0.8f + 0.2f * sin(i * 0.24f))

    /** A lâmpada do projetor nunca é constante. */
    internal fun lit(look: Look, i: Int): Look = if (this == FILMED) look else look.with(Param.EXPOSURE, look[Param.EXPOSURE] + (Random(i).nextFloat() - 0.5f) * 0.045f)

    /** O filme dança um pouco na janela do projetor; [matrix] leva da saída ao quadro. */
    internal fun weave(matrix: FloatArray, i: Int): FloatArray {
        if (this == FILMED) return matrix
        val shake = Random(i * 31 + 7)
        Matrix.translateM(matrix, 0, 0.5f + (shake.nextFloat() - 0.5f) * 0.004f, 0.5f + (shake.nextFloat() - 0.5f) * 0.007f, 0f)
        Matrix.scaleM(matrix, 0, 0.985f, 0.985f, 1f)
        Matrix.translateM(matrix, 0, -0.5f, -0.5f, 0f)
        return matrix
    }
}

/** Escolhe os quadros que entram no filme: nunca mais que [fps] por segundo, sem pular os de um vídeo mais lento. */
internal class Pace(fps: Int) {
    private val step = 1_000_000L / fps
    private var next = Long.MIN_VALUE

    fun takes(micros: Long): Boolean {
        if (next != Long.MIN_VALUE && micros < next - step / 4) return false
        next = if (next == Long.MIN_VALUE || micros - next > step) micros + step else next + step
        return true
    }
}

/**
 * Copiadora óptica: como nos laboratórios de cinema, refotografa um vídeo quadro a quadro em outro filme. Lê da galeria,
 * revela com o mesmo shader das fotos e grava um MP4 novo; o som segue junto, sem ser regravado. O original não é tocado.
 */
class OpticalPrinter(private val context: Context) {
    /** O pedaço do vídeo que vai ser copiado, em milissegundos, e como. [side] é o lado maior do vídeo pronto. */
    class Job(val clip: Clip, val from: Long, val to: Long, val look: Look, val chance: Chance, val rhythm: Rhythm, val sound: Boolean, val side: Int)

    suspend fun print(job: Job, stock: Stock, target: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        try {
            MediaExtractor().use(context, job.clip.uri) { reader ->
                if (!job.sound || job.clip.sound != Sound.KEPT) run(job, stock, reader, null, target, onProgress)
                else MediaExtractor().use(context, job.clip.uri) { run(job, stock, reader, Soundtrack(it, job), target, onProgress) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: RuntimeException) { // MediaCodec e OpenGL avisam assim
            throw IOException(tr(R.string.video_undeveloped), e)
        }
    }

    private suspend fun run(job: Job, stock: Stock, reader: MediaExtractor, sound: Soundtrack?, target: File, onProgress: (Float) -> Unit) {
        val track = reader.track("video/") ?: throw IOException(tr(R.string.video_unreadable))
        val format = reader.getTrackFormat(track)
        reader.selectTrack(track)
        val from = job.from * 1000
        val to = job.to * 1000
        // O quadro do corte só pode ser montado a partir do último completo antes dele.
        reader.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val fps = if (job.rhythm == Rhythm.PROJECTOR) PROJECTOR_FPS else job.clip.fps.roundToInt().coerceIn(1, MAX_FPS)
        val writer = writer(job, fps, target, sound?.format)
        var whole = false
        val arrivals = HandlerThread("video-frames").apply { start() }
        var egl: Egl? = null
        var decoder: MediaCodec? = null
        var frames: SurfaceTexture? = null
        var surface: Surface? = null
        try {
            egl = Egl(window = true)
            val gate = Gate(GlState(egl))
            val window = egl.windowSurface(writer.surface)
            val texture = externalTexture()
            val arrived = Semaphore(0)
            frames = SurfaceTexture(texture).apply { setOnFrameAvailableListener({ arrived.release() }, Handler(arrivals.looper)) }
            surface = Surface(frames)
            decoder = decoder(format, surface)
            val matrix = FloatArray(16)
            val shape = writer.width / writer.height.toFloat()
            val pace = Pace(fps)
            val look = job.rhythm.dress(job.look)
            val info = MediaCodec.BufferInfo()
            var transfer: Transfer? = null
            var fed = false
            var count = 0
            var idle = 0
            while (true) {
                coroutineContext.ensureActive()
                if (!fed) {
                    val i = decoder.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val size = reader.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        fed = size < 0
                        decoder.queueInputBuffer(i, 0, max(size, 0), if (fed) 0 else reader.sampleTime, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        reader.advance()
                    }
                }
                val i = decoder.dequeueOutputBuffer(info, 5_000)
                if (i < 0) {
                    // Um arquivo cortado no meio pode nunca avisar que acabou.
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER && fed && ++idle > 600) break
                    continue
                }
                idle = 0
                val time = info.presentationTimeUs
                val over = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || time >= to
                val shown = info.size > 0 && time >= from && time < to && pace.takes(time)
                decoder.releaseOutputBuffer(i, shown)
                if (shown) {
                    if (!arrived.tryAcquire(5, TimeUnit.SECONDS)) throw IOException(tr(R.string.video_undeveloped))
                    egl.makeCurrent(window)
                    frames.updateTexImage()
                    frames.getTransformMatrix(matrix)
                    val seen = transfer ?: job.clip.transfer.seen(frames).also { transfer = it }
                    val i = count++
                    gate.take(texture, job.rhythm.weave(LiveRenderer.placement(matrix, 0, false, job.clip.ratio, shape), i), writer.width, writer.height, seen)
                    gate.paint(job.rhythm.lit(look, i), stock, job.rhythm.tick(job.chance, i))
                    checkGl("vídeo")
                    egl.stamp(window, time * 1000)
                    egl.swap(window)
                    sound?.play(time, writer)
                    onProgress(((time - from) / (to - from).toFloat()).coerceIn(0f, 1f))
                }
                if (over) break
            }
            sound?.play(to, writer)
            onProgress(1f)
            glDeleteTextures(1, intArrayOf(texture), 0)
            egl.destroy(window)
            whole = true
        } finally {
            decoder?.let { try { it.stop() } catch (_: IllegalStateException) { } finally { it.release() } }
            surface?.release()
            frames?.release()
            egl?.close()
            arrivals.quitSafely()
            // Parou no meio: o que importa é o motivo, e não que o arquivo ficou incompleto.
            if (whole) writer.finish() else try { writer.finish() } catch (_: IOException) { }
        }
    }

    /** O codificador de alguns celulares não aceita o tamanho pedido: tenta um menor. */
    private fun writer(job: Job, fps: Int, target: File, sound: MediaFormat?): MovieWriter {
        var failure: Exception? = null
        for (side in listOf(job.side, 1280, 960).filter { it <= job.side }.distinct()) {
            val (w, h) = MovieWriter.size(job.clip.width, job.clip.height, side)
            try { return MovieWriter(target, w, h, fps, copied = sound) } catch (e: IllegalStateException) { failure = e } catch (e: IllegalArgumentException) { failure = e }
        }
        throw IOException(tr(R.string.video_undeveloped), failure)
    }

    private fun decoder(format: MediaFormat, surface: Surface): MediaCodec {
        // Dolby Vision traz dentro um HEVC comum, que todo celular abre; o próprio, quase nenhum.
        if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION && format.number(MediaFormat.KEY_PROFILE, 0) != DOLBY_ALONE) {
            format.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC)
            if (Build.VERSION.SDK_INT >= 29) { format.removeKey(MediaFormat.KEY_PROFILE); format.removeKey(MediaFormat.KEY_LEVEL) }
        }
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
        val codec = if (name != null) MediaCodec.createByCodecName(name) else MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, surface, null, 0)
            codec.start()
        } catch (e: RuntimeException) {
            codec.release()
            throw IOException(tr(R.string.video_unreadable), e)
        }
        return codec
    }

    /** A trilha original, copiada no ritmo dos quadros. */
    private class Soundtrack(private val reader: MediaExtractor, job: Job) {
        val format: MediaFormat
        private val buffer: ByteBuffer
        private val info = MediaCodec.BufferInfo()

        init {
            val track = reader.track("audio/")!!
            format = reader.getTrackFormat(track)
            reader.selectTrack(track)
            reader.seekTo(job.from * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            buffer = ByteBuffer.allocateDirect(max(format.number(MediaFormat.KEY_MAX_INPUT_SIZE, 0), 1 shl 16))
        }

        fun play(until: Long, writer: MovieWriter) {
            while (reader.sampleTime in 0 until until) {
                val size = reader.readSampleData(buffer, 0)
                if (size < 0) return
                buffer.position(0).limit(size)
                info.set(0, size, reader.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                writer.copy(buffer, info)
                buffer.clear()
                reader.advance()
            }
        }
    }

    companion object {
        internal const val PROJECTOR_FPS = 18
        private const val MAX_FPS = 30
        private const val DOLBY_ALONE = 0x20 // perfil 5: sem um HEVC comum por dentro
    }
}

private inline fun <T> MediaExtractor.use(context: Context, uri: Uri, block: (MediaExtractor) -> T): T = try {
    try {
        setDataSource(context, uri, null)
    } catch (e: IOException) {
        throw IOException(tr(R.string.video_unreadable), e)
    } catch (e: IllegalArgumentException) {
        throw IOException(tr(R.string.video_unreadable), e)
    }
    block(this)
} finally {
    release()
}

private fun MediaExtractor.track(kind: String): Int? = (0 until trackCount).firstOrNull { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true }
private fun MediaExtractor.format(kind: String): MediaFormat? = track(kind)?.let(::getTrackFormat)
private fun MediaFormat.number(key: String, other: Int) = if (containsKey(key)) getInteger(key) else other
