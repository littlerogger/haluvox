package com.littlerogger.lensphoto.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.littlerogger.lensphoto.lut.Lut
import com.littlerogger.lensphoto.model.Look
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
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
    private var gl: GlState? = null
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

    private fun state(): GlState {
        gl?.let { return it }
        generation++
        return GlState(Egl()).also { gl = it }
    }

    private fun draw(source: Source, look: Look, lut: Lut?): Bitmap {
        val s = state()
        s.egl.makeCurrent()
        val bmp = source.bitmap
        val w = bmp.width
        val h = bmp.height
        prepare(source)
        val sw = source.smallWidth
        val sh = source.smallHeight
        val p = s.develop(source.small, sw, sh, w, h, look, lut)

        if (source.texture != 0) {
            glBindTexture(GL_TEXTURE_2D, source.texture)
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
        checkGl("upload")
        return id
    }

    class GlException(message: String) : RuntimeException(message)

    companion object {
        const val MAX_TILE = 2048 // mínimo garantido pelo OpenGL ES 3.0
        const val MARGIN = 72     // cobre aberração e nitidez nas bordas de cada bloco
        private const val SMALL = 512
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
