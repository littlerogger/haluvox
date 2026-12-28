package com.littlerogger.haluvox

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.littlerogger.haluvox.data.Darkroom
import com.littlerogger.haluvox.data.ExportOptions
import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.data.Format
import com.littlerogger.haluvox.data.Guide
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.data.Motion
import com.littlerogger.haluvox.data.Projects
import com.littlerogger.haluvox.data.Resolution
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.lut.Skin
import com.littlerogger.haluvox.model.Backdrop
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.FrameStyle
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Mark
import com.littlerogger.haluvox.model.MarkKind
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.render.CollageLayout
import com.littlerogger.haluvox.render.Collages
import com.littlerogger.haluvox.render.Frames
import com.littlerogger.haluvox.render.GlRenderer
import com.littlerogger.haluvox.render.Healer
import com.littlerogger.haluvox.render.Marks
import com.littlerogger.haluvox.render.Photos
import com.littlerogger.haluvox.render.Source
import com.littlerogger.haluvox.smart.PersonFinder
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/** Partes que nasceram na versão 3, no aparelho. */
@RunWith(AndroidJUnit4::class)
class HaluvoxRenderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val library = Library(context)
    private val renderer = GlRenderer()
    private val darkroom = Darkroom(context, renderer, library)
    private val exporter = Exporter(context, darkroom)

    private fun gradient(w: Int, h: Int): Bitmap = Bitmap.createBitmap(
        IntArray(w * h) { Color.rgb(it % w * 255 / w, it / w * 255 / h, 255 - it % w * 255 / w) }, w, h, Bitmap.Config.ARGB_8888,
    )

    private fun difference(a: Int, b: Int) =
        maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

    private fun jpeg(bitmap: Bitmap, name: String = "teste.jpg") =
        File(context.cacheDir, name).also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }

    private fun film(id: String) = library.catalog.byId(id)!!.normal.lut

    @Test fun misturaFicaEntreOsDoisFilmes() = runBlocking {
        val source = Source(gradient(64, 48))
        suspend fun mean(look: Look) = Photos.pixels(renderer.render(source, look, library.stock(look))).map { Color.red(it) }.average()
        val a = mean(Look(film("kodak_portra_400")))
        val b = mean(Look(film("fujifilm_velvia_50")))
        val half = mean(Look(film("kodak_portra_400"), lut2 = film("fujifilm_velvia_50"), mix = 0.5f))
        assertEquals((a + b) / 2, half, 1.5)
    }

    /** Cada tratamento só pode mexer do lado da máscara que é fundo. */
    @Test fun fundoMudaEPessoaFica() = runBlocking {
        val photo = gradient(400, 300)
        val mask = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
            Canvas(this).drawRect(0f, 0f, 100f, 150f, Paint().apply { color = Color.WHITE })
        }
        val source = Source(photo, mask)
        for (mode in listOf(BackdropMode.MONO, BackdropMode.DARK, BackdropMode.FILM)) {
            val look = Look(backdrop = Backdrop(mode, 1f, film("kodak_tri_x_400")))
            val out = renderer.render(source, look, library.stock(look))
            assertTrue("$mode mudou a pessoa", difference(out.getPixel(60, 150), photo.getPixel(60, 150)) <= 3)
            assertTrue("$mode não mudou o fundo", difference(out.getPixel(340, 150), photo.getPixel(340, 150)) > 15)
        }
    }

    /** A pele muda só onde há gente, e só ela: o resto da foto fica igualzinho ao filme. */
    @Test fun peleProtegidaSoNaPessoa() = runBlocking {
        val tone = Color.rgb(0xC9, 0x8F, 0x6D)
        val photo = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(tone)
            Canvas(this).drawRect(0f, 200f, 400f, 300f, Paint().apply { color = Color.rgb(40, 90, 200) })
        }
        val area = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
            Canvas(this).drawRect(0f, 0f, 100f, 150f, Paint().apply { color = Color.WHITE })
        }
        val source = Source(photo, skin = area)
        val plain = Look(film("vintage_pink_fade"))
        val guarded = plain.with(Param.SKIN, 1f)
        assertTrue("filme sem o que proteger", library.stock(plain, true).skin == null && library.stock(guarded, false).skin == null)
        val before = renderer.render(source, plain, library.stock(plain, true))
        val after = renderer.render(source, guarded, library.stock(guarded, true))
        val a = before.getPixel(60, 100); val b = after.getPixel(60, 100)
        assertTrue("a pele não mudou: ${Integer.toHexString(a)} ${Integer.toHexString(b)}", difference(a, b) > 7)
        fun away(color: Int): Float {
            val real = FloatArray(3).also { Skin.toLab(Color.red(tone) / 255f, Color.green(tone) / 255f, Color.blue(tone) / 255f, it) }
            val seen = FloatArray(3).also { Skin.toLab(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, it) }
            return kotlin.math.hypot(seen[1] - real[1], seen[2] - real[2])
        }
        assertTrue("a pele não voltou para perto da cor dela: ${away(a)} -> ${away(b)}", away(b) < away(a) * 0.9f)
        assertTrue("mudou fora da pessoa", difference(before.getPixel(340, 100), after.getPixel(340, 100)) <= 1)
        assertTrue("mudou a roupa azul", difference(before.getPixel(60, 260), after.getPixel(60, 260)) <= 1)
    }

    /** Todos os filmes do catálogo, com peles da mais clara à mais escura: nenhum pode sair pior do que entrou. */
    @Test fun nenhumFilmePioraAPele() {
        val tones = listOf(0xFFE0C4, 0xF1C7A8, 0xE0A98A, 0xC98F6D, 0xB0764F, 0x8D5A3C, 0x6E4430, 0x4C2E22, 0x33201A)
        val lab = FloatArray(3); val rgb = FloatArray(3)
        fun seen(lut: Lut, tone: Int): FloatArray {
            lut.sample(Color.red(tone) / 255f, Color.green(tone) / 255f, Color.blue(tone) / 255f, rgb)
            Skin.toLab(rgb[0], rgb[1], rgb[2], lab)
            return lab.copyOf()
        }
        var guarded = 0; var strong = 0
        for (film in library.catalog.films.filter { !it.mono }) {
            val lut = library.lut(film.normal.lut)!!
            val stock = library.stock(Look(film.normal.lut).with(Param.SKIN, 1f), true)
            val safe = stock.skin ?: continue
            guarded++
            var before = 0f; var after = 0f
            for (tone in tones) {
                val real = seen(Lut.IDENTITY, tone)
                fun drift(c: FloatArray): Float { val s = c[0] / real[0]; return kotlin.math.hypot(c[1] - real[1] * s, c[2] - real[2] * s) }
                before += drift(seen(lut, tone)); after += drift(seen(safe, tone))
                assertEquals("${film.id}: luz da pele", seen(lut, tone)[0], seen(safe, tone)[0], 0.03f)
            }
            // Num filme quase sem cor a proteção é fraca de propósito: pele viva numa foto desbotada ficaria recortada.
            if (before / tones.size > 0.04f && Skin.character(lut).reach > 0.8f) { strong++; assertTrue("${film.id}: ${before / tones.size} -> ${after / tones.size}", after < before * 0.85f) }
            else assertTrue("${film.id}: ${before / tones.size} -> ${after / tones.size}", after < before + 0.002f * tones.size)
        }
        assertTrue("$guarded filmes protegidos, $strong fortes", guarded > 100 && strong > 5)
    }

    @Test fun apagarSomeComOObjetoNaPreviaENaExportacao() {
        val big = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        Canvas(big).apply {
            drawColor(Color.rgb(120, 160, 200))
            drawCircle(800f, 600f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED })
        }
        val guide = Bitmap.createScaledBitmap(big, 800, 600, true)
        val stroke = Stroke(listOf(0.5f, 0.5f), 0.05f)
        val small = guide.copy(Bitmap.Config.ARGB_8888, true); val large = big.copy(Bitmap.Config.ARGB_8888, true)
        Healer.patch(small, large, stroke)
        for (out in listOf(small, large)) {
            for ((dx, dy) in listOf(0f to 0f, 0.03f to 0f, 0f to -0.03f)) {
                val p = out.getPixel((out.width * (0.5f + dx)).toInt(), (out.height * (0.5f + dy)).toInt())
                assertTrue("sobrou ${Integer.toHexString(p)} em ${out.width}", difference(p, Color.rgb(120, 160, 200)) < 12)
            }
        }
    }

    @Test fun todoCarimboDesenhaAlgo() {
        val marks = Marks(context)
        for (kind in MarkKind.entries) {
            val out = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
            val mark = Mark("a", kind, if (kind.isText) "Olá" else "", Marks.ink(kind), size = 0.15f)
            marks.draw(Canvas(out), listOf(mark), 200f, 200f, LocalDate.of(2026, 12, 24))
            assertTrue("$kind", Photos.pixels(out).count { it ushr 24 > 60 } > 80)
            val (rx, ry) = marks.reach(mark)
            assertTrue("$kind sem área de toque", rx > 0.02f && ry > 0.02f)
        }
    }

    @Test fun colagensCabemTodasAsFotos() {
        val photos = listOf(gradient(90, 60), gradient(60, 90), gradient(80, 80))
        for (layout in CollageLayout.entries) for (n in layout.min..layout.max) {
            val list = List(n) { photos[it % 3] }
            val page = Collages.plan(layout, list.map { it.width / it.height.toFloat() })
            assertEquals("$layout $n", n, page.cells.size)
            assertTrue("$layout $n fora da página", page.cells.all { it.box.left >= 0 && it.box.top >= 0 && it.box.right <= page.width && it.box.bottom <= page.height })
        }
        val out = Collages.render(CollageLayout.CONTACT, photos, 1200)
        assertEquals(1200, maxOf(out.width, out.height))
    }

    @Test fun exportaNosFormatosENoTamanhoPrevisto() = runBlocking {
        val file = jpeg(gradient(2600, 1950))
        val edit = EditState(Look(frame = FrameStyle.WHITE))
        for (format in Format.entries) {
            val options = ExportOptions(format, 80, Resolution.WEB)
            val planned = exporter.plannedSize(file, edit, options)
            val seen = ArrayList<Float>()
            val uri = exporter.shareable(file, edit, options) { seen += it }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            assertEquals(format.mime, bounds.outMimeType)
            assertEquals(1280, maxOf(bounds.outWidth, bounds.outHeight))
            assertTrue("previsto $planned, saiu ${bounds.outWidth}x${bounds.outHeight}", abs(planned.first - bounds.outWidth) <= 2 && abs(planned.second - bounds.outHeight) <= 2)
            assertEquals("progresso só avança", seen.sorted(), seen)
        }
    }

    @Test fun fotoComMovimentoViraVideo() = runBlocking {
        val file = jpeg(gradient(640, 480))
        val target = File(context.cacheDir, "movimento.mp4")
        darkroom.movie(file, EditState(Look(frame = FrameStyle.INSTANT)), Motion.HOME_MOVIE, target) {}
        val info = MediaMetadataRetriever().apply { setDataSource(target.path) }
        val length = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt()
        assertTrue("$length ms", length in 3700..4300)
        assertNotNull(info.getFrameAtTime(1_000_000))
        target.delete()
        Unit
    }

    @Test fun negativoGuardaEReabreAEdicao() = runBlocking {
        val projects = Projects(context)
        val id = projects.create(jpeg(gradient(320, 240)))
        val edit = EditState(Look(film("kodak_portra_400")).with(Param.GRAIN, 0.4f), marks = listOf(Mark("m", MarkKind.STAR)))
        assertEquals("sem edição não entra na lista", null, projects.list.value.find { it.id == id })
        projects.save(id, edit, "Portra 400", draft = true)
        projects.picture(id, edit, gradient(100, 80))
        projects.save(id, edit, "Portra 400", draft = false, output = Uri.parse("content://media/1"))
        val again = Projects(context).also { it.load() }
        val p = again.list.value.first { it.id == id }
        assertEquals(edit, again.edit(id))
        assertEquals(false to listOf("content://media/1"), p.draft to p.outputs)
        assertEquals(id, again.ofOutput("content://media/1")?.id)
        assertNotNull(again.thumb(p))
        again.delete(listOf(id))
        assertNull(again.list.value.find { it.id == id })
    }

    /** Foto compartilhada com o app fechado: a limpeza da abertura roda ao mesmo tempo e não pode levá-la. */
    @Test fun limpezaNaoApagaFotoQueAcabouDeChegar() = runBlocking {
        val projects = Projects(context)
        val id = projects.create(jpeg(gradient(60, 40)))
        projects.discardUnused(null)
        assertTrue(projects.photo(id).exists())
        Projects(context).discardUnused(null)
        assertTrue("na próxima abertura a sobra sai", !projects.photo(id).exists())
    }

    @Test fun molduraTemOTamanhoCalculado() {
        val photo = gradient(400, 300)
        for (f in FrameStyle.entries) {
            val out = Frames.apply(photo, Look(frame = f), LocalDate.now())
            assertEquals("$f", Frames.size(400, 300, f), out.width to out.height)
        }
    }

    /** A caixa tracejada e a área de toque precisam cobrir o desenho inteiro, inclusive as ondas do carimbo postal. */
    @Test fun aCaixaCobreOCarimbo() {
        val side = 400
        val marks = Marks(context)
        for (kind in MarkKind.entries) {
            val m = Mark("caixa", kind, text = if (kind.isText) "Teste" else "", color = Color.RED, size = 0.08f)
            val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            marks.draw(Canvas(out), listOf(m), side.toFloat(), side.toFloat(), LocalDate.of(2026, 12, 25))
            val solid = Photos.pixels(out).withIndex().filter { Color.alpha(it.value) > 120 }
            assertTrue("$kind desenhou", solid.isNotEmpty())
            val (rx, ry) = marks.reach(m)
            val x = solid.maxOf { abs(it.index % side + 0.5f - side / 2f) } / side
            val y = solid.maxOf { abs(it.index / side + 0.5f - side / 2f) } / side
            assertTrue("$kind largura $x em $rx", x <= rx + 0.006f && x > rx * 0.6f)
            assertTrue("$kind altura $y em $ry", y <= ry + 0.006f)
        }
    }

    @Test fun textoNovoContrastaComOFundo() {
        val paper = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFF5F1E8.toInt()) }
        val night = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1B2440.toInt()) }
        assertTrue(Color.luminance(Marks.contrast(paper, 0.5f, 0.85f)) < 0.1f)
        assertTrue(Color.luminance(Marks.contrast(night, 0.5f, 0.85f)) > 0.8f)
    }

    @Test fun guiaTemPaginaParaTodoFilme() {
        val guide = Guide.load(library.catalog)
        library.catalog.films.forEach { assertTrue(it.id, guide.page(it).story.isNotBlank()) }
    }

    /** Os negativos guardam o nome em português; cada idioma mostra o seu, e nome de filme não muda. */
    @Test fun nomeGuardadoVoltaNoIdiomaDoApp() {
        try {
            for (tag in listOf("en", "es", "pt")) {
                Words.open(context.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag(tag)) }))
                assertEquals(tag, Words.locale.language)
                for (camera in Cameras.all) {
                    val stored = library.nameOf(camera.look(library.catalog), say = Words::stored)
                    assertEquals(camera.name, library.shown(stored))
                }
                assertEquals("Rua P&B", Words.stored(R.string.camera_street_bw))
                assertEquals("Portra 400", library.shown("Portra 400"))
            }
        } finally {
            Words.open(context)
        }
    }

    /** Sem ninguém na foto, o app avisa em vez de recortar qualquer coisa. */
    @Test fun naoInventaPessoa() = runBlocking { assertNull(PersonFinder().find(gradient(640, 480))) }
}
