package com.littlerogger.haluvox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.littlerogger.haluvox.data.Darkroom
import com.littlerogger.haluvox.data.Envelope
import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.data.Motion
import com.littlerogger.haluvox.data.Projects
import com.littlerogger.haluvox.data.Recipe
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Light
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.render.Frames
import com.littlerogger.haluvox.render.GlRenderer
import com.littlerogger.haluvox.render.LightMap
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Source
import com.littlerogger.haluvox.render.Tick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** Partes da versão 3.1, no aparelho: acaso, vidro, luz do ampliador, bandeja e envelope. */
@RunWith(AndroidJUnit4::class)
class NegativeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val library = Library(context)
    private val renderer = GlRenderer()
    private val darkroom = Darkroom(context, renderer, library)

    private fun flat(w: Int, h: Int, color: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    private fun jpeg(bitmap: Bitmap, name: String) = File(context.cacheDir, name).also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
    private fun gray(c: Int) = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
    private suspend fun render(source: Bitmap, look: Look, chance: Chance = Chance(), light: LightMap? = null) =
        renderer.render(Source(source), look, library.stock(look), Tick(chance), light)
    private fun distance(a: Bitmap, b: Bitmap): Float { val p = Photos.pixels(a); val q = Photos.pixels(b); return p.indices.sumOf { abs(gray(p[it]) - gray(q[it])) } / p.size.toFloat() }

    @Test fun cadaNegativoTemOSeuAcaso() = runBlocking {
        val photo = flat(500, 400, Color.rgb(120, 110, 100))
        for (p in Chance.DRAWN + Param.GRAIN) {
            val look = Look().with(p, 0.8f)
            val one = render(photo, look, Chance(37))
            assertEquals("$p repete", 0f, distance(one, render(photo, look, Chance(37))), 0f)
            assertTrue("$p varia", distance(one, render(photo, look, Chance(38))) > 0.05f)
            if (p in Chance.DRAWN) assertTrue("$p de novo", distance(one, render(photo, look, Chance(37).turned(p))) > 0.05f)
        }
    }

    @Test fun vidroVermelhoEscureceOCeuEDeixaOCinza() = runBlocking {
        val film = library.catalog.byId("ilford_fp4_plus_125")!!
        val base = Look(lut = film.normal.lut)
        suspend fun tone(color: Int, glass: Glass) = gray(render(flat(64, 64, color), base.copy(glass = glass)).getPixel(32, 32))
        val sky = Color.rgb(70, 130, 210); val leaf = Color.rgb(80, 140, 50); val skin = Color.rgb(205, 150, 125); val mid = Color.rgb(128, 128, 128)
        assertTrue(tone(sky, Glass.RED) < tone(sky, Glass.ORANGE) && tone(sky, Glass.ORANGE) < tone(sky, Glass.YELLOW) && tone(sky, Glass.YELLOW) < tone(sky, Glass.NONE))
        assertTrue(tone(leaf, Glass.GREEN) > tone(leaf, Glass.NONE))
        assertTrue(tone(skin, Glass.RED) > tone(skin, Glass.NONE))
        for (g in Glass.entries) assertTrue("cinza $g", abs(tone(mid, g) - tone(mid, Glass.NONE)) <= 2)
        val color = Look(lut = library.catalog.byId("kodak_portra_400")!!.normal.lut)
        assertEquals(0f, distance(render(flat(64, 64, sky), color), render(flat(64, 64, sky), color.copy(glass = Glass.RED))), 0f)
    }

    @Test fun queimarEscureceSoOndeODedoFicou() = runBlocking {
        val photo = flat(800, 600, Color.rgb(140, 140, 140))
        val lights = listOf(Light(listOf(0.25f, 0.5f, -1f), 0.1f), Light(listOf(0.75f, 0.5f, 1f), 0.1f))
        val plain = render(photo, Look())
        val lit = render(photo, Look(), light = LightMap.of(lights, 800, 600, Geometry()))
        assertTrue(gray(lit.getPixel(200, 300)) < gray(plain.getPixel(200, 300)) - 25)
        assertTrue(gray(lit.getPixel(600, 300)) > gray(plain.getPixel(600, 300)) + 25)
        assertEquals(gray(plain.getPixel(400, 20)), gray(lit.getPixel(400, 20)))
        // Girada e cortada, a luz continua no mesmo lugar da cena: a esquerda da foto fica em cima.
        val turned = Geometry(quarterTurns = 1, crop = Crop(0f, 0f, 1f, 0.5f))
        val (w, h) = Photos.outputSize(800, 600, turned)
        val map = LightMap.of(lights, 800, 600, turned)!!
        assertEquals(600 to 400, w to h)
        assertTrue(map.stops[map.height / 2 * map.width + map.width / 2] < -0.9f)
        assertTrue(map.stops.none { it > 0.05f })
    }

    @Test fun luzNaoDeixaEmendaNosBlocos() = runBlocking {
        val photo = flat(2600, 1200, Color.rgb(140, 140, 140))
        val out = render(photo, Look(), light = LightMap.of(listOf(Light(listOf(0.787f, 0.5f, -1f), 0.2f)), 2600, 1200, Geometry()))
        for (x in 2030..2065) assertTrue("x=$x", abs(gray(out.getPixel(x, 600)) - gray(out.getPixel(x + 1, 600))) <= 2)
    }

    /**
     * Lê o quadro direto do desenho: o decodificador do emulador erra ao procurar quadros no meio do vídeo.
     * No emulador do Android 12, sem dizer que a GPU também usa a imagem, a leitura devolve outra textura.
     */
    @Test fun fotoSaiDaBandeja() = runBlocking {
        val photo = flat(480, 320, Color.rgb(60, 90, 140))
        suspend fun frame(instant: Boolean, time: Float): Int {
            val reader = if (Build.VERSION.SDK_INT < 29) ImageReader.newInstance(480, 320, PixelFormat.RGBX_8888, 2)
            else ImageReader.newInstance(480, 320, PixelFormat.RGBX_8888, 2, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_CPU_READ_OFTEN)
            try {
                renderer.tray(reader.surface, 480, 320, 1, 24, photo, instant) { time }
                for (i in 1..500) {
                    reader.acquireNextImage()?.use { image ->
                        val plane = image.planes[0]
                        val at = 160 * plane.rowStride + 240 * plane.pixelStride
                        return Color.rgb(plane.buffer.get(at).toInt() and 0xFF, plane.buffer.get(at + 1).toInt() and 0xFF, plane.buffer.get(at + 2).toInt() and 0xFF)
                    }
                    Thread.sleep(20)
                }
                throw AssertionError("nenhum quadro")
            } finally {
                reader.close()
            }
        }
        for (instant in listOf(false, true)) {
            val a = frame(instant, 0f); val b = frame(instant, 1f)
            if (instant) assertTrue("véu ${Integer.toHexString(a)}", gray(a) > 160)
            else assertTrue("luz vermelha ${Integer.toHexString(a)}", Color.red(a) > 120 && Color.blue(a) < 70)
            assertTrue("pronta ${Integer.toHexString(b)}", abs(Color.red(b) - 60) <= 1 && abs(Color.green(b) - 90) <= 1 && abs(Color.blue(b) - 140) <= 1)
        }
    }

    @Test fun videoDaBandejaTemSeteSegundos() = runBlocking {
        val photo = jpeg(flat(240, 160, Color.rgb(60, 90, 140)), "bandeja.jpg")
        val movie = File(context.cacheDir, "bandeja.mp4")
        darkroom.movie(photo, EditState(), Motion.TRAY, movie) { }
        val length = MediaMetadataRetriever().use { it.setDataSource(movie.path); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt() }
        assertTrue("$length ms", length in 6700..7300)
        movie.delete()
        Unit
    }

    @Test fun bordaDoFilmeTemONumeroDoNegativo() {
        val photo = flat(600, 400, Color.GRAY)
        fun strip(seed: Int) = Frames.apply(photo, Look(frame = FrameStyle.FILM_STRIP), LocalDate.of(2024, 5, 1), seed, "KODAK TRI-X 400")
        assertTrue(distance(strip(4), strip(5)) > 0f)
    }

    private fun projects() = Projects(context)

    @Test fun envelopeGuardaEDevolveTudo() = runBlocking {
        val projects = projects().also { it.load() }
        val own = library.store(Lut.IDENTITY, "Meu filtro")
        library.update { it.copy(customFilms = it.customFilms + own, recipes = it.recipes + Recipe("r1", "Praia", Look(lut = own.id)), favorites = it.favorites + own.id) }
        val id = projects.create(jpeg(flat(300, 200, Color.RED), "envelope.jpg"))
        val edit = EditState(Look(lut = own.id, glass = Glass.GREEN).with(Param.GRAIN, 0.4f), chance = Chance(99))
        projects.save(id, edit, "Praia", draft = false, output = Uri.parse("content://media/external/images/media/7"))
        projects.picture(id, edit, flat(60, 40, Color.RED))
        val date = LocalDate.of(2019, 3, 8)
        projects.photo(id).setLastModified(date.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        val bytes = ByteArrayOutputStream().also { Envelope(context, projects, library).write(it) }.toByteArray()

        // Um envelope aberto duas vezes não duplica nem troca nada.
        assertEquals(0, Envelope(context, projects, library).read(bytes.inputStream()).added)

        projects.delete(listOf(id))
        library.delete(own)
        library.update { it.copy(customFilms = it.customFilms - own, recipes = it.recipes.filter { r -> r.id != "r1" }, favorites = it.favorites - own.id) }
        val back = projects()
        assertEquals(1, Envelope(context, back, library).read(bytes.inputStream()).added)
        assertEquals(edit, back.edit(id))
        val project = back.list.value.first { it.id == id }
        assertEquals(listOf("content://media/external/images/media/7"), project.outputs)
        assertEquals("Praia", project.film)
        assertEquals(date, Exporter.photoDate(back.photo(id)))
        assertEquals("Praia", library.state.value.recipes.single { it.id == "r1" }.name)
        assertTrue(own.id in library.state.value.favorites && library.lut(own.id) != null)

        // De outro celular, os endereços da galeria não valem.
        back.delete(listOf(id))
        val foreign = ByteArrayOutputStream()
        ZipOutputStream(foreign).use { zip ->
            java.util.zip.ZipInputStream(bytes.inputStream()).use { from ->
                while (true) {
                    val e = from.nextEntry ?: break
                    zip.putNextEntry(ZipEntry(e.name))
                    val content = from.readBytes()
                    zip.write(if (e.name == "haluvox.json") org.json.JSONObject(content.decodeToString()).put("device", "outro").toString().toByteArray() else content)
                    zip.closeEntry()
                }
            }
        }
        assertEquals(1, Envelope(context, back, library).read(foreign.toByteArray().inputStream()).added)
        assertEquals(emptyList<String>(), back.list.value.first { it.id == id }.outputs)

        back.delete(listOf(id))
        library.delete(own)
        library.update { it.copy(customFilms = it.customFilms.filter { f -> f.id != own.id }, recipes = it.recipes.filter { r -> r.id != "r1" }, favorites = it.favorites - own.id) }
    }

    @Test fun envelopeEstragadoNaoMexeEmNada() = runBlocking {
        val projects = projects().also { it.load() }
        val before = projects.list.value.size
        val id = projects.create(jpeg(flat(900, 700, Color.BLUE), "cortado.jpg"))
        projects.save(id, EditState(Look(dateStamp = true)), "Sem filme", draft = false)
        val whole = ByteArrayOutputStream().also { Envelope(context, projects, library).write(it) }.toByteArray()
        projects.delete(listOf(id))
        val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { it.putNextEntry(ZipEntry("outra.txt")); it.write(1); it.closeEntry() } }.toByteArray()
        for (bad in listOf(ByteArray(0), "não é zip".toByteArray(), zip, whole.copyOf(whole.size / 2))) {
            try {
                Envelope(context, projects, library).read(bad.inputStream())
                fail("deveria recusar")
            } catch (_: IllegalArgumentException) {
            } catch (_: IOException) {
            }
            assertEquals(before, projects.list.value.size)
            assertNull(projects.list.value.find { it.id == id })
        }
    }
}
