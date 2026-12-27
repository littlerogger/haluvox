package com.littlerogger.haluvox.render

import android.graphics.SurfaceTexture
import android.hardware.DataSpace
import android.media.MediaFormat
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.os.Build
import com.littlerogger.haluvox.lut.Stock
import com.littlerogger.haluvox.model.Look
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A janela por onde cada quadro passa antes de receber o filme, na câmera ao vivo e nos vídeos: põe a imagem de pé,
 * recorta e prepara a versão reduzida que o shader principal usa nos desfoques.
 */
internal class Gate(val state: GlState) {
    private val copy = Program(Shaders.CAMERA)
    private val frame = state.target()
    val small = state.target()

    /** Recebe o quadro que está em [texture]; [matrix] leva um ponto da saída de [w] x [h] ao ponto dele. */
    fun take(texture: Int, matrix: FloatArray, w: Int, h: Int, transfer: Transfer = Transfer.SDR) {
        copy.use()
        copy.setMatrix("uMatrix", matrix)
        copy.setInt("uImage", 0)
        copy.setInt("uTransfer", transfer.ordinal)
        frame.resize(w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, frame.fbo)
        glViewport(0, 0, w, h)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)

        val scale = min(1f, SMALL / max(w, h).toFloat())
        val sw = max(1, (w * scale).roundToInt())
        val sh = max(1, (h * scale).roundToInt())
        small.resize(sw, sh)
        glBindFramebuffer(GL_READ_FRAMEBUFFER, frame.fbo)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, small.fbo)
        glBlitFramebuffer(0, 0, w, h, 0, 0, sw, sh, GL_COLOR_BUFFER_BIT, GL_LINEAR)
    }

    /** Desenha o quadro recebido, com [look], na superfície atual. [share] < 1 mistura com o que já está nela. */
    fun paint(look: Look, stock: Stock, tick: Tick, share: Float = 1f) {
        val w = frame.width
        val h = frame.height
        val p = state.develop(small.texture, small.width, small.height, w, h, look, stock, tick = tick)
        p.set("uFlipY", 1f)
        glBindTexture(GL_TEXTURE_2D, frame.texture)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, w, h)
        if (share < 1f) {
            glEnable(GL_BLEND)
            glBlendColor(0f, 0f, 0f, share)
            glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glDisable(GL_BLEND)
    }

    private companion object { const val SMALL = 512f }
}

/** Como a luz está escrita no vídeo. Os celulares novos gravam em HDR, que sem conversão fica pálido na tela e no filme. A ordem é a do shader. */
enum class Transfer {
    SDR, HLG, PQ;

    companion object {
        fun of(format: MediaFormat): Transfer = when (if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else 0) {
            MediaFormat.COLOR_TRANSFER_HLG -> HLG
            MediaFormat.COLOR_TRANSFER_ST2084 -> PQ
            else -> SDR
        }
    }

    /** O que chegou de fato em [frames]: há aparelhos que já convertem sozinhos. Antes do Android 13 vale o que o arquivo diz. */
    internal fun seen(frames: SurfaceTexture): Transfer {
        if (this == SDR || Build.VERSION.SDK_INT < 33) return this
        return when (DataSpace.getTransfer(frames.dataSpace)) {
            DataSpace.TRANSFER_HLG -> HLG
            DataSpace.TRANSFER_ST2084 -> PQ
            DataSpace.TRANSFER_UNSPECIFIED -> this
            else -> SDR
        }
    }
}

/** Textura que recebe quadros da câmera ou de um decodificador. */
internal fun externalTexture(): Int {
    val texture = IntArray(1).also { glGenTextures(1, it, 0) }[0]
    glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
    for ((name, value) in listOf(
        GL_TEXTURE_MIN_FILTER to GL_LINEAR, GL_TEXTURE_MAG_FILTER to GL_LINEAR,
        GL_TEXTURE_WRAP_S to GL_CLAMP_TO_EDGE, GL_TEXTURE_WRAP_T to GL_CLAMP_TO_EDGE,
    )) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name, value)
    return texture
}
