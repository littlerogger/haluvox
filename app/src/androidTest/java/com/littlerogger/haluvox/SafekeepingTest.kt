package com.littlerogger.haluvox

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.littlerogger.haluvox.data.Envelope
import com.littlerogger.haluvox.data.ExportOptions
import com.littlerogger.haluvox.data.Library
import com.littlerogger.haluvox.data.Project
import com.littlerogger.haluvox.data.Resolution
import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.model.Backdrop
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Glass
import com.littlerogger.haluvox.model.Light
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.render.CollageLayout
import com.littlerogger.haluvox.render.Collages
import com.littlerogger.haluvox.render.LiveRenderer
import com.littlerogger.haluvox.render.MovieWriter
import com.littlerogger.haluvox.render.Print
import com.littlerogger.haluvox.render.Reel
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.ui.StyleOption
import com.littlerogger.haluvox.ui.isActive
import com.littlerogger.haluvox.ui.option
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** O que não pode se perder nem se misturar: fotos, edições, vídeos e envelopes, inclusive quando algo falha no meio. */
@RunWith(AndroidJUnit4::class)
class SafekeepingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val core = context.applicationContext as Haluvox
    private val negatives = File(context.filesDir, "negatives")
    private val options = core.settings.state.value.export
    private val had = negatives.list().orEmpty().toSet()
    private val store = ViewModelStore()

    @After fun cleanUp() {
        main { store.clear() }
        core.settings.update { it.copy(export = options) }
        runBlocking { core.projects.delete(made()) }
    }

    private fun made() = negatives.list().orEmpty().toSet() - had
    private fun listed(): List<Project> = made().mapNotNull { id -> core.projects.list.value.find { it.id == id } }

    private fun photo(w: Int, h: Int, name: String): File {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(40, 60, 90), Color.rgb(230, 200, 160), Shader.TileMode.CLAMP) })
        return File(context.cacheDir, name).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
    }

    private fun <T> main(block: () -> T): T = runBlocking(Dispatchers.Main) { block() }

    private fun wait(what: String, ms: Long = 90_000, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + ms
        while (!ok()) { if (SystemClock.uptimeMillis() > end) fail("não aconteceu: $what"); Thread.sleep(15) }
    }

    private inline fun <reified T : ViewModel> vm(to: ViewModelStore = store, crossinline make: () -> T): T =
        main { ViewModelProvider(to, viewModelFactory { initializer { make() } })[T::class.java] }

    private fun editor(state: SavedStateHandle = SavedStateHandle(), to: ViewModelStore = ViewModelStore()) = vm(to) { EditorViewModel(core, state) }

    private fun EditorViewModel.settled(what: String) = wait(what) { ui.value.photo != null && ui.value.busy == null }

    private fun stored(id: String): EditState? = File(negatives, "$id/edit.json").takeIf { it.exists() }?.let { EditState.fromJson(JSONObject(it.readText()).getJSONObject("edit")) }

    /** Uma qualidade impossível derruba a gravação no mesmo ponto em que faltaria espaço. */
    private fun breakSaving() = core.settings.update { it.copy(export = ExportOptions(quality = 500)) }

    private fun size(uri: Uri): Pair<Int, Int> {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, b) }
        return b.outWidth to b.outHeight
    }

    // region Câmera

    @Test fun fotoQueNaoPodeSerSalvaViraRascunho() {
        breakSaving()
        val camera = vm { CameraViewModel(core) }
        val raw = photo(1200, 900, "captura.jpg")
        val bytes = raw.readBytes()
        main { camera.develop(raw, camera.ui.value.copy(style = Look(lut = "kodak_portra_400"))) }
        wait("terminou de revelar") { camera.ui.value.developing == 0 }
        val shot = listed().single()
        assertTrue("rascunho", shot.draft)
        assertEquals(emptyList<String>(), shot.outputs)
        assertTrue("a foto é a mesma", bytes.contentEquals(core.projects.photo(shot.id).readBytes()))
        assertFalse(raw.exists())
        assertEquals("kodak_portra_400", stored(shot.id)?.look?.lut)
        assertNotNull(runBlocking { core.projects.thumb(shot) })
    }

    @Test fun fecharACameraNaoInterrompeARevelacao() {
        val own = ViewModelStore()
        val camera = vm(own) { CameraViewModel(core) }
        main { camera.develop(photo(1200, 900, "captura2.jpg"), camera.ui.value); own.clear() }
        wait("foto na galeria") { listed().any { it.outputs.size == 1 && !it.draft } }
        runBlocking { context.contentResolver.delete(Uri.parse(listed().single().outputs.single()), null, null) }
    }

    @Test fun pararDeGravarSoMexeNaPropriaGravacao() {
        val camera = vm { CameraViewModel(core) }
        val live = LiveRenderer()
        val first = MovieWriter(camera.newFile("mp4"), 320, 240, 30, 0, false).also { live.record(it.surface, it.width, it.height) }
        val file = File(context.cacheDir, "shots").listFiles()!!.maxBy { it.lastModified() }
        val second = MovieWriter(File(context.cacheDir, "segunda.mp4"), 320, 240, 30, 0, false).also { live.record(it.surface, it.width, it.height) }
        // A primeira demora a fechar e só avisa depois de a segunda ter começado.
        main { camera.discard(first, live) }
        wait("primeira descartada") { !file.exists() }
        live.close()
        live.unrecord(second.surface) // depois de fechada, só volta quando a thread soltou tudo
        try { second.finish(); fail("não havia quadros") } catch (_: IOException) { }
    }

    // endregion

    // region Editor

    @Test fun cadaPassoFicaGravadoNaHora() {
        val state = SavedStateHandle()
        val editor = editor(state)
        main { editor.open(Uri.fromFile(photo(1600, 1200, "passo.jpg"))) }
        editor.settled("abriu")
        val id = editor.ui.value.project!!
        assertNull("sem edição, não entra na lista", stored(id))
        main { editor.look { it.with(Param.EXPOSURE, 0.2f) } }
        wait("primeiro passo gravado", 1200) { stored(id)?.look?.get(Param.EXPOSURE) == 0.2f }
        main { editor.look { it.with(Param.EXPOSURE, 0.7f) }; editor.close(); editor.reopen(id) }
        editor.settled("reabriu")
        assertEquals(0.7f, editor.ui.value.edit.look[Param.EXPOSURE], 0f)

        // Uma edição enorme não pode ir para a memória do sistema, que derruba o app acima de 1 MB.
        val light = Light(List(25_000 * 3) { i -> if (i % 3 == 2) -0.05f else (i * 37 % 1000) / 1000f }, 0.05f)
        main { editor.edit { it.copy(lights = listOf(light)) } }
        assertEquals(setOf("project", "clean"), state.keys())
        wait("edição grande gravada") { stored(id)?.lights?.size == 1 }
        val back = editor(SavedStateHandle(mapOf("project" to id, "clean" to false)))
        back.settled("voltou depois de o sistema fechar o app")
        assertEquals(light.dabs.size, back.ui.value.edit.lights.single().dabs.size)
        assertEquals(0.7f, back.ui.value.edit.look[Param.EXPOSURE], 0f)
        assertFalse(back.ui.value.saved)
    }

    @Test fun exportacaoPertenceAFotoDeOndeSaiu() {
        val editor = editor()
        main { editor.open(Uri.fromFile(photo(1600, 1200, "a.jpg"))) }
        editor.settled("A")
        val a = editor.ui.value.project!!
        main { editor.look { it.with(Param.EXPOSURE, 0.6f) }; editor.save(ExportOptions()); editor.open(Uri.fromFile(photo(1600, 1200, "b.jpg"))) }
        wait("B") { editor.ui.value.run { photo != null && project != a && busy == null } }
        val b = editor.ui.value.project!!
        main { editor.look { it.with(Param.CONTRAST, 0.4f) } }
        wait("A na galeria") { core.projects.list.value.find { it.id == a }?.outputs?.size == 1 }
        main { editor.save(ExportOptions(resolution = Resolution.WEB)) }
        wait("B na galeria") { editor.export.value.done != null }
        val all = core.projects.list.value.associateBy { it.id }
        assertEquals(1, all[a]!!.outputs.size)
        assertEquals(1, all[b]!!.outputs.size)
        assertFalse(all[a]!!.draft || all[b]!!.draft)
        assertEquals(0.6f to 0f, stored(a)!!.look.let { it[Param.EXPOSURE] to it[Param.CONTRAST] })
        assertEquals(0f to 0.4f, stored(b)!!.look.let { it[Param.EXPOSURE] to it[Param.CONTRAST] })
        (all[a]!!.outputs + all[b]!!.outputs).forEach { context.contentResolver.delete(Uri.parse(it), null, null) }
    }

    @Test fun fotoSemEdicaoDeixadaNoMeioDaExportacao() {
        val editor = editor()
        fun openAndLeave(name: String, send: EditorViewModel.() -> Unit): String {
            main { editor.open(Uri.fromFile(photo(900, 700, name))) }
            wait(name) { editor.ui.value.run { photo != null && busy == null && project !in seen } }
            val id = editor.ui.value.project!!.also { seen += it }
            main { editor.send(); editor.close() }
            return id
        }
        val saved = openAndLeave("salva.jpg") { save(ExportOptions(resolution = Resolution.WEB)) }
        wait("salva aparece na lista") { core.projects.list.value.find { it.id == saved }?.run { outputs.size == 1 && !draft } == true }
        val shared = openAndLeave("enviada.jpg") { share(ExportOptions(resolution = Resolution.WEB)) { fail("a tela dela já fechou") } }
        val plain = openAndLeave("aberta.jpg") { }
        wait("a que só foi aberta sai") { !File(negatives, plain).exists() }
        assertNull("nem a enviada vira rascunho vazio", core.projects.list.value.find { it.id == shared })
        context.contentResolver.delete(Uri.parse(core.projects.list.value.first { it.id == saved }.outputs.single()), null, null)
    }
    private val seen = mutableSetOf<String?>()

    @Test fun edicaoFeitaDuranteAExportacaoNaoSePerde() = runBlocking {
        val id = core.projects.create(photo(400, 300, "durante.jpg"))
        val sent = EditState(Look().with(Param.EXPOSURE, 0.1f))
        val newer = EditState(Look().with(Param.EXPOSURE, 0.9f))
        core.projects.save(id, newer, "Sem filme", draft = true)
        core.deliver(id, sent, Uri.parse("content://media/external/images/media/5"))
        val p = core.projects.list.value.first { it.id == id }
        assertEquals(newer, stored(id))
        assertEquals(true to 1, p.draft to p.outputs.size)
    }

    @Test fun miniaturaQueFaltouEFeitaNaProximaAbertura() = runBlocking {
        val id = core.projects.create(photo(400, 300, "semthumb.jpg"))
        core.note(id, EditState(Look().with(Param.EXPOSURE, 0.3f)), draft = true)
        assertEquals(0L, core.projects.list.value.first { it.id == id }.thumbAt)
        editor()
        wait("miniatura") { core.projects.list.value.first { it.id == id }.thumbAt > 0 }
    }

    @Test fun filmeCameraEVidroMostramOQueEstaEmUso() {
        val catalog = core.library.catalog
        val disposable = Cameras.all.first { it.id == "disposable" }
        val portra = catalog.byId("kodak_portra_800")!!
        val camera = StyleOption(disposable.id, disposable.name, disposable.look(catalog))
        assertTrue("a câmera usa este filme", portra.variants.any { it.lut == camera.look.lut })
        fun after(vararg steps: EditorViewModel.() -> Unit) = editor().also { e -> main { steps.forEach { it(e) } } }.ui.value.edit
        val alone = after({ chooseCamera(disposable) })
        assertEquals(true to false, isActive(camera, alone) to isActive(portra.option(), alone))
        val loaded = after({ chooseCamera(disposable) }, { chooseFilm(portra) })
        assertEquals("o filme escolhido à mão acende", false to true, isActive(camera, loaded) to isActive(portra.option(), loaded))
        val around = after({ chooseCamera(disposable) }, { chooseFilm(catalog.byId("kodak_ektar_100")) }, { chooseFilm(portra) })
        assertTrue(isActive(portra.option(), around))
        assertEquals(portra.shortName, core.library.nameOf(around.look, around.style))
        assertEquals(alone, after({ chooseFilm(portra) }, { chooseCamera(disposable) }))
        for (zeroed in listOf(after({ chooseCamera(disposable) }, { resetAdjustments() }, { chooseStyle(Look()) }), after({ chooseCamera(disposable) }, { chooseStyle(Look()) })))
            assertTrue("nenhum ajuste sobra: ${zeroed.look}", zeroed.look.values.keys.none { it.group == com.littlerogger.haluvox.model.ParamGroup.ADJUST })

        val mono = catalog.films.first { it.mono && it.brand == "Kodak" }
        val street = Cameras.all.first { c -> core.library.filmOf(c.look(catalog).lut)?.mono == true && c.look(catalog).glass == Glass.NONE }
        val glass: EditorViewModel.() -> Unit = { chooseFilm(mono); look { it.copy(glass = Glass.RED) } }
        assertEquals(Glass.RED, after(glass, { chooseCamera(street) }).look.glass)
        assertEquals(Glass.NONE, after(glass, { chooseFilm(portra) }, { chooseCamera(street) }).look.glass)
        assertTrue(after(glass, { chooseStyle(Look()) }).isBlank)
    }

    // endregion

    // region Saída

    @Test fun corteSaiDoTamanhoPrometido() = runBlocking {
        for ((w, h) in listOf(3000 to 4000, 4000 to 2250)) for (ratio in listOf(1f, 16 / 9f)) {
            val file = photo(w, h, "corte.jpg")
            val edit = EditState(Look().with(Param.EXPOSURE, 0.1f), Geometry(crop = Crop.centered(ratio, w / h.toFloat())))
            val to = ExportOptions(resolution = Resolution.K2)
            val (pw, ph) = core.exporter.plannedSize(file, edit, to)
            val (sw, sh) = size(core.exporter.shareable(file, edit, to))
            assertEquals(2048, maxOf(pw, ph))
            assertTrue("$w x $h em $ratio: $pw x $ph e saiu $sw x $sh", kotlin.math.abs(pw - sw) <= 2 && kotlin.math.abs(ph - sh) <= 2)
        }
    }

    @Test fun compartilhadaContinuaDisponivel() = runBlocking {
        val file = photo(800, 600, "compartilhada.jpg")
        val uri = core.exporter.shareable(file, EditState())
        val shared = File(context.cacheDir, "shared")
        val before = shared.list()!!.toSet()
        val saved = core.exporter.saveToGallery(file, EditState())
        assertEquals(800 to 600, size(uri))
        assertEquals("salvar não deixa cópia", before, shared.list()!!.toSet())
        val old = File(shared, "Haluvox_velha.jpg").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 2 * 3_600_000) }
        core.exporter.shareable(file, EditState())
        assertFalse(old.exists())
        assertEquals(800 to 600, size(uri))
        context.contentResolver.delete(saved, null, null)
        Unit
    }

    /** As imagens do meio do caminho são soltas; nenhuma delas pode fazer falta depois. */
    /** Voltar da câmera lê a galeria enquanto a foto ainda está sendo salva: ela precisa aparecer mesmo assim. */
    @Test fun fotoSalvaDuranteALeituraDaGaleriaAparece() = runBlocking {
        val photo = photo(60, 40, "leitura.jpg")
        var saved: Uri? = null
        try {
            withTimeoutOrNull(60_000) {
                core.gallery.changes().first {
                    if (saved != null) return@first true
                    saved = core.exporter.saveToGallery(photo, EditState(), ExportOptions())
                    delay(500)
                    false
                }
            } ?: fail("a galeria não soube da foto")
        } finally {
            saved?.let { context.contentResolver.delete(it, null, null) }
            photo.delete()
        }
        Unit
    }

    @Test fun apagarEDesfocarDuasVezesSeguidas() = runBlocking {
        val file = photo(2400, 1800, "apagar.jpg")
        val edit = EditState(Look(backdrop = Backdrop(BackdropMode.DARK, 1f)), erased = listOf(Stroke(listOf(0.5f, 0.5f, 0.55f, 0.5f), 0.02f)))
        repeat(2) { core.darkroom.develop(file, edit, 2000).let { b -> assertEquals(2000 to 1500, b.width to b.height); b.recycle() } }
        core.darkroom.develop(file, edit, 1600).recycle()
    }

    // endregion

    // region Várias fotos

    @Test fun loteSalvaTodasOuNaoDeixaSobra() {
        val keys = (1..3).map { Uri.fromFile(photo(600, 450, "lote$it.jpg")).toString() }
        val batch = vm { BatchViewModel(core) }
        breakSaving()
        main { batch.startBatch(keys); batch.saveBatch() }
        wait("lote que falha") { batch.batch.value.run { finished && !running } }
        assertEquals(emptySet<String>(), made())
        core.settings.update { it.copy(export = ExportOptions(resolution = Resolution.WEB)) }
        val other = vm(ViewModelStore()) { BatchViewModel(core) }
        main { other.startBatch(keys); other.style(Look(lut = "kodak_portra_400", backdrop = Backdrop(BackdropMode.MONO))); other.saveBatch() } // antes de as fotos abrirem
        wait("lote salvo") { other.batch.value.run { finished && !running } }
        assertEquals(3, listed().size)
        listed().forEach { p ->
            assertEquals(false to 1, p.draft to p.outputs.size)
            assertEquals("kodak_portra_400", stored(p.id)?.look?.lut)
            context.contentResolver.delete(Uri.parse(p.outputs.single()), null, null)
        }
    }

    @Test fun colagemSemFotosAvisaEmVezDeFechar() {
        for (l in CollageLayout.entries) assertNotNull(l.name, Collages.render(l, emptyList(), 300))
        val batch = vm { BatchViewModel(core) }
        main { batch.startCollage(listOf("file:///nada/1.jpg", "file:///nada/2.jpg")) }
        wait("avisou") { batch.collage.value.broken }
        main { batch.changeCollage { it.copy(layout = CollageLayout.ALBUM) } }
        main { batch.saveCollage() }
        wait("não travou") { !batch.collage.value.busy }
        assertTrue(batch.collage.value.saved.isEmpty())
        val good = vm(ViewModelStore()) { BatchViewModel(core) }
        main { good.startCollage(listOf(Uri.fromFile(photo(300, 200, "boa.jpg")).toString(), "file:///nada/2.jpg")) }
        wait("a que abre aparece") { good.collage.value.pages.isNotEmpty() }
        assertFalse(good.collage.value.broken)
    }

    /** As páginas saem no tamanho certo e na ordem, e a tira passa de uma para a outra sem emenda. */
    @Test fun carrosselEFolhasSaemNoTamanhoCerto() {
        val keys = listOf(600 to 400, 300 to 400, 500 to 400, 400 to 400).mapIndexed { i, (w, h) -> Uri.fromFile(photo(w, h, "tira$i.jpg")).toString() }
        val model = vm { BatchViewModel(core) }
        fun saved(change: (CollageUi) -> CollageUi): List<Bitmap> {
            main { model.changeCollage(change) }
            main { model.saveCollage() }
            wait("montagem salva") { !model.collage.value.busy }
            val uris = model.collage.value.saved
            assertEquals("a página 1 é a mais nova na galeria", uris.map(ContentUris::parseId).sortedDescending(), uris.map(ContentUris::parseId))
            return uris.map { uri -> context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }.also { context.contentResolver.delete(uri, null, null) } }
        }
        main { model.startCollage(keys) }
        for (reel in Reel.entries) {
            val slides = saved { it.copy(kind = Montage.CAROUSEL, reel = reel) }
            assertTrue("$reel: ${slides.size}", slides.size in 2..5)
            slides.forEach { assertEquals(1080 to 1350, it.width to it.height) }
            // Na emenda, a última coluna de uma página e a primeira da outra são vizinhas na mesma tira.
            slides.zipWithNext { a, b ->
                val gap = (0 until 1350 step 5).map { y -> val p = a.getPixel(1079, y); val q = b.getPixel(0, y); abs(Color.red(p) - Color.red(q)) + abs(Color.blue(p) - Color.blue(q)) }.average()
                assertTrue("$reel: emenda de $gap", gap < 25)
            }
        }
        assertEquals(listOf(1800 to 1200, 1200 to 1800, 1800 to 1200, 1200 to 1800), saved { it.copy(kind = Montage.PRINT, print = Print.MARGIN) }.map { it.width to it.height })
        val instants = saved { it.copy(print = Print.INSTANTS) }.single()
        assertEquals(1200 to 1800, instants.width to instants.height)
        assertEquals("papel branco em volta dos cartões", Color.WHITE, instants.getPixel(600, 4))
        assertEquals(1, saved { it.copy(print = Print.CONTACT) }.size)
    }

    @Test fun aFolhaParaImprimirDizOTamanhoDoPapel() = runBlocking {
        val uri = core.exporter.shareable(Bitmap.createBitmap(120, 180, Bitmap.Config.ARGB_8888), ExportOptions(), dpi = 300)
        val exif = context.contentResolver.openInputStream(uri)!!.use { ExifInterface(it) }
        assertEquals(300.0, exif.getAttributeDouble(ExifInterface.TAG_X_RESOLUTION, 0.0), 0.0)
        assertEquals(2, exif.getAttributeInt(ExifInterface.TAG_RESOLUTION_UNIT, 0))
    }

    /** O gosto sobrevive a fechar o app, vai no envelope e some quando a pessoa pede. */
    @Test fun oGostoFicaGuardadoESomeQuandoPedido() {
        core.library.forget()
        fun film(id: String) = Look(core.library.catalog.byId(id)!!.normal.lut)
        repeat(3) { core.learn(film("agfa_vista_200")); core.learn(film("ilford_hp5_plus_400")) }
        core.learn(Look("filtro_que_nao_existe"))
        core.learn(Look())
        assertEquals(setOf("agfa_vista_200", "ilford_hp5_plus_400"), core.taste.weights.keys)
        assertEquals(core.taste.weights.keys, Library(context).taste.weights.keys)
        assertTrue(core.library.pack().getJSONObject("taste").getJSONObject("weights").length() == 2)
        core.settings.update { it.copy(taste = false) }
        core.learn(film("kodak_portra_400"))
        assertTrue("desligado, não aprende nem usa", core.taste.weights.isEmpty() && core.library.taste.weights.size == 2)
        core.settings.update { it.copy(taste = true) }
        core.library.forget()
        assertTrue(Library(context).taste.weights.isEmpty())
    }

    // endregion

    // region Envelope e filtros

    private fun zip(vararg parts: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> parts.forEach { (name, bytes) -> z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() } }
    }.toByteArray()
    private fun manifest(bytes: Long) = "haluvox.json" to """{"version":1,"bytes":$bytes}""".toByteArray()
    private fun envelope() = Envelope(context, core.projects, core.library)

    @Test fun envelopeComPecasErradasNaoEntraNoApp() = runBlocking {
        val small = ByteArrayOutputStream().also { Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val library = JSONObject().put("luts", JSONArray().put(JSONObject().put("id", "custom_bad1").put("name", "Ruim").put("mono", false)))
        envelope().read(zip(manifest(10), "library.json" to library.toString().toByteArray(), "luts/custom_bad1.png" to small).inputStream())
        assertTrue(core.library.state.value.customFilms.none { it.id == "custom_bad1" })
        val file = core.library.file("custom_bad1").apply { parentFile!!.mkdirs(); writeBytes(small) }
        try {
            assertNull("um filtro já estragado é ignorado", Library(context).lut("custom_bad1"))
            val lab = ThumbLab(core.renderer, core.library).apply { show(BitmapFactory.decodeFile(photo(200, 200, "lab.jpg").path)) }
            assertNotNull(lab.get(Look(lut = "custom_bad1")))
        } finally {
            file.delete()
        }

        val bad = listOf(
            "maior do que diz" to zip(manifest(10), "negatives/77/original" to ByteArray(3 shl 20), "negatives/77/edit.json" to "{}".toByteArray()),
            "não cabe" to zip(manifest(Long.MAX_VALUE), "negatives/77/original" to ByteArray(10), "negatives/77/edit.json" to "{}".toByteArray()),
            "texto sem fim" to zip(manifest(10), "library.json" to ByteArray(6 shl 20) { ' '.code.toByte() }),
        )
        for ((what, bytes) in bad) {
            try { envelope().read(bytes.inputStream()); fail(what) } catch (_: IOException) { }
            assertFalse(what, File(negatives, "77").exists())
            assertFalse(File(context.cacheDir, "envelope").exists())
        }
    }

    @Test fun envelopeAntigoSoETrocadoQuandoONovoEstaPronto() = runBlocking {
        val id = core.projects.create(photo(900, 700, "guardar.jpg"))
        core.projects.save(id, EditState(Look().with(Param.GRAIN, 0.4f)), "Sem filme", draft = false)
        val file = File(context.cacheDir, "Negativos.zip")
        val old = ByteArray(5 shl 20) { 7 }
        file.writeBytes(old)
        try {
            try { envelope().pack(Uri.fromFile(file)) { throw CancellationException("parou no meio") }; fail("deveria parar") } catch (_: CancellationException) { }
            assertTrue("o antigo continua inteiro", old.contentEquals(file.readBytes()))
            envelope().pack(Uri.fromFile(file)) { }
            java.util.zip.ZipFile(file).use { z -> assertNotNull("nada do antigo sobra no fim", z.getEntry("negatives/$id/original")) }
            core.projects.delete(listOf(id))
            assertEquals(1, file.inputStream().use { envelope().read(it) }.added)
            assertEquals(0.4f, stored(id)!!.look[Param.GRAIN], 0f)
            assertFalse(File(context.cacheDir, "envelope.zip").exists())
        } finally {
            file.delete()
        }
        Unit
    }

    @Test fun filtroProprioPretoEBrancoEReconhecidoDesdeOInicio() {
        val film = core.library.store(Lut.build(true) { r, g, b, o -> val y = (r + g + b) / 3; o[0] = y; o[1] = y; o[2] = y }, "Meu P&B")
        core.library.update { it.copy(customFilms = it.customFilms + film) }
        try {
            wait("preferências gravadas") { Library(context).filmOf(film.id) != null }
            assertTrue(Library(context).lut(film.id)!!.mono)
        } finally {
            core.library.update { it.copy(customFilms = it.customFilms.filter { f -> f.id != film.id }) }
            core.library.delete(film)
        }
    }

    // endregion
}
