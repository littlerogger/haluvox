package com.littlerogger.haluvox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.littlerogger.haluvox.data.Darkroom
import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.render.GlRenderer
import com.littlerogger.haluvox.render.LiveRenderer
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Source
import com.littlerogger.haluvox.smart.SceneDetector
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class RenderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val library = Library(context)

    private fun gradient(w: Int, h: Int): Bitmap = Bitmap.createBitmap(
        IntArray(w * h) { Color.rgb(it % w * 255 / w, it / w * 255 / h, 255 - it % w * 255 / w) }, w, h, Bitmap.Config.ARGB_8888,
    )

    private fun difference(a: Int, b: Int) =
        maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

    @Test fun semEdicaoDevolveAFotoIgual() = runBlocking {
        val photo = gradient(300, 200)
        val out = Photos.pixels(GlRenderer().render(Source(photo), Look(), null))
        assertTrue(Photos.pixels(photo).zip(out.toList()).all { (a, b) -> difference(a, b) <= 2 })
    }

    /** O filme na GPU precisa bater com o LUT calculado na CPU, inclusive a ordem dos canais. */
    @Test fun filmeAplicaAsCoresDoLut() = runBlocking {
        val photo = gradient(200, 160)
        val lut = library.lut(library.catalog.byId("kodak_portra_400")!!.normal.lut)!!
        val out = GlRenderer().render(Source(photo), Look(lut = "x"), lut)
        fun channel(x: Int, y: Int, c: Int): Float {
            val p = photo.getPixel(x, y)
            val at = listOf(Color.red(p), Color.green(p), Color.blue(p)).map { it / 255f * 32 }
            var sum = 0f
            for (k in 0..7) {
                var w = 1f
                val i = IntArray(3) { a -> val bit = (k shr a) and 1; val f = at[a] - at[a].toInt(); w *= if (bit == 1) f else 1 - f; minOf(32, at[a].toInt() + bit) }
                sum += w * (lut.data[((i[2] * 33 + i[1]) * 33 + i[0]) * 3 + c].toInt() and 0xFF)
            }
            return sum
        }
        for (y in 3 until 160 step 13) for (x in 3 until 200 step 17) {
            val p = out.getPixel(x, y)
            listOf(Color.red(p), Color.green(p), Color.blue(p)).forEachIndexed { c, v -> assertEquals("($x,$y) canal $c", channel(x, y, c), v.toFloat(), 4f) }
        }
    }

    /** Fotos grandes são feitas em blocos: nenhuma emenda pode aparecer. */
    @Test fun blocosNaoDeixamEmenda() = runBlocking {
        val photo = gradient(2600, 2100)
        val look = Look(values = mapOf(Param.VIGNETTE to 0.6f, Param.HALATION to 0.8f, Param.BLOOM to 0.5f, Param.ABERRATION to 1f, Param.SHARPNESS to 0.6f, Param.LIGHT_LEAK to 0.5f))
        val out = GlRenderer().render(Source(photo), look, null)
        val seam = GlRenderer.MAX_TILE - 2 * GlRenderer.MARGIN
        for (i in 0 until 2000 step 5) {
            assertTrue("coluna, y=$i", difference(out.getPixel(seam - 1, i), out.getPixel(seam, i)) <= 5)
            assertTrue("linha, x=$i", difference(out.getPixel(i, seam - 1), out.getPixel(i, seam)) <= 5)
        }
    }

    @Test fun todasAsCamerasRenderizam() = runBlocking {
        val renderer = GlRenderer()
        val source = Source(gradient(160, 120))
        val results = Cameras.all.map { c ->
            val look = c.look(library.catalog)
            val lut = library.lut(look.lut)
            assertTrue(c.id, (look.lut == null) == (lut == null))
            Photos.pixels(renderer.render(source, look, lut)).contentHashCode()
        }
        assertEquals("câmeras com resultado repetido", results.size, results.toSet().size)
    }

    /** Cada controle precisa mudar a imagem de forma perceptível (pega efeitos que somem em alguma GPU). */
    @Test fun todoControleTemEfeito() = runBlocking {
        val renderer = GlRenderer()
        val photo = Bitmap.createBitmap(
            IntArray(480 * 360) { i -> val x = i % 480; val y = i / 480; if ((x - 240) * (x - 240) + (y - 180) * (y - 180) < 900) Color.WHITE else (x / 8 % 2 * 50).let { Color.rgb(40 + x / 4 + it, 60 + y / 4 + it, 90 + it) } },
            480, 360, Bitmap.Config.ARGB_8888,
        )
        val source = Source(photo)
        val base = Photos.pixels(renderer.render(source, Look(), null))
        fun changed(pixels: IntArray, other: IntArray) = pixels.indices.count { difference(pixels[it], other[it]) > 8 } / pixels.size.toFloat()
        // A pele só muda com um filme e com alguém na foto: quem confere é peleProtegidaSoNaPessoa.
        for (p in Param.entries.filter { it != Param.GRAIN_SIZE && it != Param.SKIN }) {
            val share = changed(Photos.pixels(renderer.render(source, Look().with(p, 0.8f), null)), base)
            assertTrue("$p mudou só ${share * 100}% dos pixels", share > if (p == Param.DUST) 0.001f else 0.01f)
        }
        for (style in 0 until Look.LEAK_STYLES) {
            val leak = renderer.render(source, Look(leakStyle = style).with(Param.LIGHT_LEAK, 0.8f), null)
            assertTrue("vazamento $style", changed(Photos.pixels(leak), base) > 0.05f)
        }
    }

    @Test fun geometriaGiraERecorta() {
        val photo = Bitmap.createBitmap(4, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK); setPixel(0, 0, Color.RED) }
        val turned = Photos.transform(photo, Geometry(quarterTurns = 1))
        assertEquals(listOf(2, 4, Color.RED), listOf(turned.width, turned.height, turned.getPixel(1, 0)))
        val mirrored = Photos.transform(photo, Geometry(flip = true))
        assertEquals(Color.RED, mirrored.getPixel(3, 0))
        val cropped = Photos.transform(photo, Geometry(crop = Crop(0f, 0f, 0.5f, 0.5f)))
        assertEquals(listOf(2, 1, Color.RED), listOf(cropped.width, cropped.height, cropped.getPixel(0, 0)))
        val straight = Photos.transform(gradient(300, 200), Geometry(straighten = 12f))
        for ((x, y) in listOf(1 to 1, 298 to 1, 1 to 198, 298 to 198)) assertEquals("canto vazio", 255, Color.alpha(straight.getPixel(x, y)))
    }

    @Test fun lutProprioEGravadoSemPerda() {
        val lut = Lut.build { r, g, b, out -> out[0] = b; out[1] = r; out[2] = g * g }
        val film = library.store(lut, "Teste")
        val again = Library(context).lut(film.id)!!
        library.delete(film)
        assertTrue(lut.data.contentEquals(again.data))
    }

    @Test fun exportaEmAltaResolucao() = runBlocking {
        val file = File(context.cacheDir, "teste.jpg")
        file.outputStream().use { gradient(2400, 1800).compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val look = Cameras.all.first { it.id == "instant_70" }.look(library.catalog)
        val uri = Exporter(context, Darkroom(context, GlRenderer(), library)).shareable(file, EditState(look))
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        assertEquals(2640, options.outWidth) // 2400 + bordas de 5% de cada lado
        assertEquals(2424, options.outHeight) // 1800 + 6% + 20%
    }

    /** Sem permissão de internet, os modelos embutidos têm de funcionar e não podem derrubar o app. */
    @Test fun detectorRodaSemInternet() = runBlocking {
        val scenes = SceneDetector().detect(gradient(320, 240))
        assertTrue(scenes.values.all { it > 0f })
    }

    /** A posição de cada canto da tela na textura da câmera, com o celular em pé e deitado. */
    @Test fun cameraFicaEmPeECentralizada() {
        val identity = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
        fun at(m: FloatArray, x: Float, y: Float): Pair<Float, Float> {
            val out = FloatArray(4)
            android.opengl.Matrix.multiplyMV(out, 0, m, 0, floatArrayOf(x, y, 0f, 1f), 0)
            return out[0] to out[1]
        }
        fun check(expected: Pair<Float, Float>, actual: Pair<Float, Float>) {
            assertEquals(expected.first, actual.first, 1e-4f)
            assertEquals(expected.second, actual.second, 1e-4f)
        }
        // Sem giro: o alto da tela é o alto da imagem (v = 1 na textura).
        val plain = LiveRenderer.placement(identity, 0, false, 0.75f, 0.75f)
        check(0f to 1f, at(plain, 0f, 0f)); check(1f to 0f, at(plain, 1f, 1f))
        // Girada 90 graus no sentido horário: o canto de baixo à esquerda da imagem sobe para o alto à esquerda.
        check(0f to 0f, at(LiveRenderer.placement(identity, 90, false, 0.75f, 0.75f), 0f, 0f))
        check(1f to 1f, at(LiveRenderer.placement(identity, -90, false, 0.75f, 0.75f), 0f, 0f))
        // Quadrado de uma imagem 3:4: usa a largura toda e corta o alto e o pé por igual.
        val square = LiveRenderer.placement(identity, 0, false, 0.75f, 1f)
        check(0f to 0.875f, at(square, 0f, 0f)); check(1f to 0.125f, at(square, 1f, 1f))
        check(1f to 1f, at(LiveRenderer.placement(identity, 0, true, 0.75f, 0.75f), 0f, 0f))
    }
}
