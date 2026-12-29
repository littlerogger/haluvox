package com.littlerogger.haluvox.smart

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.render.Hues
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.tr
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Põe cor em foto preto e branco. A IA é a única que não vem no app: a pessoa a baixa quando quiser usar. */
class Painter(context: Context, private val engine: Engine) {
    /** [missing]: ainda não foi baixada. Senão, falta memória neste momento. */
    class Unable(missing: Boolean, cause: Throwable? = null) : IOException(tr(if (missing) R.string.paint_missing else R.string.paint_no_room), cause)

    private val shelf = File(context.cacheDir, "cores")

    /** Pinta [photo] vendo [guide], a foto de trabalho já consertada. [name] identifica o negativo. */
    suspend fun paint(photo: Bitmap, guide: Bitmap, name: String, amount: Float): Bitmap = withContext(Dispatchers.Default) {
        val file = File(shelf, MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(16).joinToString("") { "%02x".format(it) })
        val hues = read(file) ?: imagine(guide).also { write(file, it) }
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        for (top in 0 until out.height step STEP) {
            val n = min(STEP, out.height - top)
            val pixels = IntArray(w * n).also { out.getPixels(it, 0, w, 0, top, w, n) }
            hues.apply(pixels, w, out.height, top, amount)
            out.setPixels(pixels, 0, w, 0, top, w, n)
        }
        out
    }

    private suspend fun imagine(guide: Bitmap): Hues {
        if (!engine.has(Brain.PAINT)) throw Unable(missing = true)
        if (!engine.fits(Brain.PAINT)) throw Unable(missing = false)
        val seen = Hues.grey(Photos.pixels(Photos.square(guide, Hues.SIDE)))
        return try {
            // A placa de vídeo às vezes devolve tudo zero: seria uma foto que continua cinza sem ninguém saber por quê.
            Hues.of(engine.run(Brain.PAINT, listOf(seen)) { (ab) -> ab.all { abs(it) < 260f } && ab.any { abs(it) > 0.5f } }[0])
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw Unable(missing = false, e)
        } catch (e: OutOfMemoryError) {
            throw Unable(missing = false, e)
        }
    }

    private fun read(file: File): Hues? = try {
        if (file.length() != 2L * Hues.SIDE * Hues.SIDE) null else Hues.of(file.readBytes()).also { file.setLastModified(System.currentTimeMillis()) }
    } catch (_: IOException) { null }

    private fun write(file: File, hues: Hues) = try {
        shelf.mkdirs()
        shelf.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT - 1)?.forEach { it.delete() }
        file.writeBytes(hues.bytes)
    } catch (e: IOException) {
        Log.w("Haluvox", "cores não guardadas", e) // só custa imaginar de novo
        Unit
    }

    private companion object {
        const val STEP = 1024
        const val KEPT = 40
    }
}
