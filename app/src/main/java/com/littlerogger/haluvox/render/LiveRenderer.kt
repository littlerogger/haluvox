package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Revela os quadros da câmera direto na tela, com o mesmo shader usado nas fotos.
 * Tudo do OpenGL acontece na thread própria; as funções públicas podem ser chamadas de qualquer lugar.
 */
class LiveRenderer {
    private val thread = HandlerThread("gl-live").apply { start() }
    private val handler = Handler(thread.looper)

    /** Depois de fechado roda na hora: a câmera ainda avisa que devolveu a superfície. */
    private val executor = Executor { if (!handler.post(it)) it.run() }

    private class Gl(val state: GlState) {
        val copy = Program(Shaders.CAMERA)
        val sweep by lazy { Program(Shaders.SWEEP) }
        val frame = state.target()
        val small = state.target()
    }

    private class Input(val width: Int, val height: Int, val texture: Int) {
        val frames = SurfaceTexture(texture).apply { setDefaultBufferSize(width, height) }
        val surface = Surface(frames)
        var info: SurfaceRequest.TransformationInfo? = null
        val matrix = FloatArray(16)
    }

    /** O filme que está saindo, enquanto a luz passa. [way]: 1 entra pela direita, -1 pela esquerda. */
    private class Sweep(val look: Look, val stock: Stock, val way: Int, val millis: Long) { var began = 0L }

    private class Tape(val surface: Surface, val window: EGLSurface, val width: Int, val height: Int)

    private var tape: Tape? = null
    private var gl: Gl? = null
    private var window: EGLSurface? = null
    private var width = 0
    private var height = 0
    private var input: Input? = null
    private var look = Look()
    private var stock = Stock.NONE
    private var chance = Chance()
    private var count = 0
    private var leaving: Sweep? = null
    private var hasFrame = false
    private var hushed = false

    // Ritmo: os primeiros quadros de cada tamanho e filme são cronometrados até a GPU terminar.
    private var timed = 0
    private var spent = 0L
    private var lastCost = 0L
    private var lastEnd = 0L

    /** Chamado na thread do OpenGL quando o aparelho não dá conta do tamanho atual; peça uma superfície menor. */
    @Volatile var onSlow: (() -> Unit)? = null

    /** Chamado na thread do OpenGL a cada quadro desenhado na tela. */
    @Volatile var onFrame: (() -> Unit)? = null

    /** Com [way] e [millis], o filme novo entra atrás de uma faixa de luz. Aparelho que já está no limite troca direto. */
    fun setStyle(look: Look, stock: Stock, chance: Chance = Chance(), way: Int = 0, millis: Long = 0) {
        handler.post {
            if (look != this.look || stock !== this.stock) {
                timed = 0
                spent = 0
                leaving = if (way != 0 && millis > 0 && hasFrame && lastCost < SWEEP_COST) Sweep(this.look, this.stock, way, millis) else null
            }
            this.look = look
            this.stock = stock
            this.chance = chance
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
            val texture = IntArray(1).also { glGenTextures(1, it, 0) }[0]
            glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            for ((name, value) in listOf(
                GL_TEXTURE_MIN_FILTER to GL_LINEAR, GL_TEXTURE_MAG_FILTER to GL_LINEAR,
                GL_TEXTURE_WRAP_S to GL_CLAMP_TO_EDGE, GL_TEXTURE_WRAP_T to GL_CLAMP_TO_EDGE,
            )) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name, value)
            val fresh = Input(request.resolution.width, request.resolution.height, texture)
            fresh.frames.setOnFrameAvailableListener({ if (fresh === input) guarded { draw(fresh) } }, handler)
            request.setTransformationInfoListener(executor) { fresh.info = it }
            input = fresh
            hasFrame = false
            hushed = false
            request.provideSurface(fresh.surface, executor) {
                if (input === fresh) input = null
                fresh.surface.release()
                fresh.frames.release()
                if (gl != null) { gl?.state?.egl?.makeCurrent(); glDeleteTextures(1, intArrayOf(texture), 0) }
            }
        }
    }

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
            input = null
        }
        thread.quitSafely()
    }

    private fun ready(): Gl = gl ?: Gl(GlState(Egl(window = true))).also { gl = it }

    private inline fun guarded(block: () -> Unit) = try {
        block()
    } catch (e: RuntimeException) {
        Log.e("Haluvox", "câmera ao vivo", e)
        Unit
    }

    private fun draw(source: Input) {
        val g = ready()
        val screen = window
        if (screen == null) {
            // Sem tela ainda: consome o quadro, senão a câmera para de mandar os próximos.
            g.state.egl.makeCurrent()
            source.frames.updateTexImage()
            return
        }
        g.state.egl.makeCurrent(screen)
        source.frames.updateTexImage()
        val start = SystemClock.uptimeMillis()
        // Em aparelhos muito lentos pula quadros, para sobrar processador para os botões.
        if (lastCost > SLOW && start - lastEnd < lastCost) return
        source.frames.getTransformMatrix(source.matrix)
        val info = source.info ?: return
        val w = width
        val h = height

        // Quadro da câmera já em pé e recortado
        g.copy.use()
        g.copy.setMatrix("uMatrix", placement(source, info, w / h.toFloat()))
        g.copy.setInt("uImage", 0)
        g.frame.resize(w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, g.frame.fbo)
        glViewport(0, 0, w, h)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, source.texture)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)

        // Versão reduzida para os desfoques
        val scale = min(1f, SMALL / max(w, h).toFloat())
        val sw = max(1, (w * scale).roundToInt())
        val sh = max(1, (h * scale).roundToInt())
        g.small.resize(sw, sh)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, g.frame.fbo)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, g.small.fbo)
        glBlitFramebuffer(0, 0, w, h, 0, 0, sw, sh, GL_COLOR_BUFFER_BIT, GL_LINEAR)

        val tick = Tick(chance, grain = 100 + (count++ / 2 % 500) * 2)  // o grão dança como em um filme projetado
        fun paint(look: Look, stock: Stock) {
            val p = g.state.develop(g.small.texture, sw, sh, w, h, look, stock, tick = tick)
            p.set("uFlipY", 1f)
            glBindTexture(GL_TEXTURE_2D, g.frame.texture)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glViewport(0, 0, w, h)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        }
        val old = leaving
        if (old != null && old.began == 0L) old.began = start
        val t = if (old == null) 1f else (start - old.began) / old.millis.toFloat()
        if (old == null || t >= 1f) {
            leaving = null
            paint(look, stock)
        } else {
            // Os dois filmes ao vivo, cada um do seu lado da luz.
            val eased = t * t * (3 - 2 * t)
            val at = (if (old.way > 0) 1 - eased else eased) * 1.24f - 0.12f
            paint(old.look, old.stock)
            val edge = (at * w).roundToInt().coerceIn(0, w)
            glEnable(GL_SCISSOR_TEST)
            if (old.way > 0) glScissor(edge, 0, w - edge, h) else glScissor(0, 0, edge, h)
            paint(look, stock)
            glDisable(GL_SCISSOR_TEST)
            g.sweep.use()
            g.sweep.set("uFlipY", 1f)
            g.sweep.set("uAt", at)
            g.sweep.set("uHeat", min(1f, 4 * min(t, 1 - t) + 0.2f))
            glEnable(GL_BLEND)
            glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            glDisable(GL_BLEND)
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
        if (timed < CALIBRATION) glFinish()
        lastEnd = SystemClock.uptimeMillis()
        lastCost = lastEnd - start
        if (timed < CALIBRATION) {
            if (timed > 0) spent += lastCost  // o primeiro quadro inclui a preparação
            if (++timed == CALIBRATION && spent / (CALIBRATION - 1) > SLOW) onSlow?.invoke()
        }
        if (!hushed) onFrame?.invoke()
    }

    companion object {
        private const val SMALL = 512f
        private const val CALIBRATION = 6
        private const val SLOW = 40L // ms por quadro
        private const val SWEEP_COST = 28L // a passagem desenha dois filmes no mesmo quadro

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
