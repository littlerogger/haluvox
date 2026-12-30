package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.opengl.EGLSurface
import android.view.Surface
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Look
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Foto pronta para renderizar (geometria já aplicada). As texturas são criadas sob demanda pelo [GlRenderer].
 * [mask] é clara na pessoa e escura no fundo, com o mesmo enquadramento e qualquer tamanho; [skin] é clara onde há pele a proteger.
 */
class Source(val bitmap: Bitmap, val mask: Bitmap? = null, val skin: Bitmap? = null) {
    internal var context = -1
    internal var maskTexture = 0
    internal var skinTexture = 0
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
    private var gl: GlState? = null
    private var generation = 0

    suspend fun render(source: Source, look: Look, lut: Lut?): Bitmap = render(source, look, Stock.plain(lut, look.strength))

    suspend fun render(source: Source, look: Look, stock: Stock, tick: Tick = Tick.STILL, light: LightMap? = null, onProgress: (Float) -> Unit = {}): Bitmap = withContext(dispatcher) {
        try {
            draw(source, look, stock, tick, light, onProgress)
        } catch (e: GlException) {
            // O sistema pode descartar o contexto (ex.: depois de suspender). Recria e tenta uma vez.
            destroy()
            draw(source, look, stock, tick, light, onProgress)
        }
    }

    /** Desenha [count] quadros feitos por [frame] na superfície de um codificador de vídeo. */
    suspend fun film(surface: Surface, width: Int, height: Int, count: Int, fps: Int, frame: suspend (Int) -> Bitmap) =
        reel(surface, width, height, count, fps) { i ->
            val bitmap = frame(i)
            val draw: (GlState) -> Unit = { s ->
                val texture = texture(bitmap)
                s.copy.use()
                s.copy.set("uFlipY", 1f)
                s.copy.setInt("uImage", 0)
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
                glDeleteTextures(1, intArrayOf(texture), 0)
                bitmap.recycle()
            }
            draw
        }

    /** A [picture] pronta surgindo no papel; [time] dá o ponto da revelação (0 a 1) de cada quadro. */
    suspend fun tray(surface: Surface, width: Int, height: Int, count: Int, fps: Int, picture: Bitmap, instant: Boolean, time: (Int) -> Float) {
        var texture = 0
        try {
            reel(surface, width, height, count, fps) { i ->
                { s ->
                    if (texture == 0) texture = texture(picture)
                    glBindTexture(GL_TEXTURE_2D, texture)
                    s.tray.use()
                    s.tray.set("uFlipY", 1f)
                    s.tray.setInt("uImage", 0)
                    s.tray.set("uTime", time(i))
                    s.tray.set("uInstant", if (instant) 1f else 0f)
                    s.tray.set("uAspect", width / height.toFloat())
                    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
                }
            }
        } finally {
            withContext(NonCancellable + dispatcher) { if (texture != 0) glDeleteTextures(1, intArrayOf(texture), 0) }
        }
    }

    private suspend fun reel(surface: Surface, width: Int, height: Int, count: Int, fps: Int, frame: suspend (Int) -> (GlState) -> Unit) {
        var window: EGLSurface? = null
        try {
            for (i in 0 until count) {
                val draw = frame(i)
                withContext(dispatcher) {
                    val s = state()
                    val target = window ?: s.egl.windowSurface(surface).also { window = it }
                    s.egl.makeCurrent(target)
                    glActiveTexture(GL_TEXTURE0)
                    glBindFramebuffer(GL_FRAMEBUFFER, 0)
                    glViewport(0, 0, width, height)
                    draw(s)
                    s.egl.stamp(target, i * 1_000_000_000L / fps)
                    s.egl.swap(target)
                    s.egl.makeCurrent()
                }
            }
        } finally {
            withContext(NonCancellable + dispatcher) { window?.let { gl?.egl?.destroy(it) } }
        }
    }

    /**
     * [photo] vista por uma lente aberta: nítida onde [depth] é igual a [focus], e cada vez mais desfocada para longe dali.
     * [open] vai de 0 a 1. O raio do desfoque acompanha o tamanho da foto: a prévia e a exportação saem iguais.
     */
    suspend fun lens(photo: Bitmap, depth: Depth, focus: Float, open: Float): Bitmap = withContext(dispatcher) {
        try { blur(photo, depth, focus, open) } catch (e: GlException) { destroy(); blur(photo, depth, focus, open) }
    }

    private fun blur(photo: Bitmap, depth: Depth, focus: Float, open: Float): Bitmap {
        val s = state()
        s.egl.makeCurrent()
        val w = photo.width; val h = photo.height
        val reach = max(w, h) * WIDEST * open
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        glActiveTexture(GL_TEXTURE1)
        val map = newTexture(GL_TEXTURE_2D)
        val values = ByteBuffer.allocateDirect(depth.near.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(depth.near).position(0) }
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R16F, depth.w, depth.h, 0, GL_RED, GL_FLOAT, values)
        val p = s.lens
        try {
            p.use()
            p.setInt("uImage", 0); p.setInt("uDepth", 1)
            p.set("uFlipY", 0f)
            p.set("uSize", w.toFloat(), h.toFloat())
            p.set("uFocus", focus)
            p.set("uReach", reach)
            p.set("uLod", max(0f, log2(2 * reach / sqrt(80f) * 0.9f)))
            // Blocos pequenos: num celular simples, um desenho longo demais faria o sistema derrubar a placa de vídeo.
            val margin = reach.roundToInt() + 8
            for (tile in tiles(w, h, min(MAX_TILE, LENS_TILE + 2 * margin), margin)) {
                val block = Bitmap.createBitmap(photo, tile.srcX, tile.srcY, tile.srcW, tile.srcH)
                glActiveTexture(GL_TEXTURE0)
                val tex = texture(block)
                if (block !== photo) block.recycle()
                glGenerateMipmap(GL_TEXTURE_2D)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
                p.set("uSource", tile.srcX / w.toFloat(), tile.srcY / h.toFloat(), tile.srcW / w.toFloat(), tile.srcH / h.toFloat())
                p.set("uTile", tile.x / w.toFloat(), tile.y / h.toFloat(), tile.w / w.toFloat(), tile.h / h.toFloat())
                val piece = s.drawAndRead(tile.w, tile.h)
                canvas.drawBitmap(piece, tile.x.toFloat(), tile.y.toFloat(), null)
                piece.recycle()
                glDeleteTextures(1, intArrayOf(tex), 0)
            }
        } finally {
            glDeleteTextures(1, intArrayOf(map), 0)
            glActiveTexture(GL_TEXTURE0)
        }
        return out
    }

    suspend fun release(source: Source) = withContext(dispatcher) {
        if (gl != null && source.context == generation) {
            glDeleteTextures(4, intArrayOf(source.texture, source.small, source.maskTexture, source.skinTexture), 0)
        }
        source.context = -1
    }

    private fun destroy() {
        gl?.egl?.close()
        gl = null
    }

    private fun state(): GlState {
        gl?.let { return it }
        generation++
        return GlState(Egl(window = true)).also { gl = it }
    }

    private fun draw(source: Source, look: Look, stock: Stock, tick: Tick, light: LightMap?, onProgress: (Float) -> Unit): Bitmap {
        val s = state()
        s.egl.makeCurrent()
        val bmp = source.bitmap
        val w = bmp.width
        val h = bmp.height
        prepare(source)
        val sw = source.smallWidth
        val sh = source.smallHeight
        val p = s.develop(source.small, sw, sh, w, h, look, stock, source.maskTexture, tick, light, source.skinTexture)

        if (source.texture != 0) {
            glBindTexture(GL_TEXTURE_2D, source.texture)
            return s.drawAndRead(w, h)
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val tiles = tiles(w, h, MAX_TILE, MARGIN)
        tiles.forEachIndexed { i, tile ->
            val block = Bitmap.createBitmap(bmp, tile.srcX, tile.srcY, tile.srcW, tile.srcH)
            val tex = texture(block)
            if (block !== bmp) block.recycle()
            p.set("uSource", tile.srcX / w.toFloat(), tile.srcY / h.toFloat(), tile.srcW / w.toFloat(), tile.srcH / h.toFloat())
            p.set("uTile", tile.x / w.toFloat(), tile.y / h.toFloat(), tile.w / w.toFloat(), tile.h / h.toFloat())
            val piece = s.drawAndRead(tile.w, tile.h)
            canvas.drawBitmap(piece, tile.x.toFloat(), tile.y.toFloat(), null)
            piece.recycle()
            glDeleteTextures(1, intArrayOf(tex), 0)
            onProgress((i + 1f) / tiles.size)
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
        source.maskTexture = source.mask?.let(::texture) ?: 0
        source.skinTexture = source.skin?.let(::texture) ?: 0
        source.context = generation
    }

    private fun texture(bmp: Bitmap): Int {
        val id = newTexture(GL_TEXTURE_2D)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
        checkGl("upload")
        return id
    }

    class GlException(message: String) : RuntimeException(message)

    companion object {
        const val MAX_TILE = 2048 // mínimo garantido pelo OpenGL ES 3.0
        const val MARGIN = 112    // cobre aberração, VHS e nitidez nas bordas de cada bloco
        private const val SMALL = 512
        private const val WIDEST = 0.022f // o maior disco de desfoque, em fração do lado maior
        private const val LENS_TILE = 768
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
