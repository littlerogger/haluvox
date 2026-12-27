package com.littlerogger.haluvox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.Clip
import com.littlerogger.haluvox.render.LiveRenderer
import com.littlerogger.haluvox.render.OpticalPrinter
import com.littlerogger.haluvox.render.Rhythm
import com.littlerogger.haluvox.render.Sound
import com.littlerogger.haluvox.render.Transfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import kotlin.math.abs

/**
 * Vídeos da galeria passados para filme. Os de teste têm quatro quadrantes: vermelho, verde, azul e cinza (no alto à
 * esquerda, no alto à direita, embaixo à esquerda, embaixo à direita), e um segundo e meio depois do começo o cinza vira branco.
 */
@RunWith(AndroidJUnit4::class)
class VideoFilmTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val library = Library(context)
    private val printer = OpticalPrinter(context)

    private fun clip(name: String): Clip {
        val file = File(context.cacheDir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> file.outputStream().use { i.copyTo(it) } }
        return Clip.open(context, Uri.fromFile(file))
    }

    private fun print(clip: Clip, from: Long, to: Long, look: Look = Look(), rhythm: Rhythm = Rhythm.FILMED, sound: Boolean = true, side: Int = 1280): File = runBlocking {
        val target = File(context.cacheDir, "pronto.mp4").apply { delete() }
        var last = 0f
        printer.print(OpticalPrinter.Job(clip, from, to, look, Chance(3), rhythm, sound, side), library.stock(look), target) { p -> assertTrue("$p depois de $last", p >= last); last = p }
        assertTrue("parou em $last", last > 0.9f)
        target
    }

    private class Facts(val times: List<Long>, val sound: List<Long>, val format: MediaFormat)

    private fun facts(file: File): Facts {
        fun times(kind: String): Pair<List<Long>, MediaFormat?> {
            val reader = MediaExtractor()
            try {
                reader.setDataSource(file.path)
                val track = (0 until reader.trackCount).firstOrNull { reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith(kind) } ?: return emptyList<Long>() to null
                reader.selectTrack(track)
                val out = ArrayList<Long>()
                while (reader.sampleTime >= 0) { out += reader.sampleTime; reader.advance() }
                return out.sorted() to reader.getTrackFormat(track)
            } finally { reader.release() }
        }
        val (video, format) = times("video/")
        return Facts(video, times("audio/").first, format!!)
    }

    private fun frame(file: File, millis: Long): Bitmap = MediaMetadataRetriever().let { r ->
        try { r.setDataSource(file.path); r.getFrameAtTime(millis * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false) } finally { r.release() }
    }

    private fun Bitmap.at(x: Float, y: Float) = getPixel((width * x).toInt(), (height * y).toInt())
    private fun near(what: String, color: Int, r: Int, g: Int, b: Int, slack: Int = 45) =
        assertTrue("$what: ${Integer.toHexString(color)}", abs(Color.red(color) - r) < slack && abs(Color.green(color) - g) < slack && abs(Color.blue(color) - b) < slack)

    private fun corners(image: Bitmap) {
        near("vermelho", image.at(0.25f, 0.25f), 200, 40, 40)
        near("verde", image.at(0.75f, 0.25f), 40, 160, 60)
        near("azul", image.at(0.25f, 0.75f), 40, 60, 200)
    }

    @Test fun cortaNoLugarCertoComOSomJunto() {
        val clip = clip("deitado.mp4")
        assertEquals(listOf(320, 240), listOf(clip.width, clip.height))
        assertEquals(Sound.KEPT, clip.sound)
        assertEquals(Transfer.SDR, clip.transfer)
        assertEquals(3000f, clip.millis.toFloat(), 80f)
        val out = print(clip, 1000, 2000)
        val facts = facts(out)
        assertEquals("30 quadros num segundo", 30f, facts.times.size.toFloat(), 2f)
        assertEquals(0L, facts.times.first())
        assertTrue("${facts.times.last()}", facts.times.last() in 900_000..1_000_000)
        assertTrue("som de ${facts.sound.first()} a ${facts.sound.last()}", facts.sound.first() < 30_000 && facts.sound.last() in 900_000..1_010_000)
        corners(frame(out, 0))
        // O cinza vira branco 1,5 s depois do começo do original: aqui, no meio.
        near("antes", frame(out, 350).at(0.75f, 0.75f), 128, 128, 128, 30)
        near("depois", frame(out, 700).at(0.75f, 0.75f), 240, 240, 240, 30)
    }

    @Test fun videoGravadoEmPeSaiEmPe() {
        val clip = clip("empe.mp4")
        assertEquals("os lados de quem assiste", listOf(240, 320), listOf(clip.width, clip.height))
        val out = print(clip, 0, 600)
        val image = frame(out, 100)
        assertTrue("${image.width}x${image.height}", image.height > image.width)
        corners(image)
    }

    @Test fun oFilmeEntraNoVideo() {
        val clip = clip("deitado.mp4")
        val mono = frame(print(clip, 0, 400, Look(library.catalog.byId("kodak_tri_x_400")!!.normal.lut)), 200)
        for ((x, y) in listOf(0.25f to 0.25f, 0.75f to 0.25f, 0.25f to 0.75f)) {
            val c = mono.at(x, y)
            assertTrue(Integer.toHexString(c), maxOf(Color.red(c), Color.green(c), Color.blue(c)) - minOf(Color.red(c), Color.green(c), Color.blue(c)) < 12)
        }
    }

    @Test fun projetorPassaDezoitoQuadrosPorSegundo() {
        val out = facts(print(clip("deitado.mp4"), 0, 2000, rhythm = Rhythm.PROJECTOR))
        assertEquals(36f, out.times.size.toFloat(), 3f)
        assertTrue(out.sound.last() > 1_900_000)
    }

    @Test fun semSomQuandoAPessoaTira() {
        assertTrue(facts(print(clip("deitado.mp4"), 0, 500, sound = false)).sound.isEmpty())
    }

    @Test fun sessentaQuadrosViramTrinta() {
        val clip = clip("rapido.mp4")
        assertEquals(Sound.NONE, clip.sound)
        assertEquals(30f, facts(print(clip, 0, 1000)).times.size.toFloat(), 2f)
    }

    @Test fun pararNoMeioNaoTravaNemFinge() {
        val clip = clip("deitado.mp4")
        try {
            runBlocking {
                printer.print(OpticalPrinter.Job(clip, 0, 3000, Look(), Chance(), Rhythm.FILMED, true, 1280), library.stock(Look()), File(context.cacheDir, "parado.mp4")) { if (it > 0.2f) throw CancellationException("parou") }
            }
            fail("devia ter parado")
        } catch (e: CancellationException) {
            assertEquals("parou", e.message)
        }
        assertTrue("o próximo ainda funciona", print(clip, 0, 300).length() > 0)
    }

    /** A prévia: o vídeo toca em pé e com o filme, e parado ele ainda responde à troca de filme. */
    @Test fun aPreviaTocaEmPeETrocaDeFilmeParada() {
        val clip = clip("empe.mp4")
        val screen = ImageReader.newInstance(240, 320, PixelFormat.RGBA_8888, 3)
        val renderer = LiveRenderer()
        val player = MediaPlayer()
        /** A última imagem mostrada, quando [ok] aceitar. */
        fun wait(what: String, ok: (Bitmap) -> Boolean) {
            val end = SystemClock.uptimeMillis() + 60_000
            while (SystemClock.uptimeMillis() < end) {
                screen.acquireLatestImage()?.use { image ->
                    val plane = image.planes[0]
                    val wide = Bitmap.createBitmap(plane.rowStride / 4, 320, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(plane.buffer) }
                    if (ok(Bitmap.createBitmap(wide, 0, 0, 240, 320))) return
                }
                Thread.sleep(20)
            }
            fail("não aconteceu: $what")
        }
        fun red(c: Int) = Color.red(c) > 150 && Color.green(c) < 90
        fun grey(c: Int) = maxOf(Color.red(c), Color.green(c), Color.blue(c)) - minOf(Color.red(c), Color.green(c), Color.blue(c)) < 14
        try {
            renderer.setOutput(screen.surface, 240, 320)
            val surface = runBlocking { renderer.play(clip.width, clip.height, clip.transfer) }!!
            player.setDataSource(context, clip.uri)
            player.setSurface(surface)
            player.prepare()
            player.start()
            wait("vermelho no alto à esquerda, azul embaixo") { red(it.at(0.25f, 0.25f)) && Color.blue(it.at(0.25f, 0.75f)) > 150 }
            player.pause()
            Thread.sleep(600)
            while (screen.acquireLatestImage()?.close() != null) Unit
            val mono = Look(library.catalog.byId("kodak_tri_x_400")!!.normal.lut)
            renderer.setStyle(mono, library.stock(mono))
            wait("o filme novo com o vídeo parado") { grey(it.at(0.25f, 0.25f)) && grey(it.at(0.25f, 0.75f)) }
            renderer.setStyle(Look(), library.stock(Look()), millis = 300)
            wait("a fusão termina com o vídeo parado") { red(it.at(0.25f, 0.25f)) }
        } finally {
            player.release()
            renderer.close()
            screen.close()
        }
    }

    /** Os celulares novos filmam em HDR: sem converter, o vídeo sairia lavado. */
    @Test fun hdrViraUmVideoComumSemLavar() {
        val clip = clip("hdr.mp4")
        assertEquals(Transfer.HLG, clip.transfer)
        val out = try { print(clip, 0, 400) } catch (e: IOException) {
            assumeTrue("este aparelho não abre vídeo de 10 bits: ${e.message}", false)
            return
        }
        val image = frame(out, 200)
        val (white, grey, peak, black) = listOf(0.25f to 0.25f, 0.75f to 0.25f, 0.25f to 0.75f, 0.75f to 0.75f).map { (x, y) -> image.at(x, y) }
        android.util.Log.i("Haluvox", "HDR " + listOf(white, grey, peak, black).joinToString { Integer.toHexString(it) })
        near("branco", white, 225, 225, 225, 32)
        near("cinza", grey, 118, 118, 118, 30)
        assertTrue("o sol passa do branco", Color.green(peak) >= Color.green(white) + 5)
        near("preto", black, 0, 0, 0, 16)
    }

    @Test fun arquivoEstragadoAvisaEmVezDeFechar() {
        val file = File(context.cacheDir, "lixo.mp4").apply { writeBytes(ByteArray(5000) { it.toByte() }) }
        try { Clip.open(context, Uri.fromFile(file)); fail("abriu") } catch (_: IOException) { }
    }
}
