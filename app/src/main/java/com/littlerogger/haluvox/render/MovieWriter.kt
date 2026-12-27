package com.littlerogger.haluvox.render

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.util.Log
import android.view.Surface
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Grava um MP4 (H.264 + AAC) a partir do que for desenhado em [surface].
 * O tempo de cada quadro vem de quem desenha; o som usa o mesmo relógio (System.nanoTime).
 * [turn] é quanto o vídeo deve girar no sentido horário ao ser exibido. [copied] é uma trilha de som que já vem pronta de
 * outro vídeo e chega por [copy], com o tempo no mesmo relógio dos quadros.
 */
class MovieWriter(private val file: File, val width: Int, val height: Int, fps: Int, turn: Int = 0, sound: Boolean = false, private val copied: MediaFormat? = null) {
    private class Sample(val track: Int, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply { setOrientationHint(turn) }
    private val video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val audio: MediaCodec?
    private val microphone: AudioRecord?
    val surface: Surface

    private val lock = Any()
    private val tracks = IntArray(2) { -1 }
    private val waiting = ArrayList<Sample>()
    private var started = false
    private var origin = -1L
    private var written = 0
    @Volatile private var recording = true
    /** Anda a cada trecho pronto: diz se os codificadores ainda estão trabalhando. */
    @Volatile private var pulse = 0
    @Volatile private var failure: Exception? = null
    private val workers = ArrayList<Thread>()

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * fps * 0.26f).toInt().coerceIn(3_000_000, 24_000_000)) // o grão pede folga
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = video.createInputSurface()
        microphone = if (sound) openMicrophone() else null
        if (copied != null) tracks[1] = muxer.addTrack(copied)
        audio = microphone?.let {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(
                    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
                        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 2)
                    }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
                )
            }
        }
        video.start()
        audio?.start()
        microphone?.startRecording()
        workers += work("movie-video") { drain(video, 0) }
        if (audio != null) {
            workers += work("movie-mic") { listen(audio, microphone!!) }
            workers += work("movie-audio") { drain(audio, 1) }
        }
    }

    val hasSound get() = audio != null || copied != null

    /** Mais um trecho da trilha pronta. */
    fun copy(data: ByteBuffer, info: MediaCodec.BufferInfo) = write(1, data, info)

    /** Fecha o arquivo. Chame depois do último quadro. Lança [IOException] se nada foi gravado. */
    fun finish(): File {
        recording = false
        try { video.signalEndOfInputStream() } catch (e: IllegalStateException) { failure = failure ?: e } // o codificador já tinha caído
        // Num celular lento, os últimos quadros demoram: espera enquanto continuarem saindo, e só desiste se tudo parar.
        workers.forEach { worker ->
            var seen = -1
            while (worker.isAlive && seen != pulse) { seen = pulse; worker.join(6000) }
        }
        var ok = failure == null
        for (codec in listOfNotNull(video, audio)) try { codec.stop() } catch (_: IllegalStateException) { } finally { codec.release() }
        microphone?.run { try { stop() } catch (_: IllegalStateException) { }; release() }
        surface.release()
        try {
            if (started) muxer.stop() else ok = false
        } catch (e: IllegalStateException) {
            ok = false
        }
        try { muxer.release() } catch (_: IllegalStateException) { } // sem nenhum quadro, ele reclama de novo ao soltar
        if (!ok || written == 0) { file.delete(); throw IOException(tr(R.string.video_unwritten), failure) }
        return file
    }

    private fun work(name: String, block: () -> Unit) = thread(name = name) {
        try {
            block()
        } catch (e: Exception) {
            Log.e("Haluvox", name, e)
            failure = e
        }
    }

    private fun drain(codec: MediaCodec, track: Int) {
        val info = MediaCodec.BufferInfo()
        var idle = 0
        while (true) {
            val i = codec.dequeueOutputBuffer(info, 20_000)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> addTrack(track, codec.outputFormat)
                i >= 0 -> {
                    idle = 0
                    pulse++
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) write(track, codec.getOutputBuffer(i)!!, info)
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                !recording && ++idle > 250 -> return // o codificador não avisou o fim
            }
        }
    }

    private fun addTrack(track: Int, format: MediaFormat) = synchronized(lock) {
        tracks[track] = muxer.addTrack(format)
        if (tracks[0] < 0 || audio != null && tracks[1] < 0) return@synchronized
        muxer.start()
        started = true
        release()
    }

    private fun release() {
        val held = waiting.toList()
        waiting.clear()
        held.forEach { put(it.track, it.data, it.info) }
    }

    private fun write(track: Int, data: ByteBuffer, info: MediaCodec.BufferInfo) = synchronized(lock) {
        if (started) put(track, data, info) else hold(track, data, info)
    }

    private fun hold(track: Int, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        val copy = ByteBuffer.allocate(info.size).apply { data.position(info.offset); data.limit(info.offset + info.size); put(data); flip() }
        waiting += Sample(track, copy, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) })
    }

    private fun put(track: Int, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        // O primeiro quadro marca o zero. O som captado antes dele é descartado; o que vem pronto espera para saber onde entra.
        val first = origin < 0
        if (first) {
            if (track != 0) { if (copied != null) hold(track, data, info); return }
            origin = info.presentationTimeUs
        }
        val time = info.presentationTimeUs - origin
        if (time < 0) return
        muxer.writeSampleData(tracks[track], data, MediaCodec.BufferInfo().apply { set(info.offset, info.size, time, info.flags) })
        if (track == 0) written++
        if (first && copied != null) release()
    }

    private fun listen(codec: MediaCodec, mic: AudioRecord) {
        val chunk = ByteArray(CHUNK)
        while (true) {
            val read = if (recording) mic.read(chunk, 0, chunk.size) else 0
            val time = System.nanoTime() / 1000 - read / 2 * 1_000_000L / RATE
            val i = codec.dequeueInputBuffer(100_000)
            if (i < 0) { if (recording) continue else return }
            val end = !recording || read < 0
            if (!end) codec.getInputBuffer(i)!!.apply { clear(); put(chunk, 0, read) }
            codec.queueInputBuffer(i, 0, if (end) 0 else read, time, if (end) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            if (end) return
        }
    }

    /** Sem permissão ou com o microfone ocupado, o vídeo sai mudo em vez de falhar. */
    @SuppressLint("MissingPermission")
    private fun openMicrophone(): AudioRecord? = try {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK * 4)
        AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        private const val RATE = 44_100
        private const val CHUNK = 2048

        /** Tamanho aceito pelos codificadores de celular: lado maior até [limit] e múltiplos de 16. */
        fun size(width: Int, height: Int, limit: Int): Pair<Int, Int> {
            val scale = minOf(1f, limit / maxOf(width, height).toFloat())
            fun fit(v: Int) = maxOf(16, (v * scale / 16).toInt() * 16)
            return fit(width) to fit(height)
        }
    }
}
