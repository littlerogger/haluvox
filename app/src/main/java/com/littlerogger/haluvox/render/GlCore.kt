package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.view.Surface
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

// Peças do OpenGL compartilhadas entre a revelação fora da tela (GlRenderer) e a câmera ao vivo (LiveRenderer).

internal class Target(val texture: Int, val fbo: Int, var width: Int = 0, var height: Int = 0) {
    fun resize(w: Int, h: Int) {
        if (w == width && h == height) return
        glBindTexture(GL_TEXTURE_2D, texture)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) throw GlRenderer.GlException("framebuffer ${w}x$h")
        width = w
        height = h
    }
}

/** Onde cai cada defeito ([chance]) e o que muda de um quadro para o outro quando a foto se move. */
class Tick(val chance: Chance = Chance(), val grain: Int = 0, val dust: Int = 0, val driftX: Float = 0f, val driftY: Float = 0f, val leak: Float = 1f) {
    /** Espaço de sobra entre dois sorteios: cada efeito usa várias sementes vizinhas. */
    fun seed(p: Param) = chance.seed(p) * 100
    companion object { val STILL = Tick() }
}

internal class GlState(val egl: Egl) {
    val bright = Program(Shaders.BRIGHT)
    val blurProgram = Program(Shaders.BLUR)
    val softProgram = Program(Shaders.SOFT)
    val copy by lazy { Program(Shaders.COPY) }
    val tray by lazy { Program(Shaders.TRAY) }
    val lens by lazy { Program(Shaders.LENS) }
    val main = Program(Shaders.MAIN)
    val blurA = target()
    val blurB = target()
    val near = target()
    val far = target()
    val soft = target()
    val out = target()
    val lutTexture = newTexture(GL_TEXTURE_3D)
    private val backTexture = newTexture(GL_TEXTURE_3D)
    private val lightTexture = newTexture(GL_TEXTURE_2D)
    private val skinTexture = newTexture(GL_TEXTURE_3D)
    private var lightKey: LightMap? = null
    private var lutKey: Lut? = null
    private var backKey: Lut? = null
    private var skinKey: Lut? = null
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
        uploadLut(Lut.IDENTITY, backTexture)
        uploadLut(Lut.IDENTITY, skinTexture)
        checkGl("init")
    }

    fun target(): Target {
        val fbo = IntArray(1).also { glGenFramebuffers(1, it, 0) }[0]
        return Target(newTexture(GL_TEXTURE_2D), fbo)
    }

    private fun uploadLut(lut: Lut, texture: Int = lutTexture) {
        glBindTexture(GL_TEXTURE_3D, texture)
        val n = Lut.SIZE
        glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB8, n, n, n, 0, GL_RGB, GL_UNSIGNED_BYTE, lut.buffer())
        when (texture) { lutTexture -> lutKey = lut; backTexture -> backKey = lut; else -> skinKey = lut }
    }

    private fun uploadLight(light: LightMap) {
        val values = ByteBuffer.allocateDirect(light.stops.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        values.put(light.stops).position(0)
        glBindTexture(GL_TEXTURE_2D, lightTexture)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R16F, light.width, light.height, 0, GL_RED, GL_FLOAT, values)
        lightKey = light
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

    /**
     * Faz os desfoques a partir da versão reduzida da foto e deixa o shader principal pronto para desenhar
     * uma imagem de [w] x [h]. Falta só ligar a foto na textura 0 e chamar o desenho.
     * [mask] separa a pessoa do fundo; sem ela (0) o tratamento de fundo é ignorado. [skin] diz onde há gente para proteger do filme.
     */
    fun develop(small: Int, sw: Int, sh: Int, w: Int, h: Int, look: Look, stock: Stock, mask: Int = 0, tick: Tick = Tick.STILL, light: LightMap? = null, skin: Int = 0): Program {
        glActiveTexture(GL_TEXTURE0)
        stock.lut?.let { if (it !== lutKey) uploadLut(it) }
        stock.back?.let { if (it !== backKey) uploadLut(it, backTexture) }
        val guard = stock.skin.takeIf { skin != 0 }
        if (guard != null && guard !== skinKey) uploadLut(guard, skinTexture)
        val long = max(sw, sh).toFloat()
        bright.use()
        bright.exposure(look, stock)
        pass(bright, small, blurA, sw, sh)
        blur(blurA, near, sw, sh, long * 0.022f)
        blur(near, far, sw, sh, long * 0.085f)

        val back = look.backdrop
        val mode = if (mask == 0 || back.mode == BackdropMode.FILM && stock.back == null) 0 else back.mode.ordinal
        if (mode == BackdropMode.BLUR.ordinal) {
            softProgram.use()
            softProgram.setInt("uMask", 5)
            glActiveTexture(GL_TEXTURE5); glBindTexture(GL_TEXTURE_2D, mask)
            pass(softProgram, small, blurA, sw, sh)
            // Duas passadas curtas dão um desfoque redondo, sem as cruzes de uma passada longa.
            val reach = long * (0.008f + 0.05f * back.amount)
            blur(blurA, soft, sw, sh, reach)
            blur(soft, soft, sw, sh, reach * 0.7f)
        }

        val p = main
        p.use()
        p.exposure(look, stock)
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
        p.set("uLeak", look[Param.LIGHT_LEAK] * tick.leak)
        p.set("uAberration", look[Param.ABERRATION])
        p.set("uDust", look[Param.DUST])
        p.set("uExpired", look[Param.EXPIRED])
        p.set("uBurn", look[Param.BURN])
        p.set("uPaper", look[Param.PAPER])
        p.set("uVhs", look[Param.VHS])
        p.set("uStrength", stock.strength)
        p.set("uMono", stock.mono)
        p.setInt("uBackMode", mode)
        p.set("uBackAmount", back.amount)
        p.setInt("uLeakStyle", look.leakStyle)
        p.setInt("uImage", 0)
        p.setInt("uNear", 1)
        p.setInt("uFar", 2)
        p.setInt("uLut", 3)
        p.setInt("uLutBack", 4)
        p.setInt("uMask", 5)
        p.setInt("uSoft", 6)
        p.setInt("uLight", 7)
        p.setInt("uSkinArea", 8)
        p.setInt("uLutSkin", 9)
        p.set("uSkin", if (guard == null) 0f else look[Param.SKIN])
        p.set("uLighted", if (light == null) 0f else 1f)
        if (light != null && light !== lightKey) uploadLight(light)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, near.texture)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, far.texture)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_3D, lutTexture)
        glActiveTexture(GL_TEXTURE4); glBindTexture(GL_TEXTURE_3D, backTexture)
        glActiveTexture(GL_TEXTURE5); glBindTexture(GL_TEXTURE_2D, mask)
        glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, soft.texture)
        glActiveTexture(GL_TEXTURE7); glBindTexture(GL_TEXTURE_2D, lightTexture)
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, skin)
        glActiveTexture(GL_TEXTURE9); glBindTexture(GL_TEXTURE_3D, skinTexture)
        glActiveTexture(GL_TEXTURE0)
        p.set("uFlipY", 0f)
        p.setInt("uGrainSeed", tick.seed(Param.GRAIN) + tick.grain)
        p.setInt("uDustSeed", tick.seed(Param.DUST) + tick.dust)
        p.setInt("uLeakSeed", tick.seed(Param.LIGHT_LEAK))
        p.setInt("uStainSeed", tick.seed(Param.EXPIRED))
        p.setInt("uBurnSeed", tick.seed(Param.BURN))
        p.setInt("uPaperSeed", tick.seed(Param.PAPER))
        p.set("uDrift", tick.driftX, tick.driftY)
        p.set("uSource", 0f, 0f, 1f, 1f)
        p.set("uTile", 0f, 0f, 1f, 1f)
        return p
    }

    /** Volta ao shader que [develop] deixou pronto. */
    fun again() = main.use()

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
        checkGl("render")
        pixels.position(0).limit(bytes)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(pixels)
            setHasAlpha(false)
        }
    }
}

internal class Program(fragment: String) {
    private val id = glCreateProgram()
    private val locations = HashMap<String, Int>()

    init {
        val shaders = listOf(compile(GL_VERTEX_SHADER, Shaders.VERTEX), compile(GL_FRAGMENT_SHADER, fragment))
        shaders.forEach { glAttachShader(id, it) }
        glBindAttribLocation(id, 0, "aPos")
        glLinkProgram(id)
        val ok = IntArray(1).also { glGetProgramiv(id, GL_LINK_STATUS, it, 0) }[0]
        if (ok == 0) throw GlRenderer.GlException("link: ${glGetProgramInfoLog(id)}")
        shaders.forEach { glDeleteShader(it) }
    }

    private fun compile(type: Int, code: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, code)
        glCompileShader(shader)
        val ok = IntArray(1).also { glGetShaderiv(shader, GL_COMPILE_STATUS, it, 0) }[0]
        if (ok == 0) throw GlRenderer.GlException("shader: ${glGetShaderInfoLog(shader)}")
        return shader
    }

    private fun at(name: String) = locations.getOrPut(name) { glGetUniformLocation(id, name) }
    fun use() = glUseProgram(id)
    fun setInt(name: String, v: Int) = glUniform1i(at(name), v)
    fun setMatrix(name: String, m: FloatArray) = glUniformMatrix4fv(at(name), 1, false, m, 0)
    fun set(name: String, x: Float) = glUniform1f(at(name), x)
    fun set(name: String, x: Float, y: Float) = glUniform2f(at(name), x, y)
    fun set(name: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(at(name), x, y, z, w)
    fun exposure(look: Look, stock: Stock) {
        val g = look.glass
        set("uGlass", g.red, g.green, g.blue, if (g == Glass.NONE) 0f else stock.mono.coerceIn(0f, 1f))
        set("uExposure", look[Param.EXPOSURE])
        set("uTemperature", look[Param.TEMPERATURE])
        set("uTint", look[Param.TINT])
    }
}

/** [window]: permite também desenhar em uma superfície da tela, além do modo fora da tela. */
internal class Egl(window: Boolean = false) {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val surface: EGLSurface

    init {
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw GlRenderer.GlException("eglInitialize")
        val configs = arrayOfNulls<EGLConfig>(1)
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT or if (window) EGL14.EGL_WINDOW_BIT else 0,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
        )
        // Com janela, prefere uma configuração que também sirva para o codificador de vídeo.
        if (window) EGL14.eglChooseConfig(display, attributes.dropLast(1).toIntArray() + intArrayOf(EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE), 0, configs, 0, 1, IntArray(1), 0)
        if (configs[0] == null) EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, IntArray(1), 0)
        config = configs[0] ?: throw GlRenderer.GlException("OpenGL ES 3.0 indisponível")
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        surface = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        makeCurrent()
    }

    fun makeCurrent() {
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw GlRenderer.GlException("eglMakeCurrent")
    }

    fun windowSurface(target: Surface): EGLSurface {
        val created = EGL14.eglCreateWindowSurface(display, config, target, intArrayOf(EGL14.EGL_NONE), 0)
        if (created == null || created == EGL14.EGL_NO_SURFACE) throw GlRenderer.GlException("eglCreateWindowSurface")
        return created
    }

    fun makeCurrent(window: EGLSurface) {
        if (!EGL14.eglMakeCurrent(display, window, window, context)) throw GlRenderer.GlException("eglMakeCurrent")
    }

    fun swap(window: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, window)

    /** Marca o instante do quadro no vídeo, em nanossegundos. */
    fun stamp(window: EGLSurface, nanos: Long) = EGLExt.eglPresentationTimeANDROID(display, window, nanos)

    fun destroy(window: EGLSurface) {
        makeCurrent()
        EGL14.eglDestroySurface(display, window)
    }

    fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
    }
}

internal fun newTexture(type: Int): Int {
    val id = IntArray(1).also { glGenTextures(1, it, 0) }[0]
    glBindTexture(type, id)
    glTexParameteri(type, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(type, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(type, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(type, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    glTexParameteri(type, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
    return id
}

internal fun checkGl(where: String) {
    val error = glGetError()
    if (error != GL_NO_ERROR) throw GlRenderer.GlException("$where: erro GL 0x${error.toString(16)}")
}
