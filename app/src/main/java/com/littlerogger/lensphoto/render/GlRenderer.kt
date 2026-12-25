package com.littlerogger.lensphoto.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.littlerogger.lensphoto.lut.Lut
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Param
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Foto pronta para renderizar (geometria já aplicada). As texturas são criadas sob demanda pelo [GlRenderer]. */
class Source(val bitmap: Bitmap) {
    internal var context = -1
    internal var texture = 0
    internal var small = 0
    internal var smallWidth = 0
    internal var smallHeight = 0
}

/**
 * Renderizador OpenGL ES 3.0 fora da tela. Preview, miniaturas e exportação passam exatamente pelo mesmo
 * shader; fotos maiores que a textura máxima são processadas em blocos com margem.
 */
class GlRenderer {
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "gl-render") }.asCoroutineDispatcher()
    private var gl: State? = null
    private var generation = 0

    suspend fun render(source: Source, look: Look, lut: Lut?): Bitmap = withContext(dispatcher) {
        try {
            draw(source, look, lut)
        } catch (e: GlException) {
            // O sistema pode descartar o contexto (ex.: depois de suspender). Recria e tenta uma vez.
            destroy()
            draw(source, look, lut)
        }
    }

    suspend fun release(source: Source) = withContext(dispatcher) {
        if (gl != null && source.context == generation) {
            glDeleteTextures(2, intArrayOf(source.texture, source.small), 0)
        }
        source.context = -1
    }

    private fun destroy() {
        gl?.egl?.close()
        gl = null
    }

    private fun state(): State {
        gl?.let { return it }
        generation++
        return State(Egl()).also { gl = it }
    }

    private fun draw(source: Source, look: Look, lut: Lut?): Bitmap {
        val s = state()
        s.egl.makeCurrent()
        val bmp = source.bitmap
        val w = bmp.width
        val h = bmp.height
        prepare(source)
        s.setLut(lut)

        // Desfoques em baixa resolução
        val sw = source.smallWidth
        val sh = source.smallHeight
        val long = max(sw, sh).toFloat()
        s.bright.use()
        s.bright.exposure(look)
        s.pass(s.bright, source.small, s.blurA, sw, sh)
        s.blur(s.blurA, s.near, sw, sh, long * 0.022f)
        s.blur(s.near, s.far, sw, sh, long * 0.085f)

        val p = s.main
        p.use()
        p.exposure(look)
        p.set("uSize", w.toFloat(), h.toFloat())
        p.set("uContrast", look[Param.CONTRAST])
        p.set("uHighlights", look[Param.HIGHLIGHTS])
        p.set("uShadows", look[Param.SHADOWS])
        p.set("uSaturation", look[Param.SATURATION])
        p.set("uVibrance", look[Param.VIBRANCE])
        p.set("uClarity", look[Param.CLARITY])
        p.set("uSharpness", look[Param.SHARPNESS])
        p.set("uFade", look[Param.FADE])
        p.set("uGrain", look[Param.GRAIN])
        p.set("uGrainSize", look[Param.GRAIN_SIZE])
        p.set("uHalation", look[Param.HALATION])
        p.set("uBloom", look[Param.BLOOM])
        p.set("uVignette", look[Param.VIGNETTE])
        p.set("uLeak", look[Param.LIGHT_LEAK])
        p.set("uAberration", look[Param.ABERRATION])
        p.set("uDust", look[Param.DUST])
        p.set("uStrength", if (lut == null) 0f else look.strength)
        p.set("uMono", if (lut?.mono == true) look.strength else 0f)
        p.setInt("uLeakStyle", look.leakStyle)
        p.setInt("uImage", 0)
        p.setInt("uNear", 1)
        p.setInt("uFar", 2)
        p.setInt("uLut", 3)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, s.near.texture)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, s.far.texture)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_3D, s.lutTexture)
        glActiveTexture(GL_TEXTURE0)

        if (source.texture != 0) {
            glBindTexture(GL_TEXTURE_2D, source.texture)
            p.set("uSource", 0f, 0f, 1f, 1f)
            p.set("uTile", 0f, 0f, 1f, 1f)
            return s.drawAndRead(w, h)
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        for (tile in tiles(w, h, MAX_TILE, MARGIN)) {
            val block = Bitmap.createBitmap(bmp, tile.srcX, tile.srcY, tile.srcW, tile.srcH)
            val tex = texture(block)
            if (block !== bmp) block.recycle()
            p.set("uSource", tile.srcX / w.toFloat(), tile.srcY / h.toFloat(), tile.srcW / w.toFloat(), tile.srcH / h.toFloat())
            p.set("uTile", tile.x / w.toFloat(), tile.y / h.toFloat(), tile.w / w.toFloat(), tile.h / h.toFloat())
            val piece = s.drawAndRead(tile.w, tile.h)
            canvas.drawBitmap(piece, tile.x.toFloat(), tile.y.toFloat(), null)
            piece.recycle()
            glDeleteTextures(1, intArrayOf(tex), 0)
        }
        return out
    }

    private fun prepare(source: Source) {
        if (source.context == generation) return
        val bmp = source.bitmap
        source.texture = if (max(bmp.width, bmp.height) <= MAX_TILE) texture(bmp) else 0
        val small = bmp.shrinkTo(SMALL)
        source.small = texture(small)
        source.smallWidth = small.width
        source.smallHeight = small.height
        if (small !== bmp) small.recycle()
        source.context = generation
    }

    private fun texture(bmp: Bitmap): Int {
        val id = newTexture(GL_TEXTURE_2D)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
        check("upload")
        return id
    }

    private class Target(val texture: Int, val fbo: Int, var width: Int = 0, var height: Int = 0) {
        fun resize(w: Int, h: Int) {
            if (w == width && h == height) return
            glBindTexture(GL_TEXTURE_2D, texture)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            glBindFramebuffer(GL_FRAMEBUFFER, fbo)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) throw GlException("framebuffer ${w}x$h")
            width = w
            height = h
        }
    }

    private class State(val egl: Egl) {
        val bright = Program(Shaders.BRIGHT)
        val blurProgram = Program(Shaders.BLUR)
        val main = Program(Shaders.MAIN)
        val blurA = target()
        val blurB = target()
        val near = target()
        val far = target()
        val out = target()
        val lutTexture = newTexture(GL_TEXTURE_3D)
        private var lutKey: Lut? = null
        private var pixels = ByteBuffer.allocateDirect(4)

        init {
            val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
            quad.put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)).position(0)
            val vbo = IntArray(1).also { glGenBuffers(1, it, 0) }[0]
            glBindBuffer(GL_ARRAY_BUFFER, vbo)
            glBufferData(GL_ARRAY_BUFFER, 32, quad, GL_STATIC_DRAW)
            glEnableVertexAttribArray(0)
            glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0)
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
            glPixelStorei(GL_PACK_ALIGNMENT, 1)
            uploadLut(Lut.IDENTITY)
            check("init")
        }

        private fun target(): Target {
            val fbo = IntArray(1).also { glGenFramebuffers(1, it, 0) }[0]
            return Target(newTexture(GL_TEXTURE_2D), fbo)
        }

        fun setLut(lut: Lut?) {
            if (lut != null && lut !== lutKey) uploadLut(lut)
        }

        private fun uploadLut(lut: Lut) {
            glBindTexture(GL_TEXTURE_3D, lutTexture)
            val n = Lut.SIZE
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB8, n, n, n, 0, GL_RGB, GL_UNSIGNED_BYTE, lut.buffer())
            lutKey = lut
        }

        fun pass(program: Program, input: Int, target: Target, w: Int, h: Int) {
            target.resize(w, h)
            glBindFramebuffer(GL_FRAMEBUFFER, target.fbo)
            glViewport(0, 0, w, h)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, input)
            program.setInt("uImage", 0)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        }

        fun blur(from: Target, to: Target, w: Int, h: Int, reach: Float) {
            blurProgram.use()
            blurProgram.set("uStep", reach / w, 0f)
            pass(blurProgram, from.texture, blurB, w, h)
            blurProgram.set("uStep", 0f, reach / h)
            pass(blurProgram, blurB.texture, to, w, h)
        }

        fun drawAndRead(w: Int, h: Int): Bitmap {
            val input = IntArray(1).also { glGetIntegerv(GL_TEXTURE_BINDING_2D, it, 0) }[0]
            out.resize(w, h)
            glBindTexture(GL_TEXTURE_2D, input)
            glBindFramebuffer(GL_FRAMEBUFFER, out.fbo)
            glViewport(0, 0, w, h)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            val bytes = w * h * 4
            if (pixels.capacity() < bytes) pixels = ByteBuffer.allocateDirect(bytes)
            pixels.clear()
            glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            check("render")
            pixels.position(0).limit(bytes)
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(pixels)
                setHasAlpha(false)
            }
        }
    }

    private class Program(fragment: String) {
        private val id = glCreateProgram()
        private val locations = HashMap<String, Int>()

        init {
            val shaders = listOf(compile(GL_VERTEX_SHADER, Shaders.VERTEX), compile(GL_FRAGMENT_SHADER, fragment))
            shaders.forEach { glAttachShader(id, it) }
            glBindAttribLocation(id, 0, "aPos")
            glLinkProgram(id)
            val ok = IntArray(1).also { glGetProgramiv(id, GL_LINK_STATUS, it, 0) }[0]
            if (ok == 0) throw GlException("link: ${glGetProgramInfoLog(id)}")
            shaders.forEach { glDeleteShader(it) }
        }

        private fun compile(type: Int, code: String): Int {
            val shader = glCreateShader(type)
            glShaderSource(shader, code)
            glCompileShader(shader)
            val ok = IntArray(1).also { glGetShaderiv(shader, GL_COMPILE_STATUS, it, 0) }[0]
            if (ok == 0) throw GlException("shader: ${glGetShaderInfoLog(shader)}")
            return shader
        }

        private fun at(name: String) = locations.getOrPut(name) { glGetUniformLocation(id, name) }
        fun use() = glUseProgram(id)
        fun setInt(name: String, v: Int) = glUniform1i(at(name), v)
        fun set(name: String, x: Float) = glUniform1f(at(name), x)
        fun set(name: String, x: Float, y: Float) = glUniform2f(at(name), x, y)
        fun set(name: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(at(name), x, y, z, w)
        fun exposure(look: Look) {
            set("uExposure", look[Param.EXPOSURE])
            set("uTemperature", look[Param.TEMPERATURE])
            set("uTint", look[Param.TINT])
        }
    }

    private class Egl {
        private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val context: EGLContext
        private val surface: EGLSurface

        init {
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw GlException("eglInitialize")
            val configs = arrayOfNulls<EGLConfig>(1)
            val attributes = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
            )
            EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, IntArray(1), 0)
            val config = configs[0] ?: throw GlException("OpenGL ES 3.0 indisponível")
            context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
            )
            surface = EGL14.eglCreatePbufferSurface(
                display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
            )
            makeCurrent()
        }

        fun makeCurrent() {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw GlException("eglMakeCurrent")
        }

        fun close() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    }

    class GlException(message: String) : RuntimeException(message)

    companion object {
        const val MAX_TILE = 2048 // mínimo garantido pelo OpenGL ES 3.0
        const val MARGIN = 72     // cobre aberração e nitidez nas bordas de cada bloco
        private const val SMALL = 512

        private fun newTexture(type: Int): Int {
            val id = IntArray(1).also { glGenTextures(1, it, 0) }[0]
            glBindTexture(type, id)
            glTexParameteri(type, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(type, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(type, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(type, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glTexParameteri(type, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
            return id
        }

        private fun check(where: String) {
            val error = glGetError()
            if (error != GL_NO_ERROR) throw GlException("$where: erro GL 0x${error.toString(16)}")
        }
    }
}

/** Bloco de saída (x, y, w, h) e a região da foto que ele precisa ler (com margem). */
data class Tile(
    val x: Int, val y: Int, val w: Int, val h: Int,
    val srcX: Int, val srcY: Int, val srcW: Int, val srcH: Int,
)

fun tiles(width: Int, height: Int, maxTile: Int, margin: Int): List<Tile> {
    val step = maxTile - 2 * margin
    return (0 until height step step).flatMap { y ->
        (0 until width step step).map { x ->
            val w = min(step, width - x)
            val h = min(step, height - y)
            val sx = max(0, x - margin)
            val sy = max(0, y - margin)
            Tile(x, y, w, h, sx, sy, min(width, x + w + margin) - sx, min(height, y + h + margin) - sy)
        }
    }
}

/** Reduz por metades (evita serrilhado) até o lado maior caber em [limit]. */
fun Bitmap.shrinkTo(limit: Int): Bitmap {
    var current = this
    while (max(current.width, current.height) > limit) {
        val long = max(current.width, current.height)
        val scale = max(0.5f, limit / long.toFloat())
        val next = Bitmap.createScaledBitmap(
            current, max(1, (current.width * scale).roundToInt()), max(1, (current.height * scale).roundToInt()), true,
        )
        if (current !== this) current.recycle()
        current = next
        if (scale > 0.5f) break
    }
    return current
}
