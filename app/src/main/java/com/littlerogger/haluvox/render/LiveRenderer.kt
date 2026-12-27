package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.camera.core.SurfaceRequest
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Look
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.min

/**
 * Revela os quadros da câmera ou de um vídeo direto na tela, com o mesmo shader usado nas fotos.
 * Tudo do OpenGL acontece na thread própria; as funções públicas podem ser chamadas de qualquer lugar.
 */
class LiveRenderer {
    private val thread = HandlerThread("gl-live").apply { start() }
    private val handler = Handler(thread.looper)

    /** Depois de fechado roda na hora: a câmera ainda avisa que devolveu a superfície. */
    private val executor = Executor { if (!handler.post(it)) it.run() }

    /** [transfer] só existe para um vídeo da galeria: ele já vem em pé, e a câmera depende da posição do aparelho. */
    private class Input(val width: Int, val height: Int, val texture: Int, val transfer: Transfer? = null) {
        val frames = SurfaceTexture(texture).apply { setDefaultBufferSize(width, height) }
        val surface = Surface(frames)
        var info: SurfaceRequest.TransformationInfo? = null
        val matrix = FloatArray(16)
        /** Já recebeu algum quadro. */
        var loaded = false
    }

    /** O filme que está saindo, enquanto se dissolve no novo. */
    private class Fade(val look: Look, val stock: Stock, val millis: Long) {
        var began = 0L
        fun at(now: Long) = if (began == 0L) 0f else min(1f, (now - began) / millis.toFloat())
    }

    private class Tape(val surface: Surface, val window: EGLSurface, val width: Int, val height: Int)

    private var tape: Tape? = null
    private var gl: Gate? = null
    private var window: EGLSurface? = null
    private var width = 0
    private var height = 0
    private var input: Input? = null
    private var look = Look()
    private var stock = Stock.NONE
    private var chance = Chance()
    private var rhythm = Rhythm.FILMED
    private var pace = Pace(OpticalPrinter.PROJECTOR_FPS)
    private var count = 0
    private var leaving: Fade? = null
    private var hasFrame = false
    private var hushed = false
    private var arrived = 0L
    /** O filme mudou e a tela ainda não mostrou. */
    private var stale = false

    // Ritmo: os primeiros quadros de cada tamanho e filme são cronometrados até a GPU terminar.
    private var timed = 0
    private var spent = 0L
    private var lastCost = 0L
    private var lastEnd = 0L

    /** Chamado na thread do OpenGL quando o aparelho não dá conta do tamanho atual; peça uma superfície menor. */
    @Volatile var onSlow: (() -> Unit)? = null

    /** Chamado na thread do OpenGL a cada quadro desenhado na tela. */
    @Volatile var onFrame: (() -> Unit)? = null

    /** Com [millis], o filme novo surge aos poucos sobre o antigo. Aparelho que já está no limite troca direto. */
    fun setStyle(look: Look, stock: Stock, chance: Chance = Chance(), millis: Long = 0, rhythm: Rhythm = Rhythm.FILMED) {
        handler.post {
            if (look != this.look || stock !== this.stock) {
                timed = 0
                spent = 0
                // Uma troca no meio de outra parte do filme que mais aparece naquela hora.
                val going = leaving
                val cost = if (going == null) lastCost else lastCost / 2
                leaving = when {
                    millis <= 0 || !hasFrame || cost >= FADE_COST -> null
                    going != null && going.at(SystemClock.uptimeMillis()) < 0.5f -> Fade(going.look, going.stock, millis)
                    else -> Fade(this.look, this.stock, millis)
                }
            }
            this.look = look
            this.stock = stock
            this.chance = chance
            this.rhythm = rhythm
            stale = true
            refresh()
        }
    }

    /** Superfície da tela. Ao receber null, só retorna depois de soltá-la, como o sistema exige. */
    fun setOutput(surface: Surface?, width: Int = 0, height: Int = 0) {
        val done = CountDownLatch(1)
        val posted = handler.post {
            guarded {
                window?.let { gl?.state?.egl?.destroy(it) }
                window = null
                if (surface != null && surface.isValid) {
                    window = ready().state.egl.windowSurface(surface)
                    this.width = width
                    this.height = height
                    timed = 0
                    spent = 0
                    refresh()
                }
            }
            done.countDown()
        }
        if (posted && surface == null) done.await(2, TimeUnit.SECONDS)
    }

    /** Começa a gravar em [surface]. Só retorna quando a troca terminou. */
    fun record(surface: Surface, width: Int, height: Int) = settled {
        untape()
        tape = Tape(surface, ready().state.egl.windowSurface(surface), width, height)
    }

    /** Para de gravar em [surface]; se outra gravação já tomou o lugar dela, não mexe. Só retorna depois de soltá-la. */
    fun unrecord(surface: Surface) = settled { if (tape?.surface === surface) untape() }

    private fun untape() {
        tape?.let { gl?.state?.egl?.destroy(it.window) }
        tape = null
    }

    private fun settled(block: () -> Unit) {
        val done = CountDownLatch(1)
        val posted = handler.post { guarded(block); done.countDown() }
        if (posted) done.await(2, TimeUnit.SECONDS)
        else thread.join(2000) // já fechado: espera a thread soltar tudo
    }

    /** Vai trocar de câmera: os últimos quadros da antiga não contam mais em [onFrame], só os da nova. */
    fun hush(on: Boolean) { handler.post { hushed = on } }

    /** Pedido de superfície do CameraX. */
    fun provide(request: SurfaceRequest) = executor.execute {
        if (!thread.isAlive) { request.willNotProvideSurface(); return@execute }
        guarded {
            ready().state.egl.makeCurrent()
            val texture = externalTexture()
            val fresh = Input(request.resolution.width, request.resolution.height, texture)
            fresh.frames.setOnFrameAvailableListener({ if (fresh === input) guarded { draw(fresh) } }, handler)
            request.setTransformationInfoListener(executor) { fresh.info = it }
            input = fresh
            hasFrame = false
            hushed = false
            request.provideSurface(fresh.surface, executor) {
                release(fresh)
            }
        }
    }

    private fun release(old: Input) {
        if (input === old) input = null
        old.surface.release()
        old.frames.release()
        if (gl != null) { gl?.state?.egl?.makeCurrent(); glDeleteTextures(1, intArrayOf(old.texture), 0) }
    }

    /** Onde um vídeo da galeria de [width] x [height], já em pé, deve ser tocado; null se este aparelho não conseguir. */
    suspend fun play(width: Int, height: Int, transfer: Transfer): Surface? = suspendCancellableCoroutine { cont ->
        val posted = handler.post {
            var surface: Surface? = null
            guarded {
                ready().state.egl.makeCurrent()
                input?.let(::release)
                val fresh = Input(width, height, externalTexture(), transfer)
                fresh.frames.setOnFrameAvailableListener({ if (fresh === input) guarded { draw(fresh) } }, handler)
                input = fresh
                hasFrame = false
                surface = fresh.surface
            }
            cont.resume(surface)
        }
        if (!posted) cont.resume(null)
    }

    /** Com o vídeo parado não chegam quadros: o que está na tela é desenhado de novo, com o filme de agora. */
    private fun refresh() {
        val still = input?.takeIf { it.transfer != null && it.loaded } ?: return
        if (window == null) return
        // Tocando, o próximo quadro já vem com o filme novo; se era o último, a tela é refeita logo depois.
        val paused = SystemClock.uptimeMillis() - arrived > STILL
        if (paused) guarded { draw(still, again = true) }
        if (leaving != null) refreshIn(16) else if (!paused && stale) refreshIn(STILL + 40)
    }

    private fun refreshIn(millis: Long) { handler.removeCallbacks(refreshing); handler.postDelayed(refreshing, millis) }
    private val refreshing = Runnable { refresh() }

    /** Último quadro sem filme (até 512 px), para miniaturas e para reconhecer a cena. */
    suspend fun snapshot(): Bitmap? = suspendCancellableCoroutine { cont ->
        val posted = handler.post {
            var result: Bitmap? = null
            guarded {
                val g = gl
                if (g != null && hasFrame) {
                    val w = g.small.width
                    val h = g.small.height
                    val pixels = ByteBuffer.allocateDirect(w * h * 4)
                    glBindFramebuffer(GL_FRAMEBUFFER, g.small.fbo)
                    glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                    result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(pixels) }
                }
            }
            cont.resume(result)
        }
        if (!posted) cont.resume(null)
    }

    fun close() {
        handler.post {
            guarded {
                window?.let { gl?.state?.egl?.destroy(it) }
                tape?.let { gl?.state?.egl?.destroy(it.window) }
                gl?.state?.egl?.close()
            }
            window = null
            gl = null
            input?.takeIf { it.transfer != null }?.let(::release) // a da câmera quem devolve é o CameraX
            input = null
        }
        thread.quitSafely()
    }

    private fun ready(): Gate = gl ?: Gate(GlState(Egl(window = true))).also { gl = it }

    private inline fun guarded(block: () -> Unit) = try {
        block()
    } catch (e: RuntimeException) {
        Log.e("Haluvox", "câmera ao vivo", e)
        Unit
    }

    /** [again]: o mesmo quadro de antes, sem esperar outro. */
    private fun draw(source: Input, again: Boolean = false) {
        val g = ready()
        val screen = window
        if (screen == null) {
            // Sem tela ainda: consome o quadro, senão a câmera para de mandar os próximos.
            g.state.egl.makeCurrent()
            source.frames.updateTexImage()
            source.loaded = true
            return
        }
        g.state.egl.makeCurrent(screen)
        val start = SystemClock.uptimeMillis()
        if (!again) { source.frames.updateTexImage(); source.loaded = true; arrived = start }
        // Em aparelhos muito lentos pula quadros, para sobrar processador para os botões.
        val busy = lastCost > SLOW && start - lastEnd < lastCost
        // O projetor passa menos quadros.
        if (!again && hasFrame && (busy || leaving == null && rhythm == Rhythm.PROJECTOR && !pace.takes(start * 1000))) {
            // Se este era o último antes de o vídeo parar, é ele que tem de ficar na tela.
            if (source.transfer != null) refreshIn(STILL + 40)
            return
        }
        source.frames.getTransformMatrix(source.matrix)
        val w = width
        val h = height
        val shape = w / h.toFloat()
        val i = if (again) count else count++
        val matrix = if (source.transfer != null) rhythm.weave(placement(source.matrix, 0, false, source.width / source.height.toFloat(), shape), i)
        else placement(source, source.info ?: return, shape)

        g.take(source.texture, matrix, w, h, source.transfer?.seen(source.frames) ?: Transfer.SDR)
        val tick = rhythm.tick(chance, i)  // o grão dança como em um filme projetado
        val old = leaving
        if (old != null && old.began == 0L) old.began = start
        val t = old?.at(start) ?: 1f
        if (old == null || t >= 1f) {
            leaving = null
            g.paint(rhythm.lit(look, i), stock, tick)
        } else {
            g.paint(rhythm.lit(old.look, i), old.stock, tick)
            g.paint(rhythm.lit(look, i), stock, tick, t * t * (3 - 2 * t))
        }
        checkGl("live")
        g.state.egl.swap(screen)
        tape?.let { t ->
            // O mesmo quadro, com o shader ainda pronto, vai também para o codificador.
            g.state.egl.makeCurrent(t.window)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glViewport(0, 0, t.width, t.height)
            g.state.again()
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            g.state.egl.stamp(t.window, System.nanoTime())
            g.state.egl.swap(t.window)
            g.state.egl.makeCurrent(screen)
        }
        hasFrame = true
        stale = false
        // Na fusão são dois filmes por quadro: medir ali faria um aparelho bom parecer lento.
        val timing = leaving == null && timed < CALIBRATION
        if (timing) glFinish()
        lastEnd = SystemClock.uptimeMillis()
        lastCost = lastEnd - start
        if (timing) {
            if (timed > 0) spent += lastCost  // o primeiro quadro inclui a preparação
            if (++timed == CALIBRATION && spent / (CALIBRATION - 1) > SLOW) onSlow?.invoke()
        }
        if (!hushed) onFrame?.invoke()
    }

    companion object {
        private const val STILL = 120L // sem quadro novo há este tempo, o vídeo está parado
        private const val CALIBRATION = 6
        private const val SLOW = 40L // ms por quadro
        private const val FADE_COST = 28L // a fusão desenha dois filmes no mesmo quadro

        private fun placement(source: Input, info: SurfaceRequest.TransformationInfo, ratio: Float): FloatArray {
            // A matriz da câmera deixa a imagem em pé na posição natural do aparelho; falta girar conforme a tela.
            val upright = info.hasCameraTransform()
            val turn = if (upright) -degrees(info.targetRotation) else info.rotationDegrees
            val turned = info.rotationDegrees % 180 != 0
            val shown = if (turned) source.height / source.width.toFloat() else source.width / source.height.toFloat()
            return placement(source.matrix, turn, !upright && info.isMirroring, shown, ratio)
        }

        private fun degrees(rotation: Int) = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }

        /**
         * Leva um ponto da tela (0..1, origem no alto à esquerda) ao ponto da textura da câmera: recorta o centro da
         * imagem de proporção [shown] para caber em [ratio], desfaz o giro horário de [turn] graus e aplica [texture].
         */
        internal fun placement(texture: FloatArray, turn: Int, mirror: Boolean, shown: Float, ratio: Float): FloatArray {
            val w = min(1f, ratio / shown)
            val h = min(1f, shown / ratio)
            return texture.copyOf().also { m ->
                Matrix.translateM(m, 0, 0f, 1f, 0f)
                Matrix.scaleM(m, 0, 1f, -1f, 1f)
                Matrix.translateM(m, 0, 0.5f, 0.5f, 0f)
                Matrix.rotateM(m, 0, -turn.toFloat(), 0f, 0f, 1f)
                Matrix.scaleM(m, 0, if (mirror) -w else w, h, 1f)
                Matrix.translateM(m, 0, -0.5f, -0.5f, 0f)
            }
        }
    }
}
